"""Stateless RFC 9162-style Merkle inclusion proof experiments (complete trees)."""
from __future__ import annotations
import hashlib
import struct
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
# Canonical wire format overhead: fixed header/counts, 8 bytes per leaf entry,
# and 38 bytes per frontier coordinate+digest. Existing node/leaf limits remain
# the source of truth; this only bounds serialized framing before parsing.
FRONTIER_WIRE_MAGIC = b"A2MF"
FRONTIER_WIRE_VERSION = 1
FRONTIER_WIRE_HEADER_BYTES = 16
MAX_SERIALIZED_FRONTIER_PROOF_BYTES = (
    MAX_TOTAL_LEAF_BYTES + 8 * MAX_BATCH_ITEMS + 38 * MAX_FRONTIER_NODES + 20
)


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



def parse_frontier_proof(encoded: bytes) -> FrontierProof | None:
    """Parse canonical A2MF v1 proof without copying leaf payloads.

    Input must be immutable bytes: leaf memoryviews then remain read-only and
    keep the original bounded wire buffer alive for verification.
    """
    if type(encoded) is not bytes or len(encoded) > MAX_SERIALIZED_FRONTIER_PROOF_BYTES:
        return None
    size = len(encoded)
    if size < FRONTIER_WIRE_HEADER_BYTES + 4:
        return None
    view = memoryview(encoded)
    magic, version, reserved, tree_size, leaf_count = struct.unpack_from(">4sB3sII", view, 0)
    if (magic != FRONTIER_WIRE_MAGIC or version != FRONTIER_WIRE_VERSION
            or reserved != b"\x00\x00\x00" or not _valid_verifier_size(tree_size)
            or leaf_count < 1 or leaf_count > MAX_BATCH_ITEMS
            or leaf_count > tree_size):
        return None
    offset = FRONTIER_WIRE_HEADER_BYTES
    if leaf_count > (size - offset - 4) // 8:
        return None
    leaves = []
    total_leaf_bytes = 0
    for _ in range(leaf_count):
        if offset > size - 8:
            return None
        index, leaf_length = struct.unpack_from(">II", view, offset)
        offset += 8
        if (not _valid_index(index, tree_size) or leaf_length > MAX_LEAF_BYTES
                or leaf_length > size - offset):
            return None
        total_leaf_bytes += leaf_length
        if total_leaf_bytes > MAX_TOTAL_LEAF_BYTES:
            return None
        leaves.append((index, view[offset:offset + leaf_length]))
        offset += leaf_length
    if offset > size - 4:
        return None
    (frontier_count,) = struct.unpack_from(">I", view, offset)
    offset += 4
    if frontier_count > MAX_FRONTIER_NODES:
        return None
    remaining = size - offset
    if frontier_count > remaining // 38 or remaining != frontier_count * 38:
        return None
    frontier = []
    for _ in range(frontier_count):
        level, index = struct.unpack_from(">HI", view, offset)
        offset += 6
        digest = bytes(view[offset:offset + 32])
        offset += 32
        frontier.append((level, index, digest))
    if offset != size:
        return None
    return FrontierProof(tree_size, tuple(leaves), tuple(frontier))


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
