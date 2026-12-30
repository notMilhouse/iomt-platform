"""Reproducible latency benchmark for hierarchical IoMT topology endpoints.

Measures p50 / p95 / p99 latencies for:
  - GET /api/clusters/tree
  - GET /api/clusters/{slug}/subtree/devices
  - GET /api/clusters/{slug}/subtree/metrics/summary

Usage:
    python topology_bench.py --dry-run
    python topology_bench.py --api-url http://localhost:8080 --token <JWT> --cluster floor-3 --iterations 100
"""

from __future__ import annotations

import argparse
import json
import statistics
import time
import urllib.request
from typing import Any


def percentile(sorted_values: list[float], pct: float) -> float:
    if not sorted_values:
        return 0.0
    idx = min(len(sorted_values) - 1, max(0, int(round((pct / 100.0) * (len(sorted_values) - 1)))))
    return sorted_values[idx]


def measure_endpoint(url: str, token: str, iterations: int) -> dict[str, Any]:
    latencies_ms: list[float] = []
    for _ in range(iterations):
        req = urllib.request.Request(url, headers={"Authorization": f"Bearer {token}"})
        start = time.perf_counter()
        with urllib.request.urlopen(req, timeout=15) as resp:
            resp.read()
        elapsed_ms = (time.perf_counter() - start) * 1000.0
        latencies_ms.append(elapsed_ms)

    latencies_ms.sort()
    return {
        "url": url,
        "iterations": iterations,
        "mean_ms": round(statistics.mean(latencies_ms), 2),
        "p50_ms": round(percentile(latencies_ms, 50), 2),
        "p95_ms": round(percentile(latencies_ms, 95), 2),
        "p99_ms": round(percentile(latencies_ms, 99), 2),
        "min_ms": round(latencies_ms[0], 2),
        "max_ms": round(latencies_ms[-1], 2),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Benchmark hierarchical topology API endpoints.")
    parser.add_argument("--api-url", default="http://localhost:8080")
    parser.add_argument("--token", default="")
    parser.add_argument("--cluster", default="floor-3")
    parser.add_argument("--iterations", type=int, default=50)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    base = args.api_url.rstrip("/")
    targets = [
        f"{base}/api/clusters/tree",
        f"{base}/api/clusters/{args.cluster}/subtree/devices",
        f"{base}/api/clusters/{args.cluster}/subtree/metrics/summary",
    ]

    if args.dry_run:
        print(json.dumps({"targets": targets, "iterations": args.iterations}, indent=2))
        return

    if not args.token:
        raise SystemExit("--token is required unless --dry-run is specified.")

    results = [measure_endpoint(url, args.token, args.iterations) for url in targets]
    print(json.dumps(results, indent=2))


if __name__ == "__main__":
    main()
