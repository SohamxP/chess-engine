"""Compare fixed cohorts. Require complete runs and signatures matching the historical engines."""
from pathlib import Path
from statistics import geometric_mean,median
from math import ceil
from collections import defaultdict
import csv
p=Path(__file__).parent
def read(file):
    with file.open() as f:
        return list(csv.DictReader(f))
def key(r): return r['id'],int(r['depth'])
def signature(r):
    return tuple(r[f] for f in ('cp','uci','nodes','qnodes','tt','cutoffs'))
def write(file,rows):
    with (p/file).open('w') as f:
        out=csv.DictWriter(f,fieldnames=list(rows[0]),lineterminator='\n')
        out.writeheader()
        out.writerows(rows)

history={v:{key(r):r for r in read(p.parent/folder/file)} for v,folder,file in [
    ('original','phase03a','summary.csv'),('corrected','phase03q','summary.csv'),
    ('off','phase03b','base-summary.csv'),('final','phase03b','cand-summary.csv')]}
assert len(history['original'])==102
data={}
for v in ('original','corrected','off','final'):
    cases=defaultdict(list)
    for i in range(1,4):
        raw=read(p/(('engine-' if v=='off' else '')+f'{v}{i}.csv'))
        assert len(raw)==714
        for r in raw:
            k=key(r)
            assert signature(r)==signature(history[v][k]),(v,k,signature(r),signature(history[v][k]))
            assert int(r['sample'])==len(cases[k])%7+1
            cases[k].append((int(r['ns']),int(r['bytes'])))
    assert set(cases)==set(history[v])
    data[v]={}
    for k,pairs in cases.items():
        assert len(pairs)==21
        ns,alloc=zip(*pairs)
        runs=[median(ns[j:j+7])/1e6 for j in range(0,21,7)]
        data[v][k]=dict(version=v,id=k[0],depth=k[1],p50=median(runs),
            p95=sorted(ns)[ceil(.95*len(ns))-1]/1e6,bytes=median(alloc),
            nodes=int(history[v][k]['nodes']),run1=runs[0],run2=runs[1],run3=runs[2])
write('cases.csv',[r for rows in data.values() for r in rows.values()])
for k in data['final']:
    assert all(history['corrected'][k][f]==history['final'][k][f] for f in ('cp','uci'))
    assert signature(history['off'][k])==signature(history['corrected'][k])
    if signature(history['original'][k])[:2]!=signature(history['corrected'][k])[:2]:
        print('correctness delta',k,signature(history['original'][k])[:2],signature(history['corrected'][k])[:2])
summary=[]
for x,y in [('original','corrected'),('corrected','off'),('off','final'),('corrected','final'),('original','final')]:
    a,b=data[x],data[y]
    for depth in [2,3,4,5,'all']:
        keys=[k for k in a if depth=='all' or k[1]==depth]
        ratios=[a[k]['p50']/b[k]['p50'] for k in keys]
        row=dict(before=x,after=y,depth=depth,n=len(keys),speedup=round(geometric_mean(ratios),4),
            median_reduction=round(median(100*(1-1/r) for r in ratios),3),
            faster=sum(r>1 for r in ratios),equal=ratios.count(1),slower=sum(r<1 for r in ratios))
        for metric in ['p50','p95','bytes','nodes']:
            agg=median if metric in ['p50','p95'] else sum
            u,v=[agg(data[ver][k][metric] for k in keys) for ver in [x,y]]
            row['old_'+metric]=round(u,6)
            row['new_'+metric]=round(v,6)
            row[metric+'_reduction']=round(100*(1-v/u),3)
        for i in (1,2,3):
            f='run'+str(i)
            row[f]=round(geometric_mean(a[k][f]/b[k][f] for k in keys),4)
        summary.append(row)
        if depth=='all':
            for metric in ['p50','p95','bytes','nodes']:
                changes=[(round((b[k][metric]/a[k][metric]-1)*100,3),k) for k in keys]
                print(x,y,metric,'regressions',sum(t>0 for t,k in changes),'worst',sorted(changes,reverse=True)[:3])
write('cumulative.csv',summary)
