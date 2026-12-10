"""Benchmark candidate for exact-scope Ed25519 proof memoization.

Approximate sketch state is used only to decide admission. Acceptance always
requires a full immutable proof + scope key lookup and a live scope snapshot.
"""
from __future__ import annotations
import hashlib, hmac, json, threading, time
from collections import OrderedDict
from dataclasses import dataclass
from typing import Callable

from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey


@dataclass(frozen=True)
class Scope:
    chain: str
    network: str
    verifier: str
    verifier_version: int
    rules_digest: bytes
    trust_digest: bytes
    checkpoint_height: int
    checkpoint_digest: bytes
    freshness_epoch: int

    def __post_init__(self):
        if not all(isinstance(x, str) and x for x in (self.chain, self.network, self.verifier)):
            raise ValueError("scope identifiers must be nonempty strings")
        if self.verifier_version < 0 or self.checkpoint_height < 0 or self.freshness_epoch < 0:
            raise ValueError("scope counters must be nonnegative")
        if any(not isinstance(x, bytes) or len(x) != 32 for x in (self.rules_digest, self.trust_digest, self.checkpoint_digest)):
            raise ValueError("scope digests must be 32 bytes")

    def canonical(self) -> bytes:
        return json.dumps({"chain":self.chain,"network":self.network,"verifier":self.verifier,
          "verifier_version":self.verifier_version,"rules":self.rules_digest.hex(),
          "trust":self.trust_digest.hex(),"checkpoint_height":self.checkpoint_height,
          "checkpoint":self.checkpoint_digest.hex(),"freshness_epoch":self.freshness_epoch},
          sort_keys=True,separators=(",",":"),ensure_ascii=True).encode()


@dataclass(frozen=True)
class Proof:
    message: bytes
    signature: bytes
    public_key: bytes
    valid_until: float


@dataclass
class Stats:
    verify_calls: int=0
    verify_ns: int=0
    canonical_calls: int=0
    canonical_bytes: int=0
    key_hash_calls: int=0
    key_hash_bytes: int=0
    hmac_calls: int=0
    hmac_bytes: int=0
    lock_acquires: int=0
    sketch_calls: int=0
    sketch_bytes: int=0
    hits: int=0
    misses: int=0
    admissions: int=0
    evictions: int=0
    rejects: int=0


class Direct:
    def __init__(self, provider: Callable[[],Scope]): self.provider=provider; self.stats=Stats()
    def verify(self,p:Proof, now=None):
        s=self.provider(); return _verify(p,s,self.stats,time.monotonic() if now is None else now)


class EagerReference:
    """Benchmark-only eager cache; deliberately mirrors cost categories, not old code."""
    def __init__(self, provider, max_entries=128, ttl=60., mac_key=b"benchmark-key-32-bytes-long!!!!!"):
        self.provider=provider; self.max_entries=max_entries; self.ttl=ttl; self.key=mac_key
        self.entries=OrderedDict(); self.lock=threading.RLock(); self.stats=Stats()
    def verify(self,p,now=None):
        t=time.monotonic() if now is None else now; s=self.provider(); self.stats.canonical_calls+=1
        sb=s.canonical(); self.stats.canonical_bytes+=len(sb)
        self.stats.key_hash_calls+=1; self.stats.key_hash_bytes+=len(sb)+len(p.message)+len(p.signature)+len(p.public_key)
        key=hashlib.sha256(sb+p.message+p.signature+p.public_key).digest()
        with self.lock:
            self.stats.lock_acquires+=1; ent=self.entries.get(key)
            if ent and ent[0]==sb and ent[1]==p.message and ent[2]==p.signature and ent[3]==p.public_key and t<ent[4] and ent[4]<=p.valid_until:
                self.stats.hmac_calls+=1; self.stats.hmac_bytes+=len(ent[5]); mac=hmac.digest(self.key,ent[5],"sha256")
                if hmac.compare_digest(mac,ent[6]):
                    self.entries.move_to_end(key); self.stats.hits+=1; return "valid"
            self.stats.misses+=1
        result=_verify(p,s,self.stats,t)
        if result=="valid":
            until=min(p.valid_until,t+self.ttl); payload=b"valid"+until.hex().encode()
            with self.lock:
                self.stats.lock_acquires+=1; self.stats.hmac_calls+=1; self.stats.hmac_bytes+=len(payload)
                mac=hmac.digest(self.key,payload,"sha256"); self.entries[key]=(sb,p.message,p.signature,p.public_key,until,payload,mac)
                self.entries.move_to_end(key); self.stats.admissions+=1
                while len(self.entries)>self.max_entries:
                    self.entries.popitem(last=False); self.stats.evictions+=1
        return result


