"""Start only our own loopback servers, sequentially. Stop on any unexpected response."""
from contextlib import closing
import socket, subprocess, time, http.client
from pathlib import Path
p=Path(__file__).parent
t=Path('target/validation')
subprocess.run(['javac','-d',t,p/'Metrics.java'],check=True)
(t/'manifest').write_text('Premain-Class: Metrics\n')
subprocess.run(['jar','cfm',t/'metrics.jar',t/'manifest','-C',t,'Metrics.class'],check=True)
for v,root in [('original',t/'original/target'),('final',Path('target'))]:
    with socket.socket() as sock:
        sock.bind(('127.0.0.1',0))
        port=sock.getsockname()[1]
    with (t/(v+'.log')).open('w') as log:
        proc=subprocess.Popen(['java',f'-javaagent:{t}/metrics.jar={p}/{v}-metrics.csv',
            '-jar',root/'chess-engine-1.0.0.jar','--server.address=127.0.0.1',f'--server.port={port}'],
            stdout=log,stderr=subprocess.STDOUT)
        try:
            for _ in range(100):
                if proc.poll() is not None: raise RuntimeError(log.name)
                try:
                    with closing(http.client.HTTPConnection('127.0.0.1',port,timeout=2)) as conn:
                        conn.request('GET','/healthz')
                        if conn.getresponse().status==200: break
                except OSError: pass
                time.sleep(.1)
            else: raise TimeoutError('startup')
            subprocess.run(['node',p/'client.cjs',str(port),p/v],timeout=300,check=True)
            time.sleep(.15)
        finally:
            proc.terminate()
            try: proc.wait(timeout=10)
            except subprocess.TimeoutExpired:
                proc.kill()
                proc.wait()
