import os, subprocess, pathlib, time
p = pathlib.Path(__file__).parent
# Phase 03B diagnostic with one additional absolute-ply high-water mark.
src = pathlib.Path('target/cand/ChessAI.java')
s = src.read_text().replace('public int maxQ;', 'public int maxQ, maxPly;')
s = s.replace('maxQ = Math.max(maxQ, qPly);','maxPly = Math.max(maxPly, ply); maxQ = Math.max(maxQ, qPly);')
t = pathlib.Path('target/validation/stress')
t.mkdir(exist_ok=True)
(t/'ChessAI.java').write_text(s)
cp = 'target/classes:target/test-classes:target/validation'
subprocess.run(['javac','-cp',cp,'-d',t,t/'ChessAI.java',p/'Stress.java'],check=True)
print('fixture,status,moves,cp,max_q,max_ply,checked,expanded,ns,bytes,wall_s,cpu_s,rss_bytes,gcs')
for case in ['chain','blocks','evasions','claimable','fivefold','kiwipete','countercheck','kiwipete-plain','countercheck-plain']:
    logfile = t/(case+'.gc')
    start = time.monotonic()
    with (t/(case+'.out')).open('w') as f:
        proc = subprocess.Popen(['java','-Xmx256m','-Xss512k','-XX:ActiveProcessorCount=2',
            '-Xlog:gc:file='+str(logfile),'-cp',str(t)+':'+cp,'Stress',case,p.parent/'phase03a/corpus.tsv'],stdout=f)
        while True:
            pid, status, stats = os.wait4(proc.pid,os.WNOHANG)
            if pid: break
            if time.monotonic()-start>8: proc.kill()
            time.sleep(.01)
        proc.returncode = os.waitstatus_to_exitcode(status)
    if proc.returncode == -9 and time.monotonic()-start >= 8:
        result = case+',timeout'+','*8
    elif proc.returncode:
        raise RuntimeError(case)
    else:
        result = (t/(case+'.out')).read_text().strip()
    print(result,round(time.monotonic()-start,3),round(stats.ru_utime+stats.ru_stime,3),stats.ru_maxrss,
          logfile.read_text().count('Pause '),sep=',',flush=True)
