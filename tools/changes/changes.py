#!/usr/bin/env python3
"""What the app says about its versions (app/src/phone/assets/changes.md, app/src/tv/assets/changes.md), for GitHub.

    changes.py nightly [<commit>]     what "# next" says now and didn't at <commit>: the nightly's notes
    changes.py release 0.1.7          that version's part; fails when it has none (write it before the tag)
    ... --tv                          the TV app's file

Every change a person can notice gets a line under "# next", in the words of somebody who uses Lumora: what they can do
now, or what no longer goes wrong. For a release "# next" is renamed to "# 0.1.7 · 2027-01-05".
"""
import subprocess, sys

TV = "--tv" in sys.argv
args = [a for a in sys.argv[1:] if not a.startswith("--")]
FILE = "app/src/%s/assets/changes.md" % ("tv" if TV else "phone")
GROUPS = ["New", "Better", "Fixed"]

def section(text, name):
    """{group: [lines]} of the version called [name]."""
    out, on, group = {}, False, None
    for l in text.splitlines():
        if l.startswith("# "): on, group = l[2:].split("·")[0].strip() == name, None
        elif on and l.startswith("## "): group = l[3:].strip()
        elif on and group and l.startswith("- "): out.setdefault(group, []).append(l)
    return out

def show(groups): return "\n\n".join("### %s\n\n%s" % (g, "\n".join(groups[g])) for g in GROUPS if groups.get(g))

def main():
    text = open(FILE, encoding="utf-8").read()
    if args[0] == "release":
        body = show(section(text, args[1]))
        if not body: sys.exit("%s has no part for %s" % (FILE, args[1]))
        return print(body)
    before = ""
    if len(args) > 1 and args[1]:
        got = subprocess.run(["git", "show", "%s:%s" % (args[1], FILE)], capture_output=True, text=True)
        before = got.stdout if got.returncode == 0 else ""
    known = set(before.splitlines())
    new = {g: [l for l in ls if l not in known] for g, ls in section(text, "next").items()}
    print(show(new) or "Small things under the hood, nothing you would notice.")

main()
