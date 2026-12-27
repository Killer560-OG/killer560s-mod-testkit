"""Adds up the [waits] lines of many run logs: where test runs spend the most time in waitTicks.

Usage: python -I tools/fixed-waits.py LOG_OR_GLOB...   Each log names only its own longest waits (harness/FixedWaits).
"""
import collections
import glob
import re
import sys

seconds, runs, total, logs = collections.Counter(), collections.Counter(), 0.0, 0
for path in (p for a in sys.argv[1:] for p in glob.glob(a)):
    seen = False
    for line in open(path, encoding="utf-8", errors="replace"):
        m = re.search(r"\[waits\] ([\d.]+) s (.+)", line)
        if not m:
            continue
        if m[2].startswith("in waitTicks"):
            total += float(m[1])
            seen = True
        else:
            seconds[m[2].strip()] += float(m[1])
            runs[m[2].strip()] += 1
    logs += seen
print(f"{logs} logs, {total / 60:.1f} min in waitTicks")
for line, s in seconds.most_common(40):
    print(f"{s:8.1f} s  {runs[line]:4d} logs  {line}")
