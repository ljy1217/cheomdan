import unittest
from dataclasses import replace
from merkle_frontier import (Metrics, InclusionProof, build_tree, individual_proof,
    make_frontier, verify_individual, verify_shared_paths, verify_frontier,
    verify_frontier_compact)
from experiments.rejected_hash_streaming import verify_frontier_streaming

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
    self.assertFalse(verify_frontier_compact(f,bytes([levels[-1][0][0]^1])+levels[-1][0][1:],ix))
    self.assertFalse(verify_frontier_compact(f,levels[-1][0],ix[:-1]))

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

if __name__=="__main__": unittest.main(verbosity=2)
