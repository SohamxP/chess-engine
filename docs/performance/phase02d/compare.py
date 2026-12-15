"""Check exact search parity and compare three fresh JVM summaries per depth."""
import csv
from pathlib import Path
from statistics import median

here = Path(__file__).resolve().parent
original = here.parent / "phase01"
prior = here.parent / "phase02c"


def read(path):
    with path.open() as stream:
        rows = list(csv.reader(line for line in stream if not line.startswith("#")))[1:]
    if len(rows) != 9 or any(len(row) != 13 for row in rows):
        raise ValueError(path)
    return rows


def parity(rows):
    return [row[:4] + row[7:] for row in rows]


for archive in (original, here.parent / "phase02a", here.parent / "phase02b", prior):
    if (here / "results.csv").read_bytes() != (archive / "results.csv").read_bytes():
        raise ValueError(f"Diagnostic results differ from {archive.name}")

print("position,depth,metric,phase01,c_min,c_median,c_max,d_min,d_median,d_max,change_vs_c_pct,change_vs_01_pct")
for depth in (2, 3):
    name = f"depth{depth}.csv"
    initial = read(original / name)
    archived = [read(prior / f"c{n}-{name}") for n in range(1, 4)]
    runs = [read(here / f"{v}{n}-{name}") for v in "cd" for n in range(1, 4)]
    for rows in [*archived, *runs]:
        if parity(rows) != parity(initial):
            raise ValueError(f"Search results differ at depth {depth}")
    for i, row in enumerate(initial):
        if row[1] != "alpha-beta-tt":
            continue
        for col, metric in enumerate(("p50_ms", "p95_ms", "bytes", "nodes_per_second"), 4):
            def value(r):
                if metric == "nodes_per_second":
                    return round(1000 * int(r[7]) / float(r[4]))
                return int(r[col]) if col == 6 else float(r[col])

            values = [value(run[i]) for run in runs]
            c, d = sorted(values[:3]), sorted(values[3:])
            print(row[0], depth, metric, value(row), *c, *d,
                  round(100 * (median(d) / median(c) - 1), 1),
                  round(100 * (median(d) / value(row) - 1), 1), sep=",")
