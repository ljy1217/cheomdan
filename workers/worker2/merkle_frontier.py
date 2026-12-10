"""Stateless RFC 9162-style Merkle inclusion proof experiments (complete trees)."""
from __future__ import annotations
import hashlib
from dataclasses import dataclass

# Verifier resource policy. The 2-4/2-6 matrix exercised at most 4,096 leaves,
# 2,048 selected leaves, and 45-byte input leaves. Limits leave substantial
# headroom while bounding attacker-controlled validation and hashing work.
MAX_TREE_SIZE = 1 << 16              # height <= 16 (16x measured tree size)
MAX_BATCH_ITEMS = 1 << 12            # 4,096 proofs/selected leaves
MAX_FRONTIER_NODES = MAX_BATCH_ITEMS * 16
MAX_LEAF_BYTES = 1 << 20             # 1 MiB per leaf
MAX_TOTAL_LEAF_BYTES = 16 << 20      # 16 MiB per verification call


@dataclass
class Metrics:
    hash_calls: int = 0
    hash_input_bytes: int = 0
    hash_payload_allocations: int = 0


@dataclass(frozen=True)
class InclusionProof:
    index: int
    leaf: bytes
    siblings: tuple[bytes, ...]  # bottom-up path


@dataclass(frozen=True)
class FrontierProof:
    tree_size: int
    leaves: tuple[tuple[int, bytes], ...]
    frontier: tuple[tuple[int, int, bytes], ...] # level, node-index-at-level, digest


def _hash(payload: bytes, m: Metrics | None) -> bytes:
    if m is not None:
        m.hash_calls += 1
        m.hash_input_bytes += len(payload)
        m.hash_payload_allocations += 1
    return hashlib.sha256(payload).digest()


def leaf_hash(leaf: bytes, m: Metrics | None = None) -> bytes:
    return _hash(b"\x00" + leaf, m)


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


def _verify_frontier_with_hash(proof: FrontierProof, root: bytes,
                               expected_indices: tuple[int,...], m: Metrics | None,
                               leaf_hash_fn, node_hash_fn) -> bool:
    if type(proof) is not FrontierProof: return False
    n=proof.tree_size
    if (not _valid_verifier_size(n) or type(root) is not bytes or len(root)!=32
            or not _valid_metrics(m) or type(proof.leaves) is not tuple or not proof.leaves
            or len(proof.leaves)>MAX_BATCH_ITEMS or type(proof.frontier) is not tuple
            or len(proof.frontier)>MAX_FRONTIER_NODES
            or not _valid_expected_indices(expected_indices,n)):
        return False
    positions=set()
    total_leaf_bytes=0
    for item in proof.leaves:
        if type(item) is not tuple or len(item)!=2: return False
        i,leaf=item
        if not _valid_index(i,n) or i in positions or not _valid_leaf(leaf): return False
        total_leaf_bytes+=len(leaf)
        if total_leaf_bytes>MAX_TOTAL_LEAF_BYTES: return False
        positions.add(i)
    if positions!=set(expected_indices) or len(positions)!=len(expected_indices): return False
    frontier={}
    for node in proof.frontier:
        if type(node) is not tuple or len(node)!=3: return False
        level,index,digest=node
        if type(level) is not int or type(index) is not int or type(digest) is not bytes or len(digest)!=32: return False
        key=(level,index)
        if key in frontier: return False
        frontier[key]=digest
    active=positions.copy(); expected=set()
    for level in range(n.bit_length()-1):
        for i in active:
            if (i^1) not in active: expected.add((level,i^1))
        active={i>>1 for i in active}
    if set(frontier)!=expected: return False # no missing or superfluous siblings
    active={i:leaf_hash_fn(leaf,m) for i,leaf in proof.leaves}
    for level in range(n.bit_length()-1):
        parents={}
        for parent in sorted({i>>1 for i in active}):
            li=parent*2; ri=li+1
            left=active.get(li,frontier.get((level,li)))
            right=active.get(ri,frontier.get((level,ri)))
            if left is None or right is None: return False
            parents[parent]=node_hash_fn(left,right,m)
        active=parents
    return active.get(0)==root


def verify_frontier(proof: FrontierProof, root: bytes,
                    expected_indices: tuple[int,...], m: Metrics | None = None) -> bool:
    """Reference verifier using concatenated domain-separated SHA-256 payloads."""
    return _verify_frontier_with_hash(proof, root, expected_indices, m, leaf_hash, node_hash)


