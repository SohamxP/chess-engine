#!/usr/bin/env python3
"""Summarize Milestone 1 baseline CSVs and compare against Phase 03C archive."""
import csv
import json
import math
import pathlib
import statistics

ROOT = pathlib.Path(__file__).resolve().parents[2]
M1 = ROOT / "docs" / "benchmarks" / "baseline-m1"
ARCHIVE_CASES = ROOT / "docs" / "performance" / "phase03c" / "cases.csv"


def pct(vals, p):
    s = sorted(vals)
    return s[max(0, math.ceil(p * len(s)) - 1)]


def main():
    # 1. Search corpus summary
    rows = list(csv.DictReader((M1 / "search_corpus.csv").open()))
    by_case = {}
    for r in rows:
        key = (r["id"], int(r["depth"]))
        by_case.setdefault(key, []).append(r)

    case_stats = {}
    for (cid, depth), rs in by_case.items():
        ns = [int(x["ns"]) for x in rs]
        bs = [int(x["bytes"]) for x in rs]
        sample = rs[0]
        case_stats[(cid, depth)] = {
            "id": cid,
            "group": sample["group"],
            "depth": depth,
            "p50_ms": pct(ns, 0.5) / 1e6,
            "p95_ms": pct(ns, 0.95) / 1e6,
            "bytes": int(pct(bs, 0.5)),
            "nodes": int(sample["nodes"]),
            "qnodes": int(sample["qnodes"]),
            "cutoffs": int(sample["cutoffs"]),
            "tt_hits": int(sample["tt_hits"]),
            "cp": int(sample["cp"]),
            "uci": sample["uci"],
            "key_len": int(sample["key_len"]),
        }

    # Group by depth
    by_depth = {}
    for d in (2, 3, 4, 5):
        cs = [v for (cid, dd), v in case_stats.items() if dd == d]
        p50s = [v["p50_ms"] for v in cs]
        p95s = [v["p95_ms"] for v in cs]
        bytess = [v["bytes"] for v in cs]
        nodes = sum(v["nodes"] for v in cs)
        qnodes = sum(v["qnodes"] for v in cs)
        cutoffs = sum(v["cutoffs"] for v in cs)
        tt_hits = sum(v["tt_hits"] for v in cs)
        ebfs_root = [v["nodes"] ** (1.0 / d) for v in cs if v["nodes"] > 0]
        ebfs_ratio = []
        if d >= 3:
            for v in cs:
                prev = case_stats.get((v["id"], d - 1))
                if prev and prev["nodes"] > 0:
                    ebfs_ratio.append(v["nodes"] / prev["nodes"])
        by_depth[str(d)] = {
            "cases": len(cs),
            "median_case_p50_ms": round(statistics.median(p50s), 3),
            "median_case_p95_ms": round(statistics.median(p95s), 3),
            "median_case_bytes": int(statistics.median(bytess)),
            "total_nodes": nodes,
            "total_qnodes": qnodes,
            "qnode_share": round(qnodes / nodes, 4) if nodes else 0,
            "total_cutoffs": cutoffs,
            "total_tt_hits": tt_hits,
            "total_bytes": sum(bytess),
            "median_ebf_nth_root": round(statistics.median(ebfs_root), 2),
            "median_ebf_ratio": round(statistics.median(ebfs_ratio), 2) if ebfs_ratio else None,
        }

    # 2. Compare against Phase 03C archive (final)
    arch = {}
    for r in csv.DictReader(ARCHIVE_CASES.open()):
        if r["version"] == "final":
            arch[(r["id"], int(r["depth"]))] = r

    ratios = []
    node_mismatches = 0
    for k, v in case_stats.items():
        if k in arch:
            a = arch[k]
            if int(a["nodes"]) != v["nodes"]:
                node_mismatches += 1
            ap50 = float(a["p50"])
            if v["p50_ms"] > 0 and ap50 > 0:
                ratios.append(v["p50_ms"] / ap50)
    geomean_vs_03c = math.exp(sum(math.log(x) for x in ratios) / len(ratios)) if ratios else None

    # 3. TT diagnostics summary
    tt_rows = list(csv.DictReader((M1 / "tt_diagnostics.csv").open()))
    total_lookups = sum(int(r["tt_lookups"]) for r in tt_rows)
    total_hits = sum(int(r["tt_hits"]) for r in tt_rows)
    total_adeq = sum(int(r["tt_adequate_depth"]) for r in tt_rows)
    total_exact = sum(int(r["tt_exact_return"]) for r in tt_rows)
    total_lower = sum(int(r["tt_lower_tighten"]) for r in tt_rows)
    total_upper = sum(int(r["tt_upper_tighten"]) for r in tt_rows)
    total_bcut = sum(int(r["tt_bound_cutoff"]) for r in tt_rows)
    total_stores = sum(int(r["tt_stores"]) for r in tt_rows)
    total_ow = sum(int(r["tt_overwrites"]) for r in tt_rows)
    max_entries = max(int(r["tt_entries_peak"]) for r in tt_rows)
    max_key = max(int(r["max_key_chars"]) for r in tt_rows)
    avg_key = sum(float(r["avg_key_chars"]) * int(r["tt_lookups"]) for r in tt_rows) / max(1, total_lookups)

    summary = {
        "search_by_depth": by_depth,
        "vs_phase03c_final": {
            "matched_cases": len(ratios),
            "node_mismatches": node_mismatches,
            "geomean_p50_ratio_m1_over_03c": round(geomean_vs_03c, 3) if geomean_vs_03c else None,
        },
        "tt_summary": {
            "total_lookups": total_lookups,
            "total_hits": total_hits,
            "hit_rate": round(total_hits / max(1, total_lookups), 4),
            "adequate_depth_hits": total_adeq,
            "exact_returns": total_exact,
            "lower_tightens": total_lower,
            "upper_tightens": total_upper,
            "bound_cutoffs": total_bcut,
            "total_stores": total_stores,
            "total_overwrites": total_ow,
            "peak_entries_single_search": max_entries,
            "weighted_avg_key_chars": round(avg_key, 1),
            "max_key_chars": max_key,
        },
    }
    out = M1 / "summary.json"
    out.write_text(json.dumps(summary, indent=2) + "\n")
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
