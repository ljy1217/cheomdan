# Stateless Merkle multiproof experiment

Isolated 첨단2-3 Worker2 experiment. It does not import, change, or reuse the prior repeated-evidence cache. Its only sharing is within one verification call; no proof result or node survives that call.

```bash
python test_merkle_frontier.py
python benchmark.py
```

See [REPORT.md](REPORT.md) for the method, measured tradeoffs, limitations, commands, and RFC basis. Benchmark raw rows are in `results.csv`.
