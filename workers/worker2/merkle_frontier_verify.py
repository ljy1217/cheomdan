from __future__ import annotations

from merkle_common import FrontierProof, Metrics, MAX_BATCH_ITEMS, MAX_FRONTIER_NODES, MAX_TOTAL_LEAF_BYTES, _valid_expected_indices, _valid_index, _valid_leaf, _valid_metrics, _valid_verifier_size, leaf_hash, node_hash
from merkle_wire import parse_frontier_proof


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

def verify_frontier_bytes(encoded: bytes, root: bytes,
                          expected_indices: tuple[int,...],
                          m: Metrics | None = None) -> bool:
    """Validate cheap arguments, parse bounded wire data, then use compact verify."""
    if (type(encoded) is not bytes or type(root) is not bytes or len(root) != 32
            or not _valid_metrics(m) or type(expected_indices) is not tuple
            or not expected_indices or len(expected_indices) > MAX_BATCH_ITEMS):
        return False
    proof = parse_frontier_proof(encoded)
    return proof is not None and verify_frontier_compact(proof, root, expected_indices, m)