def verify_frontier_compact(proof: FrontierProof, root: bytes,
                            expected_indices: tuple[int,...],
                            m: Metrics | None = None) -> bool:
    """Verify a frontier using sorted arrays and a two-way merge, without maps/sets."""
    if (type(proof) is not FrontierProof or not _valid_verifier_size(proof.tree_size)
            or type(root) is not bytes or len(root) != 32 or not _valid_metrics(m)
            or type(proof.leaves) is not tuple or not proof.leaves
            or len(proof.leaves)>MAX_BATCH_ITEMS or type(proof.frontier) is not tuple
            or len(proof.frontier)>MAX_FRONTIER_NODES
            or not _valid_expected_indices(expected_indices,proof.tree_size)):
        return False

    n = proof.tree_size
    height = n.bit_length() - 1
    expected = sorted(expected_indices)
    if any(expected[i - 1] == expected[i] for i in range(1, len(expected))):
        return False

    # Validate before sorting so malformed heterogeneous objects fail closed.
    leaf_rows = []
    total_leaf_bytes=0
    for item in proof.leaves:
        if type(item) is not tuple or len(item) != 2:
            return False
        index, leaf = item
        if not _valid_index(index, n) or not _valid_leaf(leaf):
            return False
        total_leaf_bytes+=len(leaf)
        if total_leaf_bytes>MAX_TOTAL_LEAF_BYTES:
            return False
        leaf_rows.append((index, leaf))
    leaf_rows.sort(key=lambda item: item[0])
    if any(leaf_rows[i - 1][0] == leaf_rows[i][0] for i in range(1, len(leaf_rows))):
        return False
    if [index for index, _ in leaf_rows] != expected:
        return False

    frontier_rows = []
    for node in proof.frontier:
        if type(node) is not tuple or len(node) != 3:
            return False
        level, index, digest = node
        if (type(level) is not int or type(index) is not int or type(digest) is not bytes
                or level < 0 or level >= height or index < 0 or index >= (n >> level)
                or len(digest) != 32):
            return False
        frontier_rows.append(node)
    frontier_rows.sort(key=lambda item: (item[0], item[1]))
    for i in range(1, len(frontier_rows)):
        if frontier_rows[i - 1][:2] == frontier_rows[i][:2]:
            return False

    active = [(index, leaf_hash(leaf, m)) for index, leaf in leaf_rows]
    frontier_pos = 0
    for level in range(height):
        # The exact frontier coordinate sequence is derived from selected nodes.
        # It must match the supplied sequence, including no omitted or extra nodes.
        check_pos = frontier_pos
        for i, (index, _) in enumerate(active):
            paired = ((index & 1) == 0 and i + 1 < len(active)
                      and active[i + 1][0] == index + 1)
            if (index & 1) and i > 0:
                paired = active[i - 1][0] == index - 1
            if paired:
                continue
            sibling = index ^ 1
            if (check_pos >= len(frontier_rows)
                    or frontier_rows[check_pos][0] != level
                    or frontier_rows[check_pos][1] != sibling):
                return False
            check_pos += 1
        if check_pos < len(frontier_rows) and frontier_rows[check_pos][0] == level:
            return False

        # Merge active digests with this level's boundary digests in index order.
        # Every encountered sibling pair must be complete before it is hashed.
        active_pos = 0
        merge_frontier_pos = frontier_pos
        next_active = []
        left_digest = None
        pending_parent = None
        while (active_pos < len(active)
               or (merge_frontier_pos < check_pos
                   and frontier_rows[merge_frontier_pos][0] == level)):
            have_active = active_pos < len(active)
            have_frontier = (merge_frontier_pos < check_pos
                             and frontier_rows[merge_frontier_pos][0] == level)
            if have_active and have_frontier:
                active_index = active[active_pos][0]
                frontier_index = frontier_rows[merge_frontier_pos][1]
                if active_index == frontier_index:
                    return False
                take_active = active_index < frontier_index
            else:
                take_active = have_active

            if take_active:
                node_index, digest = active[active_pos]
                active_pos += 1
            else:
                _, node_index, digest = frontier_rows[merge_frontier_pos]
                merge_frontier_pos += 1

            if (node_index & 1) == 0:
                if left_digest is not None:
                    return False
                left_digest = digest
                pending_parent = node_index >> 1
            else:
                if left_digest is None or pending_parent != (node_index >> 1):
                    return False
                next_active.append((pending_parent, node_hash(left_digest, digest, m)))
                left_digest = None
                pending_parent = None

        if left_digest is not None or merge_frontier_pos != check_pos:
            return False
        frontier_pos = check_pos
        active = next_active

    return frontier_pos == len(frontier_rows) and len(active) == 1 and active[0] == (0, root)


def _valid_size(n): return type(n) is int and n>0 and n&(n-1)==0
def _valid_verifier_size(n):
    return (type(n) is int and n>0 and n.bit_length()<=MAX_TREE_SIZE.bit_length()
            and n<=MAX_TREE_SIZE and n&(n-1)==0)
def _valid_leaf(leaf): return type(leaf) is bytes and len(leaf)<=MAX_LEAF_BYTES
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
