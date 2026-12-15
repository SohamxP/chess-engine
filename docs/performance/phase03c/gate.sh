#!/bin/bash
set -eu
d=docs/performance/phase03c
a=docs/performance/phase03a
b=docs/performance/phase03b
t=target/validation
cp=target/classes:target/test-classes:target
# Do not clean target/validation or the isolated build products.
mvn --batch-mode verify > "$d/maven.log" 2>&1
javac -cp "$cp" -d target "$a/Corpus.java" "$a/Reference.java" docs/performance/phase02b/SearchPerft.java
java -cp "$cp" SearchPerft > "$d/perft.csv"
diff docs/performance/phase03q/perft.csv "$d/perft.csv"
java -cp "$cp" Reference "$a/corpus.tsv" > "$d/draws.txt"
diff docs/performance/phase03q/draws.txt "$d/draws.txt"
python3 "$b/instrument.py"
javac -cp "$cp" -d target/cand target/cand/ChessAI.java "$b/Probe.java"
java -cp "target/cand:$cp" Probe "$a/corpus.tsv" "$a/lines.txt" > "$d/probe.csv" 2> "$d/witnesses.csv"
diff "$b/cand-witnesses.csv" "$d/witnesses.csv"
diff "$b/cand-probe.csv" "$d/probe.csv"
python3 "$d/stress.py" > "$d/stress.csv"
python3 "$a/reference.py" > "$d/reference.csv"
python3 - "$d/reference.csv" <<'PY'
import sys,csv
rows=list(csv.DictReader(open(sys.argv[1])))
done=[r for r in rows if r['fast_cp']!='timeout']
assert all(r['fast_cp']==r['plain_cp'] and r['fast_uci']==r['plain_uci'] for r in done)
print(len(done),'matches',len(rows)-len(done),'timeouts')
PY
