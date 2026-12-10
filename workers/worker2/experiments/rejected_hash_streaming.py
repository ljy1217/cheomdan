"""Rejected candidate: incremental SHA-256 updates instead of payload concatenation.

This experiment is deliberately isolated from the reference API. Benchmark results
showed broadly slower verification for less than 0.03% peak-allocation reduction.
"""
import hashlib

from merkle_frontier import _verify_frontier_with_hash


def _hash_streaming(parts: tuple[bytes, ...], metrics) -> bytes:
    digest = hashlib.sha256()
    total = 0
    for part in parts:
        digest.update(part)
        total += len(part)
    if metrics is not None:
        metrics.hash_calls += 1
        metrics.hash_input_bytes += total
    return digest.digest()


def _leaf_hash(leaf: bytes, metrics) -> bytes:
    return _hash_streaming((b"\x00", leaf), metrics)


def _node_hash(left: bytes, right: bytes, metrics) -> bytes:
    return _hash_streaming((b"\x01", left, right), metrics)


def verify_frontier_streaming(proof, root, expected_indices, metrics=None) -> bool:
    """Same frontier validation and hash input as reference, with incremental updates."""
    return _verify_frontier_with_hash(proof, root, expected_indices, metrics,
                                      _leaf_hash, _node_hash)
