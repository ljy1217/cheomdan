"""Bounded A2MF wire framing for immutable Merkle proof inputs."""
from __future__ import annotations

import struct

from merkle_common import (
    FrontierProof,
    MAX_BATCH_ITEMS,
    MAX_FRONTIER_NODES,
    MAX_LEAF_BYTES,
    MAX_TOTAL_LEAF_BYTES,
    _valid_index,
    _valid_verifier_size,
)

# Canonical wire framing: 16-byte header, an 8-byte prefix per leaf, a
# 4-byte frontier count, and 38 bytes per frontier node. Payload caps below
# are derived from the existing verifier limits; they do not set new limits.
FRONTIER_WIRE_MAGIC = b"A2MF"
FRONTIER_WIRE_VERSION = 1
FRONTIER_WIRE_HEADER_BYTES = 16
MAX_SERIALIZED_FRONTIER_PROOF_BYTES = (
    MAX_TOTAL_LEAF_BYTES + 8 * MAX_BATCH_ITEMS + 38 * MAX_FRONTIER_NODES + 20
)


def parse_frontier_proof(encoded: bytes) -> FrontierProof | None:
    """Parse canonical A2MF v1 without copying leaf payloads.

    Immutable ``bytes`` ensure the returned read-only memory views cannot be
    changed between parsing and verification. The total wire cap is checked
    before creating the view or any per-entry objects.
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
