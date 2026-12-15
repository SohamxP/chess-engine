import csv
from pathlib import Path
from statistics import median, geometric_mean
from math import ceil
p = Path(__file__).parent
def quantile(xs, q):
    return sorted(xs)[ceil(len(xs)*q)-1]

def read(version, n):
    return list(csv.DictReader((p/f"{version}{n}.csv").open()))

results = {}
identity = {}
stats = {}
for v in ['off','on','gate']:
    for n in range(1,4):
        raw = read(v,n)
        assert len(raw)==1536
        for r in raw:
            k = r['id'],r['depth']
            value = r['cp'],r['uci']
            assert identity.setdefault(k,value)==value
            mode = 'off' if v=='gate' else v
            assert stats.setdefault((mode,k),r['nodes'])==r['nodes']
        for w in '14':
            for d in '123':
                rows = [r for r in raw if r['workers']==w and r['depth']==d]
                assert len(rows)==(384 if d=='2' else 192)
                cases = {i:median(int(r['ns']) for r in rows if r['id']==i) for i in {r['id'] for r in rows}}
                assert len(cases)==12
                results[v,n,w,d] = (quantile([int(r['ns']) for r in rows],.5)/1e6,
                    quantile([int(r['ns']) for r in rows],.95)/1e6,
                    sum(int(r['bytes']) for r in rows)/len(rows),sum(int(r['nodes']) for r in rows)/len(rows),
                    len(rows)*1e9/int(rows[0]['batch_ns']), cases)
print('workers,depth,mode,p50_ms,p95_ms,mean_bytes,mean_nodes,per_second,min_rate,max_rate,case_speedup_vs_off')
for w in '14':
    for d in '123':
        for v in ['off','on','gate']:
            runs = [results[v,i,w,d] for i in range(1,4)]
            rates=[r[4] for r in runs]
            def per_case(m,k):
                return median(results[m,i,w,d][-1][k] for i in range(1,4))
            speed=geometric_mean(per_case('off',k)/per_case(v,k) for k in runs[0][-1])
            print(w,d,v,*[round(median(col),4) for col in list(zip(*runs))[:5]],
                  round(min(rates),2),round(max(rates),2),round(speed,4),sep=',')
