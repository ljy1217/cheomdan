"""Backward-compatible public API for the 첨단2 Merkle research package.

Shared models and verifier bounds are in merkle_common, A2MF framing is in
merkle_wire, and verification algorithms are separate. Existing scripts retain
their import path through this façade.
"""
from merkle_common import (
    Metrics, InclusionProof, FrontierProof, MAX_TREE_SIZE, MAX_TREE_HEIGHT,
    MAX_BATCH_ITEMS, MAX_FRONTIER_NODES, MAX_LEAF_BYTES, MAX_TOTAL_LEAF_BYTES,
    MAX_INDIVIDUAL_PROOF_BYTES, MAX_TOTAL_PATH_PROOF_BYTES,
    MAX_FRONTIER_PROOF_BYTES, MAX_HASH_CALLS, leaf_hash,
    node_hash, build_tree, individual_proof, make_frontier, _hash,
    _valid_size, _valid_verifier_size, _valid_leaf, _valid_index,
    _valid_metrics, _expected_set, _valid_expected_indices,
)
from merkle_wire import parse_frontier_proof, MAX_SERIALIZED_FRONTIER_PROOF_BYTES
from merkle_individual import verify_individual
from merkle_shared_paths import verify_shared_paths
from merkle_frontier_verify import (
    verify_frontier, verify_frontier_compact, verify_frontier_bytes, _verify_frontier_with_hash,
)
