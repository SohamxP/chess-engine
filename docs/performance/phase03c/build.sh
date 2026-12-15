#!/bin/bash
set -eu
d=docs/performance/phase03c
t=target/validation
a=docs/performance/phase03a
f=src/main/java/com/chessengine/ai/ChessAI.java
mkdir -p "$t"/{original,corrected,off,on,gate}
git archive a82a26e pom.xml src | tar -x -C "$t/original"
mvn --batch-mode -f "$t/original/pom.xml" package -DskipTests > "$d/original.log" 2>&1
git show 511ba02:$f > "$t/off/ChessAI.java"
git show 6c4a14a:$f > "$t/on/ChessAI.java"
python3 - <<'PY'
from pathlib import Path
t = Path("target/validation")
on = (t/"on/ChessAI.java").read_text()
gate = on.replace("killers = enhanced ? new Killers[depth] : null;\n        if (enhanced)",
                  "killers = enhanced && depth >= 4 ? new Killers[depth] : null;\n        if (killers != null)")
gate = gate.replace("Killers pair = enhanced ?", "Killers pair = killers != null ?")
gate = gate.replace("pair.record(board, move);", "if (pair != null) pair.record(board, move);")
assert "depth >= 4" in gate
(t/"gate/ChessAI.java").write_text(gate)
orig = (t/"original/src/main/java/com/chessengine/ai/ChessAI.java").read_text()
fixed = (t/"off/ChessAI.java").read_text()
start = "        boolean inCheck = position.isInCheck();"
block = fixed[fixed.index(start):fixed.index("        if (!sharedMoves)", fixed.index(start))]
i = orig.index("        Board board = position.getBoard();", orig.index("private int quiescence"))
j = orig.index("        for (Move move :", i)
(t/"corrected/ChessAI.java").write_text(orig[:i]+block+orig[j:])
PY
for v in off on gate corrected; do
  cp=target/classes
  if [ "$v" = corrected ]; then cp="$t/original/target/classes"; fi
  javac -cp "$cp" -d "$t/$v" "$t/$v/ChessAI.java"
done
javac -cp target/classes:target/test-classes -d "$t" "$a/Corpus.java" "$d/Policy.java"
