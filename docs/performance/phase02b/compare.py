"""Verify benchmark parity and summarize independent JVM runs."""
import csv
from pathlib import Path
from statistics import median

here = Path(__file__).resolve().parent
original = here.parent / "phase01"
previous = here.parent / "phase02a"


def read(path):
    with path.open() as stream:
        rows = list(csv.reader(line for line in stream if not line.startswith("#")))[1:]
    if len(rows) != 9 or any(len(row) != 13 for row in rows):
        raise ValueError(path)
    return rows


def parity(rows):
    return [row[:4] + row[7:] for row in rows]


if not (here / "results.csv").read_bytes() == (previous / "results.csv").read_bytes() == (original / "results.csv").read_bytes():
    raise ValueError("Diagnostic results differ")

print("position,depth,metric,phase01,phase02a_archived,a_min,a_median,a_max,b_min,b_median,b_max,change_vs_a_pct,change_vs_01_pct")
for depth in (2, 3):
    name = f"depth{depth}.csv"
    initial, archived = read(original / name), read(previous / name)
    runs = [read(here / f"{v}{n}-{name}") for v in "ab" for n in range(1, 4)]
    for rows in [initial, *runs]:
        if parity(rows) != parity(archived):
            raise ValueError(f"Search results differ at depth {depth}")
    for i, row in enumerate(archived):
        if row[1] != "alpha-beta-tt":
            continue
        for col, metric in enumerate(("p50_ms", "p95_ms", "bytes"), 4):
            parse = int if col == 6 else float
            values = [parse(run[i][col]) for run in runs]
            a, b = sorted(values[:3]), sorted(values[3:])
            old = parse(initial[i][col])
            print(row[0], depth, metric, old, row[col], *a, *b,
                  round(100 * (median(b) / median(a) - 1), 1),
                  round(100 * (median(b) / old - 1), 1), sep=",")
