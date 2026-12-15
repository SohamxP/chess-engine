"""Report counts and paths only, never output matching credentials."""
import subprocess as sp
import re
from pathlib import Path
def git(*args):
    return sp.check_output(['git',*args],text=True).strip()
paths = set(git('diff','--name-only','main').splitlines())
paths.update(str(p.relative_to(Path.cwd())) for p in Path(__file__).parent.iterdir() if p.is_file())
signatures = [rb'-----BEGIN (?:[A-Z]+ )?PRIVATE KEY-----', rb'(?:AKIA|ASIA)[A-Z0-9]{16}',
              rb'gh[pousr]_[A-Za-z0-9]{30,}',rb'github_pat_[a-zA-Z0-9_]{30,}',rb'(?i)(?:password|secret|api[_-]?key|token)\s*[:=]\s*["\x27]?[a-zA-Z0-9_./+=-]{10,}',
              rb'://[^\s/:]+:[^\s/@]+@',rb'sk-[a-zA-Z0-9_-]{32,}']
flagged=[]
size=0
for name in sorted(paths):
    path=Path(name)
    if not path.is_file(): continue
    blob=path.read_bytes()
    size+=len(blob)
    if not name.startswith(('src/main/java/com/chessengine/','src/test/java/com/chessengine/','docs/performance/')):
        print('unexpected scope',name)
    if len(blob)>1_000_000: print('over 1 MB',name,len(blob))
    if any(re.search(sig,blob) for sig in signatures): flagged.append(name)
    if path.suffix=='.jfr':
        summary=sp.check_output(['jfr','summary',path],text=True)
        print(name,len(blob),[line.split()[:2] for line in summary.splitlines()
            if 'InitialEnvironmentVariable' in line or 'InitialSystemProperty' in line])
print('credential pattern matches',flagged)
print('files',len(paths),'bytes',size)
print('API diff',git('diff','--name-only','main','--','src/main/java/com/chessengine/api') or 'none')
print('web diff',git('diff','--name-only','main','--','web') or 'none')
