# Worker 2: adaptive proof memo experiment

This is an isolated Python experiment. It does not modify or import the 첨단2-1 cache implementation.

At the ZIP root, run from `첨단2-2/worker2`:

```bash
python test_adaptive_memo.py
python benchmark.py
python cost_breakdown.py
```

The benchmark uses Ed25519-signed valid proofs, 1,200 requests at each exact duplicate ratio (0/10/25/50/75/100%), three repetitions, a fresh bytes copy per call, and single-threaded host timing. For 100%, a preverified setup seed is outside the measured stream so every measured request can be a repeat. See [WORKER2-REPORT.md](WORKER2-REPORT.md) for analysis and limitations. The adaptive candidate is not approved for production: direct verification wins at 0–50%; eager reference wins at all tested ratios.

Runtime dependency: `cryptography==50.0.0` (`requirements.txt`); upstream license expression is Apache-2.0 OR BSD-3-Clause. No upstream source was copied into this experiment.
