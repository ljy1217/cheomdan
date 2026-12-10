"""Standalone function-cost probe; Python host only, single-threaded."""
import csv, hashlib, hmac, statistics, time
from adaptive_memo import Scope
from benchmark import sign, fresh
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

N=10000
s=Scope("benchchain","benchnet","ed25519",1,b"r"*32,b"t"*32,5,b"c"*32,7)
p=sign(400000); sb=s.canonical(); payload=sb+p.message+p.signature+p.public_key
lock=__import__('threading').RLock(); results={}
def measure(label,fn):
    samples=[]
    for _ in range(N):
        t=time.perf_counter_ns(); fn(); samples.append(time.perf_counter_ns()-t)
    results[label]=int(statistics.median(samples))
measure("scope_canonical_json",s.canonical)
measure("sha256_full_key",lambda:hashlib.sha256(payload).digest())
measure("blake2s_admission_and_3_rows",lambda:(lambda b:[hashlib.blake2s(b+bytes([i]),digest_size=4).digest() for i in range(3)])(hashlib.blake2s(payload,digest_size=16).digest()))
measure("hmac_sha256_result",lambda:hmac.digest(b"k"*32,b"valid-immutable-result", "sha256"))
def acquire():
    with lock: pass
measure("rlock_acquire_release",acquire)
measure("fresh_bytes_copies",lambda:fresh(p))
key=Ed25519PublicKey.from_public_bytes(p.public_key)
measure("ed25519_verify_including_crypto_call",lambda:key.verify(p.signature,p.message))
with open("cost-breakdown.csv","w",newline="") as f:
    w=csv.writer(f); w.writerow(["operation","median_ns","iterations","measurement"])
    for k,v in results.items(): w.writerow([k,v,N,"single-threaded Python perf_counter_ns; medians; no warm-up exclusion"])
for k,v in results.items(): print(k,v)
