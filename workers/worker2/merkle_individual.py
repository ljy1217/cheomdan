from __future__ import annotations

from merkle_common import InclusionProof, Metrics, _valid_index, _valid_leaf, _valid_metrics, _valid_verifier_size, leaf_hash, node_hash


def verify_individual(proof: InclusionProof, tree_size: int, root: bytes, m: Metrics | None = None) -> bool:
    if type(proof) is not InclusionProof or not _valid_verifier_size(tree_size) or type(root) is not bytes or len(root)!=32 or not _valid_metrics(m) or not _valid_index(proof.index,tree_size): return False
    height=tree_size.bit_length()-1
    if type(proof.siblings) is not tuple or len(proof.siblings)!=height or not _valid_leaf(proof.leaf): return False
    if any(type(x) is not bytes or len(x)!=32 for x in proof.siblings): return False
    current=leaf_hash(proof.leaf,m); i=proof.index
    for sibling in proof.siblings:
        current=node_hash(sibling,current,m) if i&1 else node_hash(current,sibling,m)
        i >>= 1
    return current==root
