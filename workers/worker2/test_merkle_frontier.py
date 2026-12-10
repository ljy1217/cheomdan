import unittest
from dataclasses import replace
from merkle_frontier import (Metrics, InclusionProof, build_tree, individual_proof,
    make_frontier, verify_individual, verify_shared_paths, verify_frontier,
    verify_frontier_compact, verify_frontier_bytes, parse_frontier_proof, FrontierProof, leaf_hash, node_hash, MAX_TREE_SIZE, MAX_SERIALIZED_FRONTIER_PROOF_BYTES,
    MAX_BATCH_ITEMS, MAX_FRONTIER_NODES, MAX_LEAF_BYTES, MAX_TOTAL_LEAF_BYTES)
from merkle_frontier import (MAX_TREE_HEIGHT, MAX_INDIVIDUAL_PROOF_BYTES,
    MAX_TOTAL_PATH_PROOF_BYTES, MAX_FRONTIER_PROOF_BYTES, MAX_HASH_CALLS)
from experiments.rejected_hash_streaming import verify_frontier_streaming

def encode_wire(proof):
    import struct
    out=bytearray(struct.pack(">4sB3sII",b"A2MF",1,b"\x00\x00\x00",proof.tree_size,len(proof.leaves)))
    for index,leaf in proof.leaves:
        out.extend(struct.pack(">II",index,len(leaf))); out.extend(leaf)
    out.extend(struct.pack(">I",len(proof.frontier)))
    for level,index,digest in proof.frontier:
        out.extend(struct.pack(">HI",level,index)); out.extend(digest)
    return bytes(out)

