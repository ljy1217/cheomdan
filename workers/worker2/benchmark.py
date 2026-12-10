import csv, random, statistics, time, tracemalloc
from merkle_frontier import Metrics, build_tree, individual_proof, make_frontier, verify_individual, verify_shared_paths, verify_frontier

SIZES=(64,256,1024,4096); PATTERNS=("contiguous","random","spaced"); REPS=3
def selections(n,pattern):
    k=n//2
    if pattern=="contiguous": return tuple(range(k))
    if pattern=="random": return tuple(sorted(random.Random(n*31+17).sample(range(n),k)))
    return tuple((i*n)//k for i in range(k))
def run(label,fn):
    m=Metrics(); t0=time.perf_counter_ns(); c0=time.thread_time_ns(); tracemalloc.start()
    ok=fn(m); cur,peak=tracemalloc.get_traced_memory(); tracemalloc.stop()
    return ok,time.perf_counter_ns()-t0,time.thread_time_ns()-c0,cur,peak,m
def main():
    rows=[]
    for n in SIZES:
      leaves=tuple((b"leaf:%08d:"%i)+bytes([i%251])*32 for i in range(n))
      levels=build_tree(leaves); root=levels[-1][0]
      for pattern in PATTERNS:
        ix=selections(n,pattern); picked=tuple((i,leaves[i]) for i in ix)
        proofs=tuple(individual_proof(i,leaf,levels) for i,leaf in picked)
        frontier=make_frontier(n,picked,levels)
        for rep in range(REPS):
          methods=["individual","shared_paths","frontier"]
          random.Random(n*100+rep*7+len(pattern)).shuffle(methods)
          got={}
          for method in methods:
            if method=="individual":
                result=run(method,lambda m: all(verify_individual(p,n,root,m) for p in proofs))
            elif method=="shared_paths":
                result=run(method,lambda m: verify_shared_paths(proofs,n,root,ix,m))
            else:
                result=run(method,lambda m: verify_frontier(frontier,root,ix,m))
            ok,wall,cpu,cur,peak,m=result
            if not ok: raise RuntimeError("verification failed: %s n=%d pattern=%s"%(method,n,pattern))
            got[method]=(wall,cpu,cur,peak,m)
            rows.append({"tree_size":n,"height":n.bit_length()-1,"selected_count":len(ix),"pattern":pattern,"rep":rep,"method":method,"wall_ns":wall,"cpu_ns":cpu,"tracemalloc_current":cur,"tracemalloc_peak":peak,"hash_calls":m.hash_calls,"hash_input_bytes":m.hash_input_bytes,"hash_payload_allocations":m.hash_payload_allocations,"frontier_sibling_count":len(frontier.frontier),"individual_proof_sibling_count":sum(len(p.siblings) for p in proofs)})
    with open("results.csv","w",newline="") as f:
        w=csv.DictWriter(f,fieldnames=rows[0].keys()); w.writeheader(); w.writerows(rows)
    print("tree pattern k method wall_ms median hash_calls median peak_bytes median frontier_nodes")
    for n in SIZES:
      for pattern in PATTERNS:
       for method in ("individual","shared_paths","frontier"):
        ss=[r for r in rows if r["tree_size"]==n and r["pattern"]==pattern and r["method"]==method]
        print(n,pattern,ss[0]["selected_count"],method,round(statistics.median(x["wall_ns"] for x in ss)/1e6,3),int(statistics.median(x["hash_calls"] for x in ss)),int(statistics.median(x["tracemalloc_peak"] for x in ss)),ss[0]["frontier_sibling_count"])
    print("results.csv written")
if __name__=="__main__": main()
