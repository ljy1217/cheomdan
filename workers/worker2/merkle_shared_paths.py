from __future__ import annotations

from merkle_common import InclusionProof, Metrics, MAX_BATCH_ITEMS, MAX_TOTAL_LEAF_BYTES, _valid_expected_indices, _valid_index, _valid_leaf, _valid_metrics, _valid_verifier_size, leaf_hash, node_hash


def verify_shared_paths(proofs: tuple[InclusionProof,...], tree_size: int, root: bytes,
                        expected_indices: tuple[int,...], m: Metrics | None = None) -> bool:
    """Batch-verify ordinary paths, coalescing exact common ancestors in this call only."""
    if (not _valid_verifier_size(tree_size) or type(root) is not bytes or len(root)!=32
            or not _valid_metrics(m) or type(proofs) is not tuple or not proofs
            or len(proofs)>MAX_BATCH_ITEMS or not _valid_expected_indices(expected_indices,tree_size)):
        return False
    height=tree_size.bit_length()-1; by_index={}
    total_leaf_bytes=0
    for p in proofs:
        if type(p) is not InclusionProof: return False
        if not _valid_index(p.index,tree_size) or p.index in by_index or not _valid_leaf(p.leaf): return False
        total_leaf_bytes+=len(p.leaf)
        if total_leaf_bytes>MAX_TOTAL_LEAF_BYTES: return False
        if type(p.siblings) is not tuple or len(p.siblings)!=height or any(type(x) is not bytes or len(x)!=32 for x in p.siblings): return False
        by_index[p.index]=p
    if set(by_index)!=set(expected_indices) or len(by_index)!=len(expected_indices): return False
    active={i:leaf_hash(p.leaf,m) for i,p in by_index.items()}
    for level in range(height):
        # Path siblings are keyed by their exact tree coordinate. Conflicting copies fail closed.
        supplied={}
        for leaf_index,p in by_index.items():
            node_index=leaf_index>>level; sibling_index=node_index^1; value=p.siblings[level]
            prior=supplied.get(sibling_index)
            if prior is not None and prior!=value: return False
            supplied[sibling_index]=value
            if sibling_index in active and active[sibling_index]!=value: return False
        parents={}
        for parent in sorted({i>>1 for i in active}):
            left_index=parent*2; right_index=left_index+1
            left=active.get(left_index, supplied.get(left_index))
            right=active.get(right_index, supplied.get(right_index))
            if left is None or right is None: return False
            parents[parent]=node_hash(left,right,m)
        active=parents
    return active.get(0)==root
