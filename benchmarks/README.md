# Reproducible Benchmark Suite

Deterministic, zero-dependency benchmark harness for `iomt-platform` covering:

- **End-to-End Latency**: `iomt/v1` telemetry encode → parse → validate latency (`min`, `max`, `mean`, `p50`, `p95`, `p99` in ms).
- **MQTT Throughput**: `iomt/v1` topic routing and JSON payload serialization rate (`messages_per_sec`, `bytes_per_sec`).
- **`pgvector` HNSW Recall/QPS**: Cosine-similarity exact vs. approximate candidate-pool search (`recall@k`, `qps`, `ef_search`).

## Usage

Run the default suite across simulated cluster sizes `10`, `100`, and `1000`:

```bash
python3 -m benchmarks.run_benchmarks --sizes 10,100,1000 --seed 42 --output benchmarks/results/latest.json
```

Run the unit tests:

```bash
pytest benchmarks/tests
```

## Notes

- `--mode dry-run` (default) executes locally in-memory without requiring a live MQTT broker or PostgreSQL/`pgvector` instance, ensuring CI and offline reproducibility.
- Live cluster adapters (real Mosquitto/EMQX load generator and `pgvector` HNSW index queries) can be added as a follow-up item in `ROADMAP.md`.
