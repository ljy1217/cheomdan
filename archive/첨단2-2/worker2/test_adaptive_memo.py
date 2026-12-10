import concurrent.futures, random, threading, unittest
from dataclasses import replace
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat
from adaptive_memo import Scope, Proof, Direct, EagerReference, Adaptive

def scope(n=1): return Scope("testchain","testnet","ed25519",1,bytes([2])*32,bytes([3])*32,n,bytes([n%256])*32,n)

def signed(i, until=10_000):
    k=Ed25519PrivateKey.generate(); msg=("proof-%d"%i).encode(); sig=k.sign(msg)
    pub=k.public_key().public_bytes(Encoding.Raw,PublicFormat.Raw)
    return Proof(msg,sig,pub,until)

class AdaptiveTests(unittest.TestCase):
 def test_exact_proof_scope_and_live_provider(self):
    state=[scope()]; calls=[0]
    def provider(): calls[0]+=1; return state[0]
    p=signed(1); c=Adaptive(provider,verify_ns=1000,hit_ns=100,miss_extra_ns=20,min_observations=1,margin=0)
    self.assertEqual(c.verify(p,now=1),"valid"); self.assertEqual(c.verify(p,now=1),"valid"); self.assertEqual(c.verify(p,now=1),"valid")
    self.assertEqual(c.stats.hits,1); self.assertEqual(calls[0],3)
    state[0]=scope(2); self.assertEqual(c.verify(p,now=1),"valid"); self.assertEqual(c.stats.verify_calls,3)
    bad=Proof(p.message,p.signature[:-1]+bytes([p.signature[-1]^1]),p.public_key,100)
    self.assertEqual(c.verify(bad,now=1),"invalid")

 def test_scope_fields_expiry_and_limits(self):
    p=signed(5,until=4); st=[scope()]
    c=Adaptive(lambda:st[0],verify_ns=1000,hit_ns=100,miss_extra_ns=1,min_observations=1,margin=0,max_entries=2,max_bytes=10000,ttl=1)
    self.assertEqual(c.verify(p,now=1),"valid"); self.assertEqual(c.verify(p,now=2),"valid")
    self.assertEqual(c.stats.verify_calls,2) # TTL reached; cache entry is not served.
    self.assertEqual(c.verify(p,now=5),"expired")
    for n in range(2,8):
        st[0]=scope(n); c.verify(signed(n,until=100),now=1)
    self.assertLessEqual(len(c.entries),2); self.assertLessEqual(c.bytes_held,10000)
    capped=Adaptive(lambda:scope(),1000,100,1,min_observations=1,margin=0,max_bytes=1)
    self.assertEqual(capped.verify(signed(55),now=1),"valid"); self.assertEqual(len(capped.entries),0)

 def test_admission_collision_does_not_accept(self):
    p=signed(9); other=signed(10); c=Adaptive(lambda:scope(),1000,100,10,min_observations=1,margin=0)
    # Force all sketch keys into one counter; exact cache key remains full immutable inputs.
    c.sketch.add=lambda key: 2
    self.assertEqual(c.verify(p,now=1),"valid")
    altered=Proof(other.message,other.signature,other.public_key,100)
    self.assertEqual(c.verify(altered,now=1),"valid")
    invalid=Proof(other.message,bytes(64),other.public_key,100)
    self.assertEqual(c.verify(invalid,now=1),"invalid")

 def test_live_trust_rules_checkpoint_freshness_changes(self):
    st=[scope()]; p=signed(11)
    c=Adaptive(lambda:st[0],1000,100,1,min_observations=1,margin=0)
    self.assertEqual(c.verify(p,now=1),"valid"); self.assertEqual(c.verify(p,now=1),"valid")
    for field,val in [("trust_digest",bytes([4])*32),("rules_digest",bytes([5])*32),
                      ("checkpoint_height",2),("checkpoint_digest",bytes([6])*32),("freshness_epoch",3)]:
        st[0]=replace(st[0],**{field:val}); before=c.stats.verify_calls
        self.assertEqual(c.verify(p,now=1),"valid"); self.assertEqual(c.stats.verify_calls,before+1)

 def test_concurrent_same_proof_exactness(self):
    p=signed(12); c=Adaptive(lambda:scope(),1000,100,1,min_observations=1,margin=0)
    def go(_): return c.verify(Proof(bytes(bytearray(p.message)),bytes(bytearray(p.signature)),bytes(bytearray(p.public_key)),p.valid_until),now=1)
    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as ex:
        self.assertEqual(set(ex.map(go,range(64))),{"valid"})

if __name__ == "__main__": unittest.main(verbosity=2)

