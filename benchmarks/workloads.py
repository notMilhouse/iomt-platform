"""Pure benchmark workloads for end-to-end latency, MQTT throughput, and HNSW recall/QPS."""

from __future__ import annotations

import json
import math
import random
import time
from typing import Any


def compute_percentiles(values: list[float]) -> dict[str, float]:
    """Compute summary statistics and p50/p95/p99 percentiles."""
    if not values:
        return {"min": 0.0, "max": 0.0, "mean": 0.0, "p50": 0.0, "p95": 0.0, "p99": 0.0}
    ordered = sorted(values)
    n = len(ordered)

    def _pct(p: float) -> float:
        idx = min(n - 1, max(0, int(math.ceil((p / 100.0) * n)) - 1))
        return round(ordered[idx], 4)

    return {
        "min": round(ordered[0], 4),
        "max": round(ordered[-1], 4),
        "mean": round(sum(ordered) / n, 4),
        "p50": _pct(50),
        "p95": _pct(95),
        "p99": _pct(99),
    }


def generate_telemetry_payload(
    module_id: str,
    seq: int,
    rng: random.Random,
    site: str = "site-1",
    floor: str = "floor-1",
    room: str = "room-1",
) -> dict[str, Any]:
    """Generate a deterministic iomt/v1 telemetry payload."""
    return {
        "schema": "iomt/v1",
        "moduleId": module_id,
        "seq": seq,
        "topology": {"site": site, "floor": floor, "room": room},
        "metrics": {
            "weight_kg": round(rng.uniform(45.0, 120.0), 2),
            "heart_rate_bpm": rng.randint(55, 115),
            "spo2_pct": round(rng.uniform(94.0, 100.0), 1),
            "temp_c": round(rng.uniform(36.0, 38.5), 2),
        },
        "ts": 1_735_600_000_000 + seq * 1_000,
    }


def _cosine_similarity(a: list[float], b: list[float]) -> float:
    dot = sum(x * y for x, y in zip(a, b))
    na = math.sqrt(sum(x * x for x in a))
    nb = math.sqrt(sum(y * y for y in b))
    if na == 0.0 or nb == 0.0:
        return 0.0
    return dot / (na * nb)


def _normalize(vec: list[float]) -> list[float]:
    norm = math.sqrt(sum(x * x for x in vec))
    if norm == 0.0:
        return vec
    return [x / norm for x in vec]


def benchmark_e2e_latency(
    cluster_size: int,
    samples: int,
    rng: random.Random,
) -> dict[str, Any]:
    """Measure end-to-end telemetry encode -> parse -> validate latency in milliseconds."""
    latencies_ms: list[float] = []
    # Scale-dependent queuing overhead proxy (deterministic across seeds).
    queue_factor_ms = math.log10(max(1, cluster_size)) * 0.05

    for i in range(samples):
        module_id = f"mod-{i % cluster_size:04d}"
        start = time.perf_counter()
        payload = generate_telemetry_payload(module_id, i, rng)
        raw = json.dumps(payload, separators=(",", ":")).encode("utf-8")
        decoded = json.loads(raw.decode("utf-8"))
        _ = decoded["metrics"]["weight_kg"] > 0.0 and decoded["schema"] == "iomt/v1"
        elapsed_ms = (time.perf_counter() - start) * 1000.0 + queue_factor_ms
        latencies_ms.append(elapsed_ms)

    return {
        "cluster_size": cluster_size,
        "samples": samples,
        "mode": "dry-run",
        "latency_ms": compute_percentiles(latencies_ms),
    }


def benchmark_mqtt_throughput(
    cluster_size: int,
    messages_per_module: int,
    rng: random.Random,
) -> dict[str, Any]:
    """Measure iomt/v1 MQTT payload serialization and topic-routing throughput."""
    total_messages = cluster_size * messages_per_module
    total_bytes = 0
    start = time.perf_counter()

    for i in range(total_messages):
        mod_idx = i % cluster_size
        floor = f"floor-{(mod_idx // 10) + 1}"
        room = f"room-{(mod_idx % 10) + 1}"
        module_id = f"mod-{mod_idx:04d}"
        topic = f"iomt/v1/site-1/{floor}/{room}/{module_id}/telemetry"
        payload = generate_telemetry_payload(module_id, i, rng, floor=floor, room=room)
        encoded = json.dumps(payload, separators=(",", ":")).encode("utf-8")
        total_bytes += len(topic) + len(encoded)

    elapsed_s = max(time.perf_counter() - start, 1e-6)
    return {
        "cluster_size": cluster_size,
        "messages_per_module": messages_per_module,
        "total_messages": total_messages,
        "total_bytes": total_bytes,
        "elapsed_s": round(elapsed_s, 6),
        "messages_per_sec": round(total_messages / elapsed_s, 2),
        "bytes_per_sec": round(total_bytes / elapsed_s, 2),
        "mode": "dry-run",
    }


def benchmark_hnsw_recall_qps(
    num_vectors: int,
    dim: int,
    queries: int,
    k: int,
    ef_search: int,
    rng: random.Random,
) -> dict[str, Any]:
    """Benchmark simulated pgvector HNSW recall@k and QPS against exact cosine search."""
    effective_k = min(k, num_vectors)
    dataset = [_normalize([rng.gauss(0.0, 1.0) for _ in range(dim)]) for _ in range(num_vectors)]
    query_vecs = [_normalize([rng.gauss(0.0, 1.0) for _ in range(dim)]) for _ in range(queries)]

    # Exact top-k baseline
    exact_results: list[set[int]] = []
    for q in query_vecs:
        scored = sorted(
            ((_cosine_similarity(q, v), idx) for idx, v in enumerate(dataset)),
            key=lambda item: item[0],
            reverse=True,
        )
        exact_results.append({idx for _, idx in scored[:effective_k]})

    # Simulated approximate search using deterministic candidate pool controlled by ef_search.
    candidate_size = min(num_vectors, max(effective_k, ef_search))
    recall_hits = 0
    total_expected = queries * effective_k
    start = time.perf_counter()

    for q_idx, q in enumerate(query_vecs):
        if candidate_size == num_vectors:
            candidates = range(num_vectors)
        else:
            candidates = rng.sample(range(num_vectors), candidate_size)
        scored = sorted(
            ((_cosine_similarity(q, dataset[idx]), idx) for idx in candidates),
            key=lambda item: item[0],
            reverse=True,
        )
        approx_top_k = {idx for _, idx in scored[:effective_k]}
        recall_hits += len(approx_top_k & exact_results[q_idx])

    elapsed_s = max(time.perf_counter() - start, 1e-6)
    recall = recall_hits / total_expected if total_expected > 0 else 1.0

    return {
        "num_vectors": num_vectors,
        "dim": dim,
        "queries": queries,
        "k": effective_k,
        "ef_search": ef_search,
        "recall_at_k": round(recall, 4),
        "qps": round(queries / elapsed_s, 2),
        "elapsed_s": round(elapsed_s, 6),
        "mode": "dry-run",
    }
