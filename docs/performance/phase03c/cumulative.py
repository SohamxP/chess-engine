"""Sequential independent JVMs. Optional run arguments allow restarting at a completed pair boundary."""
import subprocess,sys
from pathlib import Path
p = Path(__file__).parent
t = Path('target/validation')
jobs = sys.argv[1:] or 'original1 final1 corrected1 corrected2 final2 original2 original3 final3 corrected3 off1 off2 off3'.split()
for job in jobs:
    version = job[:-1]
    cp = 'target/classes' if version=='final' else str(t/'original/target/classes')
    if version=='off':
        cp = str(t/'off')+':target/classes'
    if version=='corrected':
        cp = str(t/'corrected')+':'+cp
    with (p/('engine-'+job+'.csv' if version=='off' else job+'.csv')).open('x') as out:
        try:
            subprocess.run(['java','-cp',cp+':target/test-classes:'+str(t),'Corpus',
                            str(p.parent/'phase03a/corpus.tsv'),'2','7'],stdout=out,timeout=600,check=True)
        except subprocess.TimeoutExpired:
            with (p/'timeouts.txt').open('a') as log:
                print(job,'600s timeout, see last recorded row',file=log)
            continue
    print(job, 'complete',flush=True)
