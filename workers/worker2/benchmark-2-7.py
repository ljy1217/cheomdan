"""Paired resource-cap overhead benchmark; uncapped reference copied from 2-6."""
import csv
import random
import statistics
import time
import tracemalloc

from merkle_frontier import (
    Metrics, FrontierProof, build_tree, make_frontier,
    verify_frontier, _valid_size, _valid_metrics,
    leaf_hash, node_hash,
)

SIZES = (64, 256, 1024, 4096)
PATTERNS = ("contiguous", "random", "spaced")
REPETITIONS = 5


def baseline_valid_index(index, size):
    return type(index) is int and 0 <= index < size


def baseline_expected_set(indices, size):
    return (type(indices) is tuple and bool(indices)
            and all(baseline_valid_index(index, size) for index in indices)
            and len(set(indices)) == len(indices))


def baseline_verify_frontier(proof, root, expected_indices, metrics=None):
    """2-6 verifier body before resource checks, kept only as a benchmark reference."""
    if type(proof) is not FrontierProof:
        return False
    n = proof.tree_size
    if (not _valid_size(n) or type(root) is not bytes or len(root) != 32
            or not _valid_metrics(metrics) or type(proof.leaves) is not tuple
            or not proof.leaves or type(proof.frontier) is not tuple
            or not baseline_expected_set(expected_indices, n)):
        return False
    positions = set()
    for item in proof.leaves:
        if type(item) is not tuple or len(item) != 2:
            return False
        index, leaf = item
        if not baseline_valid_index(index, n) or index in positions or type(leaf) is not bytes:
            return False
        positions.add(index)
    if positions != set(expected_indices) or len(positions) != len(expected_indices):
        return False
    frontier = {}
    for node in proof.frontier:
        if type(node) is not tuple or len(node) != 3:
            return False
        level, index, digest = node
        if type(level) is not int or type(index) is not int or type(digest) is not bytes or len(digest) != 32:
            return False
        key = (level, index)
        if key in frontier:
            return False
        frontier[key] = digest
    active = positions.copy()
    expected = set()
    for level in range(n.bit_length() - 1):
        for index in active:
            if (index ^ 1) not in active:
                expected.add((level, index ^ 1))
        active = {index >> 1 for index in active}
    if set(frontier) != expected:
        return False
    active = {index: leaf_hash(leaf, metrics) for index, leaf in proof.leaves}
    for level in range(n.bit_length() - 1):
        parents = {}
        for parent in sorted({index >> 1 for index in active}):
            left_index = parent * 2
            right_index = left_index + 1
            left = active.get(left_index, frontier.get((level, left_index)))
            right = active.get(right_index, frontier.get((level, right_index)))
            if left is None or right is None:
                return False
            parents[parent] = node_hash(left, right, metrics)
        active = parents
    return active.get(0) == root


def select(size, pattern):
    count = size // 2
    if pattern == "contiguous":
        return tuple(range(count))
    if pattern == "random":
        return tuple(sorted(random.Random(size * 31 + 17).sample(range(size), count)))
    return tuple((i * size) // count for i in range(count))


def measure(function):
    metrics = Metrics()
    wall_start = time.perf_counter_ns()
    cpu_start = time.thread_time_ns()
    valid = function(metrics)
    wall = time.perf_counter_ns() - wall_start
    cpu = time.thread_time_ns() - cpu_start
    if not valid:
        raise RuntimeError("valid proof was rejected")
    memory_metrics = Metrics()
    tracemalloc.start()
    memory_valid = function(memory_metrics)
    _, peak = tracemalloc.get_traced_memory()
    tracemalloc.stop()
    if not memory_valid or memory_metrics != metrics:
        raise RuntimeError("timing and memory replays disagree")
    return wall, cpu, peak, metrics


def main():
    rows = []
    for size in SIZES:
        leaves = tuple((b"leaf:%08d:" % i) + bytes([i % 251]) * 32 for i in range(size))
        levels = build_tree(leaves)
        root = levels[-1][0]
        for pattern in PATTERNS:
            indices = select(size, pattern)
            selected = tuple((index, leaves[index]) for index in indices)
            proof = make_frontier(size, selected, levels)
            funcs = {
                "baseline_uncapped": lambda m: baseline_verify_frontier(proof, root, indices, m),
                "resource_capped": lambda m: verify_frontier(proof, root, indices, m),
            }
            for fn in funcs.values():
                if not fn(Metrics()):
                    raise RuntimeError("warm-up failed")
            for repetition in range(REPETITIONS):
                order = list(funcs)
                random.Random(size * 101 + repetition * 11 + len(pattern)).shuffle(order)
                for name in order:
                    wall, cpu, peak, metrics = measure(funcs[name])
                    rows.append({
                        "tree_size": size,
                        "height": size.bit_length() - 1,
                        "pattern": pattern,
                        "selected_count": len(indices),
                        "repetition": repetition,
                        "method": name,
                        "wall_ns": wall,
                        "cpu_ns": cpu,
                        "tracemalloc_peak_bytes": peak,
                        "hash_calls": metrics.hash_calls,
                        "hash_input_bytes": metrics.hash_input_bytes,
                        "hash_payload_allocations": metrics.hash_payload_allocations,
                        "valid": True,
                    })
    with open("results-2-7.csv", "w", newline="") as out:
        writer = csv.DictWriter(out, fieldnames=rows[0].keys())
        writer.writeheader()
        writer.writerows(rows)

    print("tree pattern method median_wall_ms range_wall_ms median_cpu_ms median_peak_bytes hash_calls")
    for size in SIZES:
        for pattern in PATTERNS:
            for method in ("baseline_uncapped", "resource_capped"):
                subset = [row for row in rows if row["tree_size"] == size
                          and row["pattern"] == pattern and row["method"] == method]
                wall_values = [row["wall_ns"] / 1e6 for row in subset]
                print(size, pattern, method,
                      f"{statistics.median(wall_values):.3f}",
                      f"{min(wall_values):.3f}-{max(wall_values):.3f}",
                      f"{statistics.median(row['cpu_ns'] for row in subset) / 1e6:.3f}",
                      int(statistics.median(row["tracemalloc_peak_bytes"] for row in subset)),
                      int(statistics.median(row["hash_calls"] for row in subset)))
    print(f"rows={len(rows)} file=results-2-7.csv")


if __name__ == "__main__":
    main()
