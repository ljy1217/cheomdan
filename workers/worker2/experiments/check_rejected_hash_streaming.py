"""Manual check for a rejected hash-streaming experiment; never run by CI."""
from dataclasses import replace
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from experiments.rejected_hash_streaming import verify_frontier_streaming
from merkle_frontier import Metrics, build_tree, make_frontier, verify_frontier


def main() -> None:
    leaves = tuple(("leaf-%d" % index).encode() for index in range(16))
    levels = build_tree(leaves)
    selected = tuple((index, leaves[index]) for index in (0, 1, 2, 7, 8, 15))
    proof = make_frontier(len(leaves), selected, levels)
    root = levels[-1][0]
    indices = tuple(index for index, _ in selected)

    baseline_metrics = Metrics()
    candidate_metrics = Metrics()
    assert verify_frontier(proof, root, indices, baseline_metrics)
    assert verify_frontier_streaming(proof, root, indices, candidate_metrics)
    assert (baseline_metrics.hash_calls, baseline_metrics.hash_input_bytes) == (
        candidate_metrics.hash_calls, candidate_metrics.hash_input_bytes
    )
    assert candidate_metrics.hash_payload_allocations == 0

    bad = replace(proof, leaves=proof.leaves[:-1])
    assert not verify_frontier(bad, root, indices)
    assert not verify_frontier_streaming(bad, root, indices)
    print("REJECTED_HASH_STREAMING_MANUAL_CHECK_PASS (not a production or CI candidate)")


if __name__ == "__main__":
    main()
