"""Paired comparison of concatenating vs streaming SHA-256 payload assembly."""
import csv
import random
import statistics
import time
import tracemalloc

from merkle_frontier import (
    Metrics,
    build_tree,
    individual_proof,
    make_frontier,
    verify_frontier,
)
from experiments.rejected_hash_streaming import verify_frontier_streaming

SIZES = (64, 256, 1024, 4096)
PATTERNS = ("contiguous", "random", "spaced")
REPETITIONS = 5


def selections(size, pattern):
    count = size // 2
    if pattern == "contiguous":
        return tuple(range(count))
    if pattern == "random":
        return tuple(sorted(random.Random(size * 31 + 17).sample(range(size), count)))
    return tuple((i * size) // count for i in range(count))


def measure(method, verify, expected_hashes):
    timed_metrics = Metrics()
    wall_start = time.perf_counter_ns()
    cpu_start = time.thread_time_ns()
    valid = verify(timed_metrics)
    wall_ns = time.perf_counter_ns() - wall_start
    cpu_ns = time.thread_time_ns() - cpu_start
    if not valid:
        raise RuntimeError(f"{method}: timed result rejected valid root")
    if (timed_metrics.hash_calls, timed_metrics.hash_input_bytes) != expected_hashes:
        raise RuntimeError(f"{method}: hash work differs from counterpart")

    memory_metrics = Metrics()
    tracemalloc.start()
    memory_valid = verify(memory_metrics)
    _, peak = tracemalloc.get_traced_memory()
    tracemalloc.stop()
    if not memory_valid:
        raise RuntimeError(f"{method}: memory replay rejected valid root")
    if (memory_metrics.hash_calls, memory_metrics.hash_input_bytes,
            memory_metrics.hash_payload_allocations) != (
            timed_metrics.hash_calls, timed_metrics.hash_input_bytes,
            timed_metrics.hash_payload_allocations):
        raise RuntimeError(f"{method}: memory replay work differs")
    return wall_ns, cpu_ns, peak, timed_metrics


def main():
    rows = []
    for size in SIZES:
        leaves = tuple((b"leaf:%08d:" % i) + bytes([i % 251]) * 32 for i in range(size))
        levels = build_tree(leaves)
        root = levels[-1][0]
        for pattern in PATTERNS:
            indices = selections(size, pattern)
            picked = tuple((i, leaves[i]) for i in indices)
            frontier = make_frontier(size, picked, levels)
            reference = lambda metrics: verify_frontier(frontier, root, indices, metrics)
            candidate = lambda metrics: verify_frontier_streaming(frontier, root, indices, metrics)

            reference_metrics = Metrics()
            candidate_metrics = Metrics()
            if not reference(reference_metrics) or not candidate(candidate_metrics):
                raise RuntimeError("valid proof set rejected")
            if (reference_metrics.hash_calls, reference_metrics.hash_input_bytes) != (
                    candidate_metrics.hash_calls, candidate_metrics.hash_input_bytes):
                raise RuntimeError("candidate changed SHA-256 call count or input bytes")

            expected = (reference_metrics.hash_calls, reference_metrics.hash_input_bytes)
            functions = {"frontier_reference": reference, "frontier_streaming": candidate}
            for method, verify in functions.items():
                if not verify(Metrics()):
                    raise RuntimeError(f"warm-up failed for {method}")

            for repetition in range(REPETITIONS):
                method_order = ["frontier_reference", "frontier_streaming"]
                random.Random(size * 100 + repetition * 7 + len(pattern)).shuffle(method_order)
                for method in method_order:
                    result = measure(method, functions[method], expected)
                    wall, cpu, peak, metrics = result
                    rows.append({
                        "tree_size": size,
                        "pattern": pattern,
                        "selected_count": len(indices),
                        "repetition": repetition,
                        "method": method,
                        "wall_ns": wall,
                        "cpu_ns": cpu,
                        "tracemalloc_peak_bytes": peak,
                        "hash_calls": metrics.hash_calls,
                        "hash_input_bytes": metrics.hash_input_bytes,
                        "hash_payload_allocations": metrics.hash_payload_allocations,
                    })

    with open("results-2-6.csv", "w", newline="") as out:
        writer = csv.DictWriter(out, fieldnames=rows[0].keys())
        writer.writeheader()
        writer.writerows(rows)

    print("size pattern method median_wall_ms range_wall_ms median_cpu_ms median_peak_bytes payload_allocs")
    for size in SIZES:
        for pattern in PATTERNS:
            for method in ("frontier_reference", "frontier_streaming"):
                subset = [row for row in rows if row["tree_size"] == size
                          and row["pattern"] == pattern and row["method"] == method]
                walls = [row["wall_ns"] / 1e6 for row in subset]
                print(size, pattern, method,
                      f"{statistics.median(walls):.3f}",
                      f"{min(walls):.3f}-{max(walls):.3f}",
                      f"{statistics.median(row['cpu_ns'] for row in subset) / 1e6:.3f}",
                      int(statistics.median(row["tracemalloc_peak_bytes"] for row in subset)),
                      int(statistics.median(row["hash_payload_allocations"] for row in subset)))
    print(f"rows={len(rows)} file=results-2-6.csv")


if __name__ == "__main__":
    main()
