#!/usr/bin/env python3
"""N-00: turn the spike's raw CSVs into the tables SPIKE_REPORT.md needs.

    python3 scripts/summarize.py results/runs.csv [results/system_samples.csv]

Standard library only. It never invents a number: every figure printed is computed from the CSV rows,
and anything it cannot compute is shown as "n/a". Rules applied (Plan 1B section 9, step 4):
  * run 1 of each prompt is a warm-up and is excluded from the statistics (it is still counted),
  * statistics are the median with the min-max range,
  * the decision-gate number is the median decode speed over all non-warm-up runs that produced at
    least MIN_TOKENS tokens, because speed on a 15-token answer is mostly noise.
"""
from __future__ import annotations

import csv
import re
import statistics
import sys
from collections import defaultdict
from pathlib import Path

MIN_TOKENS = 32
PROMPTS_KT = Path(__file__).resolve().parent.parent / "app/src/main/java/dev/nexus/spike/Prompts.kt"
NUMERIC = ["init_s", "ttft_app_s", "ttft_engine_s", "prefill_tok", "decode_tok", "prefill_tps",
           "decode_tps", "total_s", "chunks", "pss_mb", "battery_pct", "battery_temp_c", "thermal_status",
           "elapsed_s", "run_idx"]


def num(value: str | None) -> float | None:
    """Parse a CSV cell; blanks, 'NA' and the app's -1 'unavailable' marker all become None."""
    try:
        x = float(value) if value not in (None, "", "NA") else None
    except ValueError:
        return None
    return None if x is not None and x < 0 else x


def fmt(x: float | None, digits: int = 2) -> str:
    return "n/a" if x is None else f"{x:.{digits}f}"


def med_range(values: list[float]) -> str:
    if not values:
        return "n/a"
    return f"{statistics.median(values):.2f} ({min(values):.2f}-{max(values):.2f})"


def expected_prompt_ids() -> list[str]:
    """The prompt ids the app benchmarks, read from Prompts.kt so the two cannot drift apart."""
    if not PROMPTS_KT.exists():
        return []
    return re.findall(r'BenchPrompt\(\s*"([a-z0-9_]+)"', PROMPTS_KT.read_text(encoding="utf-8"))


def load(path: str) -> list[dict]:
    with open(path, newline="", encoding="utf-8") as fh:
        return list(csv.DictReader(fh))


def summarize_runs(rows: list[dict]) -> None:
    ids = expected_prompt_ids()
    bench = [r for r in rows if r["prompt_id"] in ids]
    groups: dict[tuple, list[dict]] = defaultdict(list)
    for r in bench:
        groups[(r["model"], r["backend"], r["ctx"], r["set"])].append(r)

    if not groups:
        print("No benchmark rows found (prompt ids expected: %s)." % ", ".join(ids))

    for (model, backend, ctx, pset), grp in sorted(groups.items()):
        print(f"\n### {model} | backend {backend} | context {ctx} | prompt set {pset}\n")

        # Acceptance check: all 30 runs, no blank fields, nothing that failed.
        want = {(p, i) for p in ids for i in (1, 2, 3)}
        have = {(r["prompt_id"], int(float(r["run_idx"]))) for r in grp}
        blanks = sum(1 for r in grp for k, v in r.items() if v is None or v == "")
        unavailable = sum(1 for r in grp for k in ("ttft_engine_s", "decode_tps", "decode_tok") if num(r[k]) is None)
        bad = [r for r in grp if r["finish"] != "stop"]
        print(f"- runs present: {len(have & want)}/{len(want)}"
              + (f" (missing: {sorted(want - have)})" if want - have else ""))
        print(f"- blank cells: {blanks}; engine metrics unavailable (-1/NA): {unavailable}; "
              f"runs that did not finish normally: {len(bad)}")
        for r in bad:
            print(f"  - {r['prompt_id']} #{r['run_idx']}: {r['finish']}")

        print("\n| prompt | TTFT engine s | TTFT app s | prefill tok/s | decode tok/s | decode tokens |")
        print("|---|---|---|---|---|---|")
        gate: list[float] = []
        for pid in ids:
            measured = [r for r in grp if r["prompt_id"] == pid and int(float(r["run_idx"])) > 1
                        and r["finish"] == "stop"]  # failed runs are listed above, not averaged in
            col = lambda k: [v for v in (num(r[k]) for r in measured) if v is not None]
            print(f"| {pid} | {med_range(col('ttft_engine_s'))} | {med_range(col('ttft_app_s'))} | "
                  f"{med_range(col('prefill_tps'))} | {med_range(col('decode_tps'))} | {med_range(col('decode_tok'))} |")
            gate += [num(r["decode_tps"]) for r in measured
                     if num(r["decode_tps"]) is not None and (num(r["decode_tok"]) or 0) >= MIN_TOKENS]
        print(f"\n**Decision-gate decode speed** (median over non-warm-up runs with >= {MIN_TOKENS} tokens, "
              f"n={len(gate)}): {fmt(statistics.median(gate) if gate else None)} tok/s")
        init = sorted({r["init_s"] for r in grp})
        print(f"\nEngine init time(s) seen: {', '.join(init)} s | last-row PSS: {grp[-1]['pss_mb']} MB | "
              f"battery {grp[0]['battery_pct']}% -> {grp[-1]['battery_pct']}%, "
              f"thermal status at end {grp[-1]['thermal_status']}")


