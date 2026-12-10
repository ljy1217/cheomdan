"""Compare bounded zero-copy proof parsing with the bounded copying reference."""
import argparse
import csv
import os
import statistics
import struct
import time
import tracemalloc

from merkle_frontier import (
    Metrics, FrontierProof, MAX_BATCH_ITEMS, MAX_FRONTIER_NODES, MAX_LEAF_BYTES,
    MAX_TOTAL_LEAF_BYTES, MAX_SERIALIZED_FRONTIER_PROOF_BYTES, build_tree, make_frontier, parse_frontier_proof,
    verify_frontier, verify_frontier_compact, verify_frontier_bytes,
    _valid_index, _valid_verifier_size,
)

REPS = 5


def wire_bytes(proof):
    out = bytearray(struct.pack(">4sB3sII", b"A2MF", 1, b"\0\0\0",
                                proof.tree_size, len(proof.leaves)))
    for index, leaf in proof.leaves:
        out.extend(struct.pack(">II", index, len(leaf)))
        out.extend(leaf)
    out.extend(struct.pack(">I", len(proof.frontier)))
    for level, index, digest in proof.frontier:
        out.extend(struct.pack(">HI", level, index))
        out.extend(digest)
    return bytes(out)


def decode_copy_reference(data):
    """A bounded reference decoder that materializes each leaf bytes object."""
    if type(data) is not bytes or len(data) > MAX_SERIALIZED_FRONTIER_PROOF_BYTES or len(data) < 20:
        return None
    magic, version, reserved, tree_size, count = struct.unpack_from(">4sB3sII", data)
    if magic != b"A2MF" or version != 1 or reserved != b"\0\0\0":
        return None
    if (not _valid_verifier_size(tree_size) or count < 1 or count > MAX_BATCH_ITEMS
            or count > tree_size):
        return None
    offset = 16
    leaves = []
    leaf_total = 0
    for _ in range(count):
        if offset > len(data) - 8:
            return None
        index, length = struct.unpack_from(">II", data, offset)
        offset += 8
        if (not _valid_index(index, tree_size) or length > MAX_LEAF_BYTES
                or length > len(data) - offset):
            return None
        leaf_total += length
        if leaf_total > MAX_TOTAL_LEAF_BYTES:
            return None
        leaves.append((index, data[offset:offset + length]))
        offset += length
    if offset > len(data) - 4:
        return None
    (frontier_count,) = struct.unpack_from(">I", data, offset)
    offset += 4
    if frontier_count > MAX_FRONTIER_NODES or frontier_count > (len(data) - offset) // 38:
        return None
    if len(data) - offset != frontier_count * 38:
        return None
    frontier = []
    for _ in range(frontier_count):
        level, index = struct.unpack_from(">HI", data, offset)
        offset += 6
        digest = data[offset:offset + 32]
        offset += 32
        frontier.append((level, index, digest))
    return FrontierProof(tree_size, tuple(leaves), tuple(frontier))


def run(fn):
    metrics = Metrics()
    start = time.perf_counter_ns()
    valid = fn(metrics)
    elapsed = time.perf_counter_ns() - start
    tracemalloc.start()
    replay_metrics = Metrics()
    replay_valid = fn(replay_metrics)
    _, peak = tracemalloc.get_traced_memory()
    tracemalloc.stop()
    if valid != replay_valid or not valid or metrics.hash_calls != replay_metrics.hash_calls:
        raise RuntimeError("non-deterministic or incorrect verifier result")
    return elapsed, peak, metrics


def main(output_path="results-2-10/merkle-wire-benchmark.csv"):
    rows = []
    cases = ((64, 64), (1024, 256), (4096, 4096))
    for count, width in cases:
        if count * width > MAX_TOTAL_LEAF_BYTES:
            raise RuntimeError("benchmark case exceeds existing leaf cap")
        leaves = tuple(bytes([i % 251]) * width for i in range(count))
        levels = build_tree(leaves)
        proof = make_frontier(count, tuple(enumerate(leaves)), levels)
        root = levels[-1][0]
        expected = tuple(range(count))
        encoded = wire_bytes(proof)
        invalid_wires = (
            encoded[:-1], encoded + b"\0",
            encoded[:8] + struct.pack(">I", 3) + encoded[12:],
            encoded[:16] + struct.pack(">I", count) + encoded[20:],
        )
        for invalid in invalid_wires:
            copied = decode_copy_reference(invalid)
            copy_valid = (copied is not None
                          and verify_frontier_compact(copied, root, expected))
            view_valid = verify_frontier_bytes(invalid, root, expected)
            if copy_valid or view_valid or copy_valid != view_valid:
                raise RuntimeError("malformed proof verdict differs between parser paths")
        methods = {
            "capped_dict_object": lambda m: verify_frontier(proof, root, expected, m),
            "capped_compact_object": lambda m: verify_frontier_compact(proof, root, expected, m),
            "bounded_copy_reference": lambda m: verify_frontier_compact(
                decode_copy_reference(encoded), root, expected, m),
            "bounded_wire_views": lambda m: verify_frontier_bytes(
                encoded, root, expected, m),
        }
        measured = {name: {"timings": [], "peaks": [], "metrics": None}
                    for name in methods}
        for repetition in range(REPS):
            ordered = list(methods.items())
            if repetition % 2:
                ordered.reverse()
            for name, fn in ordered:
                elapsed, peak, metrics = run(fn)
                measured[name]["timings"].append(elapsed)
                measured[name]["peaks"].append(peak)
                ref_metrics = measured[name]["metrics"]
                if ref_metrics is None:
                    measured[name]["metrics"] = metrics
                elif (metrics.hash_calls, metrics.hash_input_bytes) != (
                        ref_metrics.hash_calls, ref_metrics.hash_input_bytes):
                    raise RuntimeError("hash work differs between repetitions")
        work_shapes = {(result["metrics"].hash_calls, result["metrics"].hash_input_bytes)
                       for result in measured.values()}
        if len(work_shapes) != 1:
            raise RuntimeError("hash-call count or hash input differs across methods")
        for name, result in measured.items():
            timings, peaks = result["timings"], result["peaks"]
            ref_metrics = result["metrics"]
            rows.append({"leaf_count": count, "leaf_bytes_each": width,
                         "wire_bytes": len(encoded), "method": name, "reps": REPS,
                         "median_wall_ns": int(statistics.median(timings)),
                         "min_wall_ns": min(timings), "max_wall_ns": max(timings),
                         "median_tracemalloc_peak_bytes": int(statistics.median(peaks)),
                         "hash_calls": ref_metrics.hash_calls,
                         "hash_input_bytes": ref_metrics.hash_input_bytes})
    path = output_path
    output_dir = os.path.dirname(path)
    if output_dir:
        os.makedirs(output_dir, exist_ok=True)
    with open(path, "w", newline="") as output:
        writer = csv.DictWriter(output, fieldnames=rows[0].keys(), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)
    for row in rows:
        print(row)
    print(f"rows={len(rows)} output={path}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", default="results-2-10/merkle-wire-benchmark.csv")
    main(parser.parse_args().output)
