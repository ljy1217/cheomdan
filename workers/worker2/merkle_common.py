"""Stateless RFC 9162-style Merkle inclusion proof experiments (complete trees)."""
from __future__ import annotations
import hashlib
from dataclasses import dataclass

# Verifier resource policy. The 2-4/2-6 matrix exercised at most 4,096 leaves,
# 2,048 selected leaves, and 45-byte input leaves. Limits leave substantial
# headroom while bounding attacker-controlled validation and hashing work.
MAX_TREE_SIZE = 1 << 16              # height <= 16 (16x measured tree size)
MAX_TREE_HEIGHT = MAX_TREE_SIZE.bit_length() - 1
MAX_BATCH_ITEMS = 1 << 12            # 4,096 proofs/selected leaves
MAX_FRONTIER_NODES = MAX_BATCH_ITEMS * 16
MAX_LEAF_BYTES = 1 << 20             # 1 MiB per leaf
MAX_TOTAL_LEAF_BYTES = 16 << 20      # 16 MiB per verification call
# Logical serialized proof payload bounds implied by the existing structural
# limits. They exclude Python object/container overhead, which is not wire data.
MAX_INDIVIDUAL_PROOF_BYTES = MAX_LEAF_BYTES + MAX_TREE_HEIGHT * 32
MAX_TOTAL_PATH_PROOF_BYTES = MAX_TOTAL_LEAF_BYTES + MAX_BATCH_ITEMS * MAX_TREE_HEIGHT * 32
MAX_FRONTIER_PROOF_BYTES = MAX_TOTAL_LEAF_BYTES + MAX_FRONTIER_NODES * 32
# At most one leaf hash per selected item and one parent hash per selected item
# per level. This conservative bound applies to every supported verifier.
MAX_HASH_CALLS = MAX_BATCH_ITEMS * (MAX_TREE_HEIGHT + 1)


@dataclass
class Metrics:
    hash_calls: int = 0
    hash_input_bytes: int = 0
    hash_payload_allocations: int = 0


@dataclass(frozen=True)
class InclusionProof:
    index: int
    leaf: bytes | memoryview
    siblings: tuple[bytes, ...]  # bottom-up path


@dataclass(frozen=True)
class FrontierProof:
    tree_size: int
    leaves: tuple[tuple[int, bytes | memoryview], ...]
    frontier: tuple[tuple[int, int, bytes], ...] # level, node-index-at-level, digest



def _hash(payload: bytes, m: Metrics | None) -> bytes:
    if m is not None:
        m.hash_calls += 1
        m.hash_input_bytes += len(payload)
        m.hash_payload_allocations += 1
    return hashlib.sha256(payload).digest()


def leaf_hash(leaf: bytes | memoryview, m: Metrics | None = None) -> bytes:
    if type(leaf) is bytes:
        return _hash(b"\x00" + leaf, m)
    digest = hashlib.sha256()
    digest.update(b"\x00")
    digest.update(leaf)
    if m is not None:
        m.hash_calls += 1
        m.hash_input_bytes += 1 + leaf.nbytes
    return digest.digest()


def node_hash(left: bytes, right: bytes, m: Metrics | None = None) -> bytes:
    return _hash(b"\x01" + left + right, m)


def build_tree(leaves: tuple[bytes, ...], m: Metrics | None = None):
    n = len(leaves)
    if n < 1 or n & (n - 1):
        raise ValueError("experiment requires a nonempty power-of-two leaf count")
    levels = [[leaf_hash(x, m) for x in leaves]]
    while len(levels[-1]) > 1:
        row=levels[-1]
        levels.append([node_hash(row[i],row[i+1],m) for i in range(0,len(row),2)])
    return levels


def individual_proof(index: int, leaf: bytes, levels) -> InclusionProof:
    if index < 0 or index >= len(levels[0]): raise ValueError("index out of range")
    i=index; path=[]
    for level in levels[:-1]:
        path.append(level[i ^ 1]); i >>= 1
    return InclusionProof(index,leaf,tuple(path))


def make_frontier(tree_size: int, leaves: tuple[tuple[int,bytes],...], levels) -> FrontierProof:
    if not _valid_size(tree_size): raise ValueError("tree size must be power of two")
    active={i for i,_ in leaves}; nodes=[]
    for level in range(tree_size.bit_length()-1):
        row=levels[level]
        for i in sorted(active):
            sib=i^1
            if sib not in active: nodes.append((level,sib,row[sib]))
        active={i>>1 for i in active}
    return FrontierProof(tree_size,tuple(leaves),tuple(sorted(set(nodes))))


def _valid_size(n): return type(n) is int and n>0 and n&(n-1)==0
def _valid_verifier_size(n):
    return (type(n) is int and n>0 and n.bit_length()<=MAX_TREE_SIZE.bit_length()
            and n<=MAX_TREE_SIZE and n&(n-1)==0)
def _valid_leaf(leaf):
    if type(leaf) is bytes:
        return len(leaf) <= MAX_LEAF_BYTES
    return (type(leaf) is memoryview and leaf.readonly and leaf.ndim == 1
            and leaf.itemsize == 1 and leaf.format == "B"
            and leaf.contiguous and leaf.nbytes <= MAX_LEAF_BYTES)
def _valid_index(i,n):
    return type(i) is int and i>=0 and i.bit_length()<=n.bit_length() and i<n
def _valid_metrics(m):
    return m is None or (type(m) is Metrics and all(
        type(value) is int and value >= 0
        for value in (m.hash_calls, m.hash_input_bytes, m.hash_payload_allocations)))
def _expected_set(indices,n):
    return type(indices) is tuple and bool(indices) and all(_valid_index(i,n) for i in indices) and len(set(indices))==len(indices)
def _valid_expected_indices(indices,n):
    return type(indices) is tuple and 0<len(indices)<=MAX_BATCH_ITEMS and _expected_set(indices,n)
