import csv, os, random, statistics, time, tracemalloc
from dataclasses import asdict
from adaptive_memo import Scope, Proof, Direct, EagerReference, Adaptive
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat

N=1200; RATES=(0,10,25,50,75,100); REPS=3
def scope(): return Scope("benchchain","benchnet","ed25519",1,b"r"*32,b"t"*32,5,b"c"*32,7)
def sign(i):
    k=Ed25519PrivateKey.generate(); m=("signed proof payload %06d"%i).encode(); s=k.sign(m)
    return Proof(m,s,k.public_key().public_bytes(Encoding.Raw,PublicFormat.Raw),time.monotonic()+600)
def stream(rate,seed):
    # Ratio means exact fraction of measured stream requests that repeat a prior item's
    # message/signature/key. For 100%, one valid seed is setup and is outside N requests.
    dup=N*rate//100; unique=N-dup
    pool=[seed]+[sign(i) for i in range(unique)]
    rng=random.Random(9000+rate); flags=[0]*unique+[1]*dup; rng.shuffle(flags)
    # Ensure at least one unique first when there are unique items.
    if unique and flags[0]: flags[flags.index(0)],flags[0]=flags[0],flags[flags.index(0)]
    events=[]; seen=[seed] if rate==100 else []; next_unique=1
    for f in flags:
        if f and seen: base=rng.choice(seen)
        elif next_unique<len(pool): base=pool[next_unique]; next_unique+=1
        else: base=pool[0]
        events.append(base); seen.append(base)
    measured_repeats=sum(1 for i,p in enumerate(events) if any(p.message==q.message and p.signature==q.signature for q in events[:i]))
    # At 100%, each request duplicates the preverified setup seed, outside the measured stream.
    assert measured_repeats==(dup if rate<100 else N-1)
    return events
def fresh(p): return Proof(bytes(bytearray(p.message)),bytes(bytearray(p.signature)),bytes(bytearray(p.public_key)),p.valid_until)
def timed(cls,events,**kw):
    c=cls(lambda:scope(),**kw); results=[]; wall0=time.perf_counter_ns(); cpu0=time.thread_time_ns()
    tracemalloc.start()
    for p in events: results.append(c.verify(fresh(p)))
    cur,peak=tracemalloc.get_traced_memory(); tracemalloc.stop()
    return c,results,time.perf_counter_ns()-wall0,time.thread_time_ns()-cpu0,cur,peak
def calibration(seed):
    # Independent actual measurements used in the break-even gate.
    d=Direct(lambda:scope()); samples=[]
    for i in range(300):
        p=sign(100000+i); t=time.perf_counter_ns(); d.verify(fresh(p)); samples.append(time.perf_counter_ns()-t)
    v=int(statistics.median(samples)); p=seed
    ec=EagerReference(lambda:scope()); ec.verify(fresh(p)); hits=[]
    for _ in range(300):
        t=time.perf_counter_ns(); ec.verify(fresh(p)); hits.append(time.perf_counter_ns()-t)
    h=int(statistics.median(hits)); miss=[]
    for i in range(300):
        q=sign(200000+i); t=time.perf_counter_ns(); ec.verify(fresh(q)); miss.append(time.perf_counter_ns()-t)
    m=max(1,int(statistics.median(miss)-v))
    return v,h,m
def main():
    seed=sign(0); v,h,m=calibration(seed); rows=[]; detail=[]
    order=["direct","eager","adaptive"]
    for rate in RATES:
      for rep in range(REPS):
        events=stream(rate,seed); random.Random(rate*100+rep).shuffle(order)
        for method in order:
          kw={}
          cls={"direct":Direct,"eager":EagerReference,"adaptive":Adaptive}[method]
          if method=="eager": kw={"max_entries":256,"ttl":120}
          if method=="adaptive": kw={"verify_ns":v,"hit_ns":h,"miss_extra_ns":m,"min_observations":32,"margin":0.05,"max_entries":256,"max_bytes":1<<20,"ttl":120}
          c,out,wall,cpu,cur,peak=timed(cls,events,**kw)
          assert all(x=="valid" for x in out)
          s=asdict(c.stats); rows.append({"duplicate_percent":rate,"requests":N,"repeat_events":rate*N//100,"rep":rep,"method":method,"wall_ns":wall,"cpu_ns":cpu,"tracemalloc_current":cur,"tracemalloc_peak":peak,**s})
          detail.append((rate,rep,method,wall,cpu,s["verify_calls"],s["hits"],s["admissions"],s["misses"],s["key_hash_bytes"],s["hmac_bytes"],s["lock_acquires"],getattr(c,"bytes_held",0)))
    with open("results.csv","w",newline="") as f:
      w=csv.DictWriter(f,fieldnames=rows[0].keys()); w.writeheader(); w.writerows(rows)
    with open("raw-summary.csv","w",newline="") as f:
      w=csv.writer(f); w.writerow(["duplicate_percent","rep","method","wall_ns","cpu_ns","verify_calls","hits","admissions","misses","key_hash_bytes","hmac_bytes","lock_acquires","cache_logical_bytes"]); w.writerows(detail)
    print("calibration_ns",{"verify_median":v,"eager_hit_median":h,"eager_miss_overhead_median":m,"break_even_duplicate_fraction":round(m/(max(1,v-h)+m),5)})
    for rate in RATES:
      print("rate",rate)
      for method in ("direct","eager","adaptive"):
        subset=[r for r in rows if r["duplicate_percent"]==rate and r["method"]==method]
        print(method,"median_ms",round(statistics.median(r["wall_ns"] for r in subset)/1e6,3),"verify",int(statistics.median(r["verify_calls"] for r in subset)),"hits",int(statistics.median(r["hits"] for r in subset)),"peak_B",int(statistics.median(r["tracemalloc_peak"] for r in subset)))
    print("csv=results.csv raw=raw-summary.csv")
if __name__=="__main__": main()
