"""Unit tests for the reproducible benchmark suite."""

from __future__ import annotations

import json
import random
from pathlib import Path

import pytest

from benchmarks.run_benchmarks import main, parse_sizes, run_suite
from benchmarks.workloads import (
    benchmark_e2e_latency,
    benchmark_hnsw_recall_qps,
    benchmark_mqtt_throughput,
    compute_percentiles,
    generate_telemetry_payload,
)


def test_compute_percentiles_empty():
    stats = compute_percentiles([])
    assert stats["min"] == 0.0
    assert stats["p99"] == 0.0


def test_compute_percentiles_ordered():
    stats = compute_percentiles([10.0, 20.0, 30.0, 40.0, 50.0])
    assert stats["min"] == 10.0
    assert stats["max"] == 50.0
    assert stats["mean"] == 30.0
    assert stats["p50"] == 30.0
    assert stats["p95"] == 50.0


def test_generate_telemetry_payload_is_deterministic():
    p1 = generate_telemetry_payload("mod-0001", 1, random.Random(42))
    p2 = generate_telemetry_payload("mod-0001", 1, random.Random(42))
    assert p1 == p2
    assert p1["schema"] == "iomt/v1"
    assert "weight_kg" in p1["metrics"]


def test_parse_sizes_valid_and_invalid():
    assert parse_sizes("10, 100, 1000") == [10, 100, 1000]
    with pytest.raises(ValueError):
        parse_sizes("0,10")
    with pytest.raises(ValueError):
        parse_sizes("")


def test_workloads_produce_valid_metrics():
    rng = random.Random(7)
    e2e = benchmark_e2e_latency(cluster_size=10, samples=20, rng=rng)
    assert e2e["cluster_size"] == 10
    assert e2e["latency_ms"]["p95"] >= e2e["latency_ms"]["p50"]

    mqtt = benchmark_mqtt_throughput(cluster_size=10, messages_per_module=3, rng=rng)
    assert mqtt["total_messages"] == 30
    assert mqtt["messages_per_sec"] > 0.0

    hnsw = benchmark_hnsw_recall_qps(
        num_vectors=20,
        dim=16,
        queries=5,
        k=5,
        ef_search=20,
        rng=rng,
    )
    assert hnsw["recall_at_k"] == 1.0
    assert hnsw["qps"] > 0.0


def test_run_suite_and_cli_output(tmp_path: Path):
    out_file = tmp_path / "bench.json"
    exit_code = main(
        [
            "--sizes",
            "10,100",
            "--seed",
            "123",
            "--samples",
            "15",
            "--messages-per-module",
            "2",
            "--vector-dim",
            "16",
            "--queries",
            "4",
            "--top-k",
            "4",
            "--ef-search",
            "16",
            "--output",
            str(out_file),
        ]
    )
    assert exit_code == 0
    data = json.loads(out_file.read_text(encoding="utf-8"))
    assert data["seed"] == 123
    assert data["mode"] == "dry-run"
    assert [r["cluster_size"] for r in data["results"]] == [10, 100]

    # Same seed gives identical recall@k
    report_a = run_suite(sizes=[10], seed=99, samples=5, messages_per_module=1, vector_dim=8, queries=3, top_k=3, ef_search=8)
    report_b = run_suite(sizes=[10], seed=99, samples=5, messages_per_module=1, vector_dim=8, queries=3, top_k=3, ef_search=8)
    assert report_a["results"][0]["hnsw_recall_qps"]["recall_at_k"] == report_b["results"][0]["hnsw_recall_qps"]["recall_at_k"]
