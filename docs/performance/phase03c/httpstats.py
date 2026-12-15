import csv,math,statistics
from pathlib import Path
p=Path(__file__).parent

def rows(v,kind):
    with (p/f'{v}-{kind}.csv').open() as f:
        return list(csv.DictReader(f))

def times(xs):
    vals=sorted(float(x)/1000 for x in xs)
    return [len(xs)]+[round(vals[math.ceil(len(vals)*q)-1],4) for q in (.5,.95,.99)]

with (p/'http.csv').open('w') as f, (p/'tails.csv').open('w') as g, (p/'stages.csv').open('w') as h:
    main=csv.writer(f,lineterminator='\n')
    tail=csv.writer(g,lineterminator='\n')
    stages=csv.writer(h,lineterminator='\n')
    main.writerow('version workers rps n p50_ms p95_ms p99_ms errors timeouts cpu_s peak_heap_MiB gcs gc_ms'.split())
    tail.writerow('version workers route depth n p50_ms p95_ms p99_ms'.split())
    stages.writerow('version depth stage n p50_ai_ms max_ai_ms'.split())
    for v in ('original','final'):
        req=rows(v,'requests')
        met=rows(v,'metrics')
        for batch in rows(v,'batches'):
            w=batch['workers']
            subset=[r for r in req if r['workers']==w]
            all_us=[]
            for op in ('create','move','ai','undo','delete'):
                us=[r[op+'_us'] for r in subset]
                all_us+=us
                tail.writerow([v,w,op,'all',*times(us)])
                if op=='ai':
                    for d in '123':
                        tail.writerow([v,w,op,d,*times([r['ai_us'] for r in subset if r['depth']==d])])
            assert len(all_us)==int(batch['requests'])==3200
            a,b=[min(range(len(met)),key=lambda i:abs(int(met[i]['epoch_ms'])-int(batch[k]))) for k in ('start_ms','end_ms')]
            def delta(k): return int(met[b][k])-int(met[a][k])
            peak=max(int(r['heap_bytes']) for r in met[a:b+1])
            main.writerow([v,w,round(len(all_us)/float(batch['seconds']),2),*times(all_us),
                           batch['errors'],batch['timeouts'],round(delta('cpu_ns')/1e9,3),
                           round(peak/2**20,2),delta('gcs'),delta('gc_ms')])
        games=rows(v,'games')
        for d in '123':
            for stage in ('early','middle','endgame'):
                vals=[float(r['ai_us'])/1000 for r in games if r['depth']==d and r['stage']==stage]
                if vals: stages.writerow([v,d,stage,len(vals),round(statistics.median(vals),4),round(max(vals),4)])

# Sessions may finish out of order at higher concurrency.
from collections import Counter
for kind, fields in [('requests', ('workers','depth','human','reply')),
                     ('games', ('depth','seed','turn','human','reply','status'))]:
    def outcomes(version):
        return Counter(tuple(r[k] for k in fields) for r in rows(version,kind))
    assert outcomes('original') == outcomes('final')
