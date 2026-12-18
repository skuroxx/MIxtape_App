#!/usr/bin/env python3
"""Prints the 10 slowest Gradle tasks from the newest --profile report and appends them to the job summary.

  python3 .github/scripts/slowest-gradle-tasks.py "Release APK"
"""
import glob
import os
import re
import sys

title = sys.argv[1] if len(sys.argv) > 1 else "Build"
reports = sorted(glob.glob("build/reports/profile/profile-*.html"))
if not reports:
    raise SystemExit(0)
html = open(reports[-1], encoding="utf-8", errors="ignore").read()
m = re.search(r"<h2>Task Execution</h2>.*?<table>(.*?)</table>", html, re.S)
if not m:
    raise SystemExit(0)
rows = re.findall(r"<tr>\s*<td[^>]*>(.*?)</td>\s*<td class=\"numeric\">(.*?)</td>", m.group(1), re.S)
tasks = []
for t, d in rows:
    name = re.sub(r"<[^>]+>", "", t).strip()
    if name.count(":") >= 2:
        tasks.append((name, d.strip()))
lines = [f"### Top 10 Slowest Gradle Tasks ({title})", ""] + [f"- `{t}`: **{d}**" for t, d in tasks[:10]]
print("\n".join(lines))
summary = os.environ.get("GITHUB_STEP_SUMMARY")
if summary:
    with open(summary, "a", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