class MerkleTests(unittest.TestCase):
 def fixture(self,n=16):
    leaves=tuple(("leaf-%d"%i).encode() for i in range(n)); levels=build_tree(leaves)
    ix=(0,1,2,7,8,15); proofs=tuple(individual_proof(i,leaves[i],levels) for i in ix)
    picked=tuple((i,leaves[i]) for i in ix)
    return leaves,levels[-1][0],proofs,make_frontier(n,picked,levels)
 def test_same_leaf_set_and_root_all_modes(self):
    _,root,proofs,frontier=self.fixture()
    self.assertTrue(all(verify_individual(p,16,root) for p in proofs))
    expected=tuple(p.index for p in proofs)
    self.assertTrue(verify_shared_paths(proofs,16,root,expected))
    self.assertTrue(verify_frontier(frontier,root,expected))
    self.assertTrue(verify_frontier_compact(frontier,root,expected))
    self.assertTrue(verify_frontier_streaming(frontier,root,expected))
    self.assertTrue(verify_frontier_compact(frontier,root,tuple(reversed(expected))))
 def test_bad_leaf_and_bad_sibling_rejected(self):
    leaves,root,proofs,frontier=self.fixture()
    bad=replace(proofs[0],leaf=b"not the committed leaf")
    self.assertFalse(verify_individual(bad,16,root))
    expected=tuple(p.index for p in proofs)
    self.assertFalse(verify_shared_paths((bad,*proofs[1:]),16,root,expected))
    nodes=list(frontier.frontier); level,index,digest=nodes[0]
    nodes[0]=(level,index,bytes([digest[0]^1])+digest[1:])
    self.assertFalse(verify_frontier(replace(frontier,frontier=tuple(nodes)),root,tuple(i for i,_ in frontier.leaves)))
    self.assertFalse(verify_frontier_compact(replace(frontier,frontier=tuple(nodes)),root,tuple(i for i,_ in frontier.leaves)))
    self.assertFalse(verify_frontier_streaming(replace(frontier,frontier=tuple(nodes)),root,tuple(i for i,_ in frontier.leaves)))
 def test_missing_extra_and_duplicate_frontier_rejected(self):
    _,root,_,f=self.fixture(); expected=tuple(i for i,_ in f.leaves)
    self.assertFalse(verify_frontier(replace(f,frontier=f.frontier[:-1]),root,expected))
    self.assertFalse(verify_frontier_compact(replace(f,frontier=f.frontier[:-1]),root,expected))
    self.assertFalse(verify_frontier(replace(f,frontier=f.frontier+((99,0,b"x"*32),)),root,expected))
    self.assertFalse(verify_frontier_compact(replace(f,frontier=f.frontier+((99,0,b"x"*32),)),root,expected))
    self.assertFalse(verify_frontier(replace(f,frontier=f.frontier+(f.frontier[0],)),root,expected))
    self.assertFalse(verify_frontier_compact(replace(f,frontier=f.frontier+(f.frontier[0],)),root,expected))
    omitted=replace(f,leaves=f.leaves[:-1])
    self.assertFalse(verify_frontier(omitted,root,expected))
    self.assertFalse(verify_frontier_compact(omitted,root,expected))
 def test_conflicting_duplicate_sibling_and_duplicate_index_rejected(self):
    _,root,proofs,_=self.fixture()
    # proofs for leaves 0 and 1 share the same level-1 sibling subtree.
    p=list(proofs); target=1; sib=p[target].siblings[1]
    changed=bytes([sib[0]^1])+sib[1:]
    p[target]=replace(p[target],siblings=(p[target].siblings[0],changed,*p[target].siblings[2:]))
    expected=tuple(x.index for x in proofs)
    self.assertFalse(verify_shared_paths(tuple(p),16,root,expected))
    self.assertFalse(verify_shared_paths((proofs[0],proofs[0]),16,root,expected))
    self.assertFalse(verify_shared_paths(proofs[:-1],16,root,expected))
 def test_abnormal_indices_sizes_paths_and_single_leaf(self):
    _,root,proofs,_=self.fixture()
    self.assertFalse(verify_individual(replace(proofs[0],index=-1),16,root))
    self.assertFalse(verify_individual(replace(proofs[0],index=16),16,root))
    self.assertFalse(verify_individual(replace(proofs[0],index=True),16,root))
    self.assertFalse(verify_individual(replace(proofs[0],siblings=()),16,root))
    self.assertFalse(verify_shared_paths(proofs,12,root,tuple(p.index for p in proofs)))
    levels=build_tree((b"only",)); p=individual_proof(0,b"only",levels); root1=levels[-1][0]
    f=make_frontier(1,((0,b"only"),),levels)
    self.assertTrue(verify_individual(p,1,root1)); self.assertTrue(verify_frontier(f,root1,(0,)))
    self.assertTrue(verify_frontier_compact(f,root1,(0,)))
 def test_malformed_external_objects_return_false(self):
    _,root,proofs,f=self.fixture(); expected=tuple(p.index for p in proofs)
    malformed_individual=(None,object(),replace(proofs[0],siblings=None),replace(proofs[0],siblings=[*proofs[0].siblings]))
    for p in malformed_individual:
        self.assertFalse(verify_individual(p,16,root))
    malformed_batches=(None,object(),(None,), (replace(proofs[0],siblings=None),))
    for batch in malformed_batches:
        self.assertFalse(verify_shared_paths(batch,16,root,expected))
    bad_frontiers=(None,object(),replace(f,tree_size=None),replace(f,tree_size=12),replace(f,leaves=None),
                   replace(f,leaves=((0,),)),replace(f,frontier=None),replace(f,frontier=((0,1),)),
                   replace(f,frontier=[[0,1,b"x"*32]]),
                   replace(f,frontier=((0,True,b"x"*32),)),
                   replace(f,frontier=((0,999,b"x"*32),)),
                   replace(f,frontier=((0,1,b"short"),)),
                   replace(f,leaves=((0,b"a"),(0,b"b"))))
    for bad in bad_frontiers:
        self.assertFalse(verify_frontier(bad,root,expected))
        self.assertFalse(verify_frontier_compact(bad,root,expected))
    self.assertFalse(verify_shared_paths(proofs,16,root,expected,object()))
    self.assertFalse(verify_frontier(f,root,expected,object()))
    self.assertFalse(verify_frontier_compact(f,root,expected,object()))
    self.assertFalse(verify_frontier_streaming(f,root,expected,object()))
    self.assertFalse(verify_frontier_compact(f,root,list(expected)))
    self.assertFalse(verify_frontier_compact(f,root,expected+(expected[0],)))
    self.assertFalse(verify_frontier_compact(f,root,(0,"bad")))
    self.assertFalse(verify_frontier_compact(f,root,(True,)))
    self.assertFalse(verify_frontier_compact(f,root,(object(),)))
    bad_metrics=Metrics(); bad_metrics.hash_calls=None
    self.assertFalse(verify_individual(proofs[0],16,root,bad_metrics))
    self.assertFalse(verify_shared_paths(proofs,16,root,expected,bad_metrics))
    self.assertFalse(verify_frontier(f,root,expected,bad_metrics))
 def test_hash_call_reduction_for_dense_paths(self):
    n=256; leaves=tuple(("x%d"%i).encode() for i in range(n)); levels=build_tree(leaves)
    ix=tuple(range(n//2)); proofs=tuple(individual_proof(i,leaves[i],levels) for i in ix)
    picked=tuple((i,leaves[i]) for i in ix); f=make_frontier(n,picked,levels)
    a=Metrics(); b=Metrics(); c=Metrics(); d=Metrics()
    self.assertTrue(all(verify_individual(p,n,levels[-1][0],a) for p in proofs))
    self.assertTrue(verify_shared_paths(proofs,n,levels[-1][0],ix,b))
    self.assertTrue(verify_frontier(f,levels[-1][0],ix,c))
    self.assertTrue(verify_frontier_compact(f,levels[-1][0],ix,d))
    self.assertLess(b.hash_calls,a.hash_calls); self.assertLess(c.hash_calls,a.hash_calls)
    self.assertEqual(d.hash_calls,c.hash_calls)
    self.assertEqual(d.hash_input_bytes,c.hash_input_bytes)
    self.assertEqual(d.hash_payload_allocations,c.hash_payload_allocations)
    self.assertLessEqual(max(a.hash_calls,b.hash_calls,c.hash_calls,d.hash_calls),MAX_HASH_CALLS)
    self.assertFalse(verify_frontier_compact(f,bytes([levels[-1][0][0]^1])+levels[-1][0][1:],ix))
    self.assertFalse(verify_frontier_compact(f,levels[-1][0],ix[:-1]))

 def test_tree_height_limit_inclusive_and_overflow_fails_closed(self):
    n=MAX_TREE_SIZE; leaf=b"edge"; siblings=tuple(bytes([i])*32 for i in range(n.bit_length()-1))
    current=leaf_hash(leaf)
    for sibling in siblings: current=node_hash(current,sibling)
    p=InclusionProof(0,leaf,siblings)
    self.assertTrue(verify_individual(p,n,current))
    self.assertTrue(verify_shared_paths((p,),n,current,(0,)))
    frontier=tuple((level,1,sibling) for level,sibling in enumerate(siblings))
    fp=FrontierProof(n,((0,leaf),),frontier)
    self.assertTrue(verify_frontier(fp,current,(0,)))
    self.assertTrue(verify_frontier_compact(fp,current,(0,)))
    too_large=n*2
    measured=Metrics()
    self.assertFalse(verify_individual(InclusionProof(0,leaf,()),too_large,current,measured))
    self.assertEqual(measured.hash_calls,0)
    self.assertFalse(verify_shared_paths((InclusionProof(0,leaf,()),),too_large,current,(0,),measured))
    self.assertEqual(measured.hash_calls,0)
    oversized=FrontierProof(too_large,((0,leaf),),())
    self.assertFalse(verify_frontier(oversized,current,(0,),measured))
    self.assertEqual(measured.hash_calls,0)
    self.assertFalse(verify_frontier_compact(oversized,current,(0,),measured))
    self.assertEqual(measured.hash_calls,0)
    huge_integer=1<<1_000_000
    self.assertFalse(verify_individual(InclusionProof(0,leaf,()),huge_integer,current))
    self.assertFalse(verify_frontier(FrontierProof(16,((0,leaf),),()),current,(huge_integer,)))

 def test_batch_limit_inclusive_and_overflow_fails_closed(self):
    n=MAX_BATCH_ITEMS; leaves=tuple(b"x" for _ in range(n)); levels=build_tree(leaves)
    indices=tuple(range(n)); picked=tuple(enumerate(leaves)); proofs=tuple(
      individual_proof(i,leaf,levels) for i,leaf in picked)
    frontier=make_frontier(n,picked,levels)
    shared_metrics=Metrics(); frontier_metrics=Metrics(); compact_metrics=Metrics()
    self.assertTrue(verify_shared_paths(proofs,n,levels[-1][0],indices,shared_metrics))
    self.assertTrue(verify_frontier(frontier,levels[-1][0],indices,frontier_metrics))
    self.assertTrue(verify_frontier_compact(frontier,levels[-1][0],indices,compact_metrics))
    self.assertLessEqual(max(shared_metrics.hash_calls,frontier_metrics.hash_calls,
                             compact_metrics.hash_calls),MAX_HASH_CALLS)
    larger=MAX_BATCH_ITEMS+1; too_many_indices=tuple(range(larger))
    too_many_proofs=(None,)*larger
    self.assertFalse(verify_shared_paths(too_many_proofs,larger*2,b"r"*32,too_many_indices))
    over=FrontierProof(larger*2,tuple((i,b"x") for i in range(larger)),())
    measured=Metrics()
    self.assertFalse(verify_frontier(over,b"r"*32,too_many_indices,measured))
    self.assertEqual(measured.hash_calls,0)
    self.assertFalse(verify_frontier_compact(over,b"r"*32,too_many_indices,measured))
    self.assertEqual(measured.hash_calls,0)

 def test_explicit_proof_byte_and_hash_call_budgets(self):
    _,root,proofs,frontier=self.fixture()
    expected=tuple(p.index for p in proofs)
    self.assertEqual(MAX_TREE_HEIGHT,16)
    self.assertEqual(MAX_INDIVIDUAL_PROOF_BYTES,MAX_LEAF_BYTES+MAX_TREE_HEIGHT*32)
    self.assertEqual(MAX_TOTAL_PATH_PROOF_BYTES,
                     MAX_TOTAL_LEAF_BYTES+MAX_BATCH_ITEMS*MAX_TREE_HEIGHT*32)
    self.assertEqual(MAX_FRONTIER_PROOF_BYTES,
                     MAX_TOTAL_LEAF_BYTES+MAX_FRONTIER_NODES*32)
    self.assertEqual(MAX_HASH_CALLS,MAX_BATCH_ITEMS*(MAX_TREE_HEIGHT+1))
    shared=Metrics(); frontier_m=Metrics(); compact=Metrics()
    self.assertTrue(verify_shared_paths(proofs,16,root,expected,shared))
    self.assertTrue(verify_frontier(frontier,root,expected,frontier_m))
    self.assertTrue(verify_frontier_compact(frontier,root,expected,compact))
    self.assertLessEqual(max(shared.hash_calls,frontier_m.hash_calls,compact.hash_calls),
                         MAX_HASH_CALLS)

 def test_frontier_and_leaf_byte_caps(self):
    root=b"r"*32; leaves=((0,b"x"),); indices=(0,)
    huge_frontier=FrontierProof(MAX_TREE_SIZE,leaves,
      ((0,1,b"x"*32),)*(MAX_FRONTIER_NODES+1))
    measured=Metrics()
    self.assertFalse(verify_frontier(huge_frontier,root,indices,measured))
    self.assertEqual(measured.hash_calls,0)
    self.assertFalse(verify_frontier_compact(huge_frontier,root,indices,measured))
    self.assertEqual(measured.hash_calls,0)
    max_leaf=b"z"*MAX_LEAF_BYTES; exact_root=leaf_hash(max_leaf)
    self.assertTrue(verify_individual(InclusionProof(0,max_leaf,()),1,exact_root))
    self.assertFalse(verify_individual(InclusionProof(0,max_leaf+b"z",()),1,exact_root))
    self.assertFalse(verify_shared_paths((InclusionProof(0,max_leaf+b"z",()),),1,exact_root,(0,)))
    exact_leaves=tuple(b"a"*MAX_LEAF_BYTES for _ in range(16))
    exact_levels=build_tree(exact_leaves); exact_indices=tuple(range(16))
    exact_picked=tuple(enumerate(exact_leaves)); exact_proofs=tuple(
      individual_proof(i,leaf,exact_levels) for i,leaf in exact_picked)
    exact_frontier=make_frontier(16,exact_picked,exact_levels)
    self.assertEqual(sum(map(len,exact_leaves)),MAX_TOTAL_LEAF_BYTES)
    self.assertTrue(verify_shared_paths(exact_proofs,16,exact_levels[-1][0],exact_indices))
    self.assertTrue(verify_frontier(exact_frontier,exact_levels[-1][0],exact_indices))
    self.assertTrue(verify_frontier_compact(exact_frontier,exact_levels[-1][0],exact_indices))
    over_leaves=(*exact_leaves,b"b",*(b"c" for _ in range(15)))
    over_levels=build_tree(over_leaves); over_indices=tuple(range(17))
    over_picked=tuple((i,over_leaves[i]) for i in over_indices)
    over_proofs=tuple(individual_proof(i,leaf,over_levels) for i,leaf in over_picked)
    over_frontier=make_frontier(32,over_picked,over_levels)
    self.assertEqual(sum(map(len,over_leaves[:17])),MAX_TOTAL_LEAF_BYTES+1)
    measured=Metrics()
    self.assertFalse(verify_shared_paths(over_proofs,32,over_levels[-1][0],over_indices,measured))
    self.assertEqual(measured.hash_calls,0)
    self.assertFalse(verify_frontier(over_frontier,over_levels[-1][0],over_indices,measured))
    self.assertEqual(measured.hash_calls,0)
    self.assertFalse(verify_frontier_compact(over_frontier,over_levels[-1][0],over_indices,measured))
    self.assertEqual(measured.hash_calls,0)

 def test_streaming_hash_candidate_exact_reference_parity(self):
    _,root,_,f=self.fixture(); expected=tuple(i for i,_ in f.leaves)
    base=Metrics(); candidate=Metrics()
    self.assertTrue(verify_frontier(f,root,expected,base))
    self.assertTrue(verify_frontier_streaming(f,root,expected,candidate))
    self.assertEqual(base.hash_calls,candidate.hash_calls)
    self.assertEqual(base.hash_input_bytes,candidate.hash_input_bytes)
    self.assertEqual(base.hash_payload_allocations,base.hash_calls)
    self.assertEqual(candidate.hash_payload_allocations,0)
    bad_inputs=(
      (replace(f,leaves=f.leaves[:-1]),root,expected),
      (f,bytes([root[0]^1])+root[1:],expected),
      (replace(f,frontier=f.frontier[:-1]),root,expected),
      (f,root,expected[:-1]),
      (replace(f,frontier=f.frontier+(f.frontier[0],)),root,expected),
      (replace(f,tree_size=12),root,expected),
    )
    for proof,claimed_root,indices in bad_inputs:
      self.assertFalse(verify_frontier(proof,claimed_root,indices))
      self.assertFalse(verify_frontier_streaming(proof,claimed_root,indices))


 def test_bounded_wire_parser_is_zero_copy_for_leaf_payloads(self):
    _,root,_,frontier=self.fixture(); expected=tuple(i for i,_ in frontier.leaves)
    encoded=encode_wire(frontier)
    parsed=parse_frontier_proof(encoded)
    self.assertIsNotNone(parsed)
    self.assertTrue(all(type(leaf) is memoryview and leaf.readonly and leaf.obj is encoded
                        for _,leaf in parsed.leaves))
    self.assertTrue(verify_frontier_bytes(encoded,root,expected))
    self.assertTrue(verify_frontier_compact(parsed,root,expected))
    self.assertTrue(verify_frontier(parsed,root,expected))
    for bad in (encoded[:-1], encoded+b"\x00", b"NOPE"+encoded[4:],
                encoded[:4]+b"\x02"+encoded[5:]):
        self.assertIsNone(parse_frontier_proof(bad))
        self.assertFalse(verify_frontier_bytes(bad,root,expected))
    # Input is immutable so parsed views cannot observe post-parse mutation.
    self.assertIsNone(parse_frontier_proof(bytearray(encoded)))
    self.assertIsNone(parse_frontier_proof(b"\x00" * (MAX_SERIALIZED_FRONTIER_PROOF_BYTES + 1)))

 def test_wire_count_over_limits_rejected_before_entry_allocation(self):
    _,_,_,frontier=self.fixture(); encoded=bytearray(encode_wire(frontier))
    # leaf_count is the final uint32 in the 16-byte header.
    encoded[12:16]=(MAX_BATCH_ITEMS+1).to_bytes(4,"big")
    self.assertIsNone(parse_frontier_proof(bytes(encoded)))
    self.assertIsNone(parse_frontier_proof(b"A2MF\x01\x00\x00\x00" + b"\x00" * 8 + b"\x00" * 4))

if __name__=="__main__": unittest.main(verbosity=2)