def summarize_sustained(rows: list[dict]) -> None:
    sus = [r for r in rows if r["prompt_id"] == "sustained"]
    if not sus:
        return
    t0 = num(sus[0]["elapsed_s"]) or 0.0
    per_min: dict[int, list[dict]] = defaultdict(list)
    for r in sus:
        per_min[int(((num(r["elapsed_s"]) or t0) - t0) // 60)].append(r)
    print("\n### Sustained run (tokens/s over time, protocol step 5)\n")
    print("| minute | runs | decode tok/s median | battery temp C | thermal status (max) | PSS MB |")
    print("|---|---|---|---|---|---|")
    medians = []
    for m in sorted(per_min):
        g = per_min[m]
        tps = [v for v in (num(r["decode_tps"]) for r in g) if v is not None]
        temps = [v for v in (num(r["battery_temp_c"]) for r in g) if v is not None]
        th = [v for v in (num(r["thermal_status"]) for r in g) if v is not None]
        pss = [v for v in (num(r["pss_mb"]) for r in g) if v is not None]
        medians.append(statistics.median(tps) if tps else None)
        print(f"| {m} | {len(g)} | {fmt(medians[-1])} | {fmt(max(temps) if temps else None, 1)} | "
              f"{fmt(max(th) if th else None, 0)} | {fmt(max(pss) if pss else None, 0)} |")
    ok = [x for x in medians if x is not None]
    if len(ok) >= 6:
        first, last = statistics.mean(ok[:3]), statistics.mean(ok[-3:])
        print(f"\nFirst 3 min mean {first:.2f} tok/s, last 3 min mean {last:.2f} tok/s "
              f"({(last / first - 1) * 100:+.1f}% change).")


def summarize_system(path: str) -> None:
    rows = load(path)
    print("\n### System-side samples (adb)\n")
    by_label: dict[str, list[dict]] = defaultdict(list)
    for r in rows:
        by_label[r["label"]].append(r)
    print("| label | samples | peak PSS MB | min MemAvailable MB | battery % first->last | max battery C | max thermal |")
    print("|---|---|---|---|---|---|---|")
    for label, g in by_label.items():
        col = lambda k: [v for v in (num(r[k]) for r in g) if v is not None]
        pss, avail = col("pss_total_kb"), col("mem_available_kb")
        temp, th = col("battery_temp_c"), col("thermal_status")
        print(f"| {label} | {len(g)} | {fmt(max(pss) / 1024 if pss else None, 0)} | "
              f"{fmt(min(avail) / 1024 if avail else None, 0)} | {g[0]['battery_pct']}->{g[-1]['battery_pct']} | "
              f"{fmt(max(temp) if temp else None, 1)} | {fmt(max(th) if th else None, 0)} |")


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    rows = load(sys.argv[1])
    summarize_runs(rows)
    summarize_sustained(rows)
    if len(sys.argv) > 2:
        summarize_system(sys.argv[2])
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
