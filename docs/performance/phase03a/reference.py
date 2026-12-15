"""Limit each unpruned call in its own process so large tactical trees cannot stall the suite."""
import csv
from pathlib import Path
import subprocess

here = Path(__file__).parent
cases = list(csv.DictReader((here / "corpus.tsv").open(), delimiter="\t"))
print("id,depth,fast_cp,fast_uci,fast_nodes,plain_cp,plain_uci,plain_nodes")
for case in cases:
    maximum = 3 if case["id"] in ("start", "poisoned-rook", "knight-repeat") else 2
    if case["maxDepth"] == "5":
        maximum = 4
    for depth in range(1, maximum + 1):
        try:
            result = subprocess.run(["java", "-cp", "target/classes:target/test-classes:target",
                                     "Reference", str(here / "corpus.tsv"), case["id"], str(depth)],
                                    text=True, capture_output=True, timeout=4, check=True)
        except subprocess.TimeoutExpired:
            print(f'{case["id"]},{depth},timeout,,,,,', flush=True)
            break
        print(result.stdout.strip(), flush=True)