class CountMin:
    """Fixed memory sketch; collisions can only over-admit exact keys."""
    def __init__(self,width=1024,depth=3): self.width=width; self.depth=depth; self.rows=[[0]*width for _ in range(depth)]
    def add(self,key):
        b=hashlib.blake2s(key,digest_size=16).digest()
        vals=[]
        for i in range(self.depth):
            ix=int.from_bytes(hashlib.blake2s(b+bytes([i]),digest_size=4).digest(),"big")%self.width
            self.rows[i][ix]=min(255,self.rows[i][ix]+1); vals.append(self.rows[i][ix])
        return min(vals)


class Adaptive:
    """Exact-key memo with probation sketch and measured break-even gate."""
    def __init__(self,provider,verify_ns:int,hit_ns:int,miss_extra_ns:int,
                 min_observations=32,margin=0.05,max_entries=128,max_bytes=1<<20,ttl=60.):
        self.provider=provider; self.verify_ns=verify_ns; self.hit_ns=hit_ns; self.miss_extra_ns=miss_extra_ns
        self.min_observations=min_observations; self.margin=margin; self.max_entries=max_entries; self.max_bytes=max_bytes; self.ttl=ttl
        self.entries=OrderedDict(); self.lock=threading.RLock(); self.sketch=CountMin(); self.stats=Stats(); self.obs=0; self.repeats=0; self.bytes_held=0
    @property
    def threshold(self):
        # Cache is profitable when p*(V-H) > (1-p)*M, where M is lookup/admission overhead.
        if self.verify_ns<=self.hit_ns: return 1.01
        return self.miss_extra_ns/(self.verify_ns-self.hit_ns+self.miss_extra_ns)+self.margin
    def verify(self,p,now=None):
        t=time.monotonic() if now is None else now; s=self.provider(); sb=s.canonical()
        # compact sketch key only affects admission, and is not used for acceptance.
        sketch_key=hashlib.blake2s(sb+p.message+p.signature+p.public_key,digest_size=16).digest()
        self.stats.sketch_calls+=1; self.stats.sketch_bytes+=len(sb)+len(p.message)+len(p.signature)+len(p.public_key)
        freq=self.sketch.add(sketch_key); self.obs+=1
        if freq>1: self.repeats+=1
        enabled=self.obs>=self.min_observations and self.repeats/self.obs>=self.threshold
        if enabled:
            exact=(s,p.message,p.signature,p.public_key)
            with self.lock:
                self.stats.lock_acquires+=1; ent=self.entries.get(exact)
                if ent is not None and ent[0]==sb and t<ent[1] and ent[1]<=p.valid_until:
                    self.entries.move_to_end(exact); self.stats.hits+=1; return "valid"
                self.stats.misses+=1
        else: exact=None
        result=_verify(p,s,self.stats,t)
        # Admission is only a performance hint. Full proof verified first and key is exact.
        if result=="valid" and enabled and freq>=2:
            size=len(sb)+len(p.message)+len(p.signature)+len(p.public_key)+128
            if size<=self.max_bytes:
                with self.lock:
                    self.stats.lock_acquires+=1
                    if exact not in self.entries:
                        self.entries[exact]=(sb,min(p.valid_until,t+self.ttl),size); self.bytes_held+=size; self.stats.admissions+=1
                    self.entries.move_to_end(exact)
                    while len(self.entries)>self.max_entries or self.bytes_held>self.max_bytes:
                        _,old=self.entries.popitem(last=False); self.bytes_held-=old[2]; self.stats.evictions+=1
        return result


def _verify(p,s,stats,t):
    if t>=p.valid_until: stats.rejects+=1; return "expired"
    start=time.perf_counter_ns(); stats.verify_calls+=1
    try: Ed25519PublicKey.from_public_bytes(p.public_key).verify(p.signature,p.message)
    except Exception: stats.rejects+=1; stats.verify_ns+=time.perf_counter_ns()-start; return "invalid"
    stats.verify_ns+=time.perf_counter_ns()-start; return "valid"
