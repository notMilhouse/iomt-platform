#!/usr/bin/env python3
"""CLI runner for the reproducible iomt-platform benchmark suite."""

from __future__ import annotations

import argparse
import json
import platform
import random
import sys
from datetime import datetime, timezone
from pathlib import Path

from benchmarks.workloads import (
    benchmark_e2e_latency,
    benchmark_hnsw_recall_qps,
    benchmark_mqtt_throughput,
)


def parse_sizes(raw: str) -> list[int]:
    sizes = [int(part.strip()) for part in raw.split(",") if part.strip()]
    if not sizes or any(s <= 0 for s in sizes):
        raise ValueError("--sizes must be a comma-separated list of positive integers")
    return sizes


def run_suite(
    sizes: list[int],
    seed: int = 42,
    samples: int = 100,
    messages_per_module: int = 5,
    vector_dim: int = 128,
    queries: int = 10,
    top_k: int = 10,
    ef_search: int = 64,
    mode: str = "dry-run",
) -> dict:
    rng = random.Random(seed)
    results = []
    for size in sizes:
        # Keep HNSW dry-run fast for very large simulated clusters.
        hnsw_vectors = min(size, 500)
        results.append(
            {
                "cluster_size": size,
                "e2e_latency": benchmark_e2e_latency(size, samples=samples, rng=rng),
                "mqtt_throughput": benchmark_mqtt_throughput(
                    size,
                    messages_per_module=messages_per_module,
                    rng=rng,
                ),
                "hnsw_recall_qps": benchmark_hnsw_recall_qps(
                    num_vectors=hnsw_vectors,
                    dim=vector_dim,
                    queries=queries,
                    k=top_k,
                    ef_search=ef_search,
                    rng=rng,
                ),
            }
        )

    return {
        "suite": "iomt-platform-benchmarks",
        "version": "1.0.0",
        "mode": mode,
        "seed": seed,
        "timestamp": datetime.now(timezone.utc).isoformat(),
        "environment": {
            "python": platform.python_version(),
            "platform": platform.platform(),
        },
        "parameters": {
            "sizes": sizes,
            "samples": samples,
            "messages_per_module": messages_per_module,
            "vector_dim": vector_dim,
            "queries": queries,
            "top_k": top_k,
            "ef_search": ef_search,
        },
        "results": results,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Run reproducible iomt-platform benchmarks.")
    parser.add_argument("--sizes", default="10,100,1000", help="Comma-separated module counts.")
    parser.add_argument("--seed", type=int, default=42, help="Deterministic RNG seed.")
    parser.add_argument("--samples", type=int, default=100, help="E2E latency samples per size.")
    parser.add_argument(
        "--messages-per-module",
        type=int,
        default=5,
        help="MQTT messages per module for throughput benchmark.",
    )
    parser.add_argument("--vector-dim", type=int, default=128, help="Embedding dimension.")
    parser.add_argument("--queries", type=int, default=10, help="HNSW query count.")
    parser.add_argument("--top-k", type=int, default=10, help="Top-k for recall@k.")
    parser.add_argument("--ef-search", type=int, default=64, help="Simulated HNSW ef_search.")
    parser.add_argument("--mode", choices=["dry-run"], default="dry-run", help="Execution mode.")
    parser.add_argument(
        "--output",
        default="benchmarks/results/latest.json",
        help="Output JSON report path.",
    )
    args = parser.parse_args(argv)

    sizes = parse_sizes(args.sizes)
    report = run_suite(
        sizes=sizes,
        seed=args.seed,
        samples=args.samples,
        messages_per_module=args.messages_per_module,
        vector_dim=args.vector_dim,
        queries=args.queries,
        top_k=args.top_k,
        ef_search=args.ef_search,
        mode=args.mode,
    )

    out_path = Path(args.output)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")

    print(f"Wrote benchmark report to {out_path}")
    for entry in report["results"]:
        size = entry["cluster_size"]
        p95 = entry["e2e_latency"]["latency_ms"]["p95"]
        mps = entry["mqtt_throughput"]["messages_per_sec"]
        recall = entry["hnsw_recall_qps"]["recall_at_k"]
        qps = entry["hnsw_recall_qps"]["qps"]
        print(
            f"  size={size:>4} | e2e p95={p95:.4f} ms | mqtt={mps:.1f} msg/s "
            f"| recall@k={recall:.4f} | qps={qps:.1f}"
        )
    return 0


if __name__ == "__main__":
    sys.exit(main())
