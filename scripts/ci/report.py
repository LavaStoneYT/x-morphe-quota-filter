#!/usr/bin/env python3
"""Posts a CI result summary as a comment on the reports issue (log downloads redirect to hosts that may be blocked
for the person driving the workflow, so results travel as issue comments). Never prints or posts secrets."""
import glob, hashlib, os, subprocess, sys, xml.etree.ElementTree as ET

def tail(path, n):
    try:
        return "".join(open(path, errors="replace").readlines()[-n:])
    except OSError:
        return "(no log)"

def test_totals():
    t = f = e = s = 0
    for p in glob.glob("**/build/test-results/**/*.xml", recursive=True):
        try:
            r = ET.parse(p).getroot()
            t += int(r.get("tests", 0)); f += int(r.get("failures", 0)); e += int(r.get("errors", 0)); s += int(r.get("skipped", 0))
        except ET.ParseError:
            pass
    return t, f, e, s

def sha(path):
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()

def main() -> int:
    job = sys.argv[1]
    run_url = f"{os.environ.get('GITHUB_SERVER_URL')}/{os.environ.get('GITHUB_REPOSITORY')}/actions/runs/{os.environ.get('GITHUB_RUN_ID')}"
    lines = [f"### CI `{job}` - run [{os.environ.get('GITHUB_RUN_ID')}]({run_url}) @ `{os.environ.get('GITHUB_SHA','')[:7]}`", ""]
    for k, v in sorted(os.environ.items()):
        if k.startswith("OUTCOME_"):
            lines.append(f"- **{k[8:].lower().replace('_', ' ')}**: `{v}`")
    if job == "build":
        t, f, e, s = test_totals()
        lines.append(f"- **unit tests**: {t} run, {f} failed, {e} errors, {s} skipped")
    for path in sorted(glob.glob("dist/*") + glob.glob("out/*.apk")):
        lines.append(f"- artifact `{path}`: {os.path.getsize(path)/1e6:.1f} MB, sha256 `{sha(path)[:16]}...`")
    failed = any(v not in ("success", "skipped") for k, v in os.environ.items() if k.startswith("OUTCOME_"))
    import re
    for log in sorted(glob.glob("*.log")):
        try:
            errs = [l.rstrip() for l in open(log, errors="replace") if re.search(r"(error:|^e: |Syntax error|What went wrong|FAILED|Unresolved reference|cannot find symbol|warning: \\[)", l)]
        except OSError:
            errs = []
        if errs and failed:
            lines += ["", f"<details open><summary>compiler/Gradle errors in {log} ({len(errs)} lines)</summary>", "", "```", "\n".join(errs[:80]), "```", "</details>"]
    for log in sorted(glob.glob("*.log") + glob.glob("out/*.log") + glob.glob("emu/*.txt")):
        lines += ["", f"<details><summary>{'tail of ' if failed else ''}{log}</summary>", "", "```", tail(log, 70 if failed else 25).rstrip(), "```", "</details>"]
    body = "\n".join(lines)[:60000]
    with open("report.md", "w") as fh:
        fh.write(body)
    subprocess.run(["gh", "issue", "comment", os.environ.get("REPORT_ISSUE", "1"), "--body-file", "report.md"], check=False)
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
