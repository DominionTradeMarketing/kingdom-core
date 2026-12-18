#!/usr/bin/env python3
"""Picks the agent play test sections a change needs, from the files it touches.

    python3 tools/playtest/select_sections.py <base-commit> <head-commit>
    python3 tools/playtest/select_sections.py --files a.java b.json     (for testing the rules)

Prints the sections as one line: "all", "none", or keys separated by commas (see sections.json).
"""
import json
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))


def glob_re(pattern):
    out = ""
    i = 0
    while i < len(pattern):
        if pattern.startswith("**", i):
            out += ".*"
            i += 2
            if pattern.startswith("/", i):  # "a/**/b" also matches "a/b"
                out = out[:-2] + "(?:.*/)?"
                i += 1
        elif pattern[i] == "*":
            out += "[^/]*"
            i += 1
        else:
            out += re.escape(pattern[i])
            i += 1
    return re.compile(out + r"\Z")


PLAYTEST_CLIENT = "src/main/java/com/dominiontrademarketing/kingdomcore/client/PlaytestClient.java"
METHOD = re.compile(r"^    (?:private |public |protected )?static [^=;]*?\b(\w+)\(.*\)\s*(?:throws [\w., ]+)?\{")
SECTION_CALL = re.compile(r'section\(s, "([^"]+)"\)')
# play test methods that are a whole section, and the section names in script()
ROOT_METHODS = {"mapNames": "map", "townNpcs": "npcs", "mounts": "mounts", "classes": "classes",
                "qualityOfLife": "qol", "heldWeapons": "weapons", "nagaGate": "naga", "fastTravel": "travel",
                "enemies": "enemies", "rareBosses": "bosses", "clan": "clan",
                "combat": "combat", "wildSites": "wild", "ambience": "ambience", "towers": "towers",
                "roads": "roads", "lighting": "lighting"}


def playtest_client_sections(text, changed_lines, rules):
    """Sections whose play test code changed: lines in a section's own method (or in helpers only it
    uses), or in that section's part of script(). Anything shared returns None (every section)."""
    names = rules["section_names"]
    lines = text.split("\n")
    starts = [(i + 1, m.group(1)) for i, l in enumerate(lines) if (m := METHOD.match(l))]
    first_method = starts[0][0] if starts else len(lines) + 1

    def method_at(n):
        cur = None
        for line, name in starts:
            if line <= n:
                cur = name
        return cur

    bodies = {}
    for idx, (line, name) in enumerate(starts):
        end = starts[idx + 1][0] - 1 if idx + 1 < len(starts) else len(lines)
        bodies[name] = bodies.get(name, "") + "\n".join(lines[line - 1:end])
    calls = {m: {o for o in bodies if o != m and re.search(r"\b" + o + r"\b", b)} for m, b in bodies.items()}

    def reach(root):
        seen, todo = set(), [root]
        while todo:
            m = todo.pop()
            for c in calls.get(m, ()):
                if c not in seen:
                    seen.add(c)
                    todo.append(c)
        return seen

    # who uses each method: section roots, and script() call sites by section
    users = {}
    for m, key in ROOT_METHODS.items():
        if m in bodies:
            for r in reach(m) | {m}:
                users.setdefault(r, set()).add(key)
    script_section = {}
    if "script" in bodies:
        sline = dict((n, l) for l, n in starts)["script"]
        cur = None
        for i in range(sline, len(lines) + 1):
            if method_at(i) != "script":
                break
            m = SECTION_CALL.search(lines[i - 1])
            if m:
                cur = names.get(m.group(1), "*")
            script_section[i] = cur or "*"
            for o in bodies:
                if o != "script" and re.search(r"\b" + o + r"\(", lines[i - 1]) or re.search(r"::" + o + r"\b", lines[i - 1]):
                    for r in reach(o) | {o}:
                        users.setdefault(r, set()).add(cur or "*")
    picked = set()
    for n in changed_lines:
        if n < first_method:
            if lines[n - 1].startswith("import ") or not lines[n - 1].strip():
                continue
            return None
        m = method_at(n)
        if m == "script":
            key = script_section.get(n, "*")
            if key == "*":
                return None
            picked.add(key)
            continue
        if m in ROOT_METHODS:
            picked.add(ROOT_METHODS[m])
            continue
        u = users.get(m)
        if not u or "*" in u:
            return None
        picked |= u
    return picked


def changed_new_lines(base, head, path):
    out = subprocess.run(["git", "diff", "-U0", base + "..." + head, "--", path], capture_output=True, text=True).stdout
    lines = []
    for h in re.finditer(r"^@@ -\d+(?:,\d+)? \+(\d+)(?:,(\d+))? @@", out, re.M):
        start, count = int(h.group(1)), int(h.group(2) or 1)
        lines.extend(range(start, start + count) if count else [max(start, 1)])
    return lines


# a file with one of these registers itself with the game, so nothing has to name it for it to run
SELF_REGISTERING = re.compile(r"@EventBusSubscriber|@SubscribeEvent|@Mixin\b|@Mod\b")


def _named_by(path, head):
    stem = os.path.basename(path).rsplit(".", 1)[0]
    if len(stem) < 4:
        return None
    out = subprocess.run(["git", "grep", "-l", "-w", "-F", "-e", stem, head, "--", "src/main"],
                         capture_output=True, text=True).stdout
    return [u.split(":", 1)[1] for u in out.splitlines() if ":" in u and u.split(":", 1)[1] not in (path, PLAYTEST_CLIENT)]


def unlisted_file_sections(path, head, rules):
    """Sections for a file sections.json doesn't list (usually one a change just added): such a file only
    matters through the files that name it, so it gets their sections, followed through other unlisted files.
    Returns (sections, the files that name it), or None when that can't be told safely (it registers itself
    with the game, nothing names it, or a file that runs in every section names it)."""
    full = [glob_re(p) for p in rules["full"]]
    none = [glob_re(p) for p in rules["none"]]
    sections = {k: [glob_re(p) for p in v] for k, v in rules["sections"].items()}
    picked, seen, todo, first = set(), {path}, [path], None
    while todo:
        x = todo.pop()
        text = subprocess.run(["git", "show", head + ":" + x], capture_output=True, text=True, errors="replace").stdout
        if x.endswith(".java") and SELF_REGISTERING.search(text):
            return None
        users = _named_by(x, head)
        if first is None:
            first = users
            if not users:
                return None
        for u in users or ():
            if u in seen:
                continue
            seen.add(u)
            if any(r.match(u) for r in full):
                return None
            hit = [k for k, rs in sections.items() if any(r.match(u) for r in rs)]
            if hit:
                picked.update(hit)
            elif not any(r.match(u) for r in none):
                todo.append(u)
    return (picked, first) if picked else None


def select(files, rules, playtest_client=None, new_file=None):
    full = [glob_re(p) for p in rules["full"]]
    none = [glob_re(p) for p in rules["none"]]
    sections = {k: [glob_re(p) for p in v] for k, v in rules["sections"].items()}
    picked, why = set(), []
    for f in files:
        if f == PLAYTEST_CLIENT and playtest_client is not None:
            got = playtest_client()
            if got is None:
                return "all", ["%s: shared play test code changed -> every section" % f]
            picked.update(got)
            why.append("%s: play test steps of %s" % (f, ", ".join(sorted(got)) or "no section"))
            continue
        if any(r.match(f) for r in full):
            return "all", ["%s -> every section" % f]
        hit = [k for k, rs in sections.items() if any(r.match(f) for r in rs)]
        if hit:
            picked.update(hit)
            why.append("%s -> %s" % (f, ", ".join(hit)))
        elif any(r.match(f) for r in none):
            why.append("%s -> no section" % f)
        else:
            got = new_file(f) if new_file else None
            if got is None:
                return "all", ["%s isn't in tools/playtest/sections.json -> every section" % f]
            picked.update(got[0])
            why.append("%s (not listed) is used by %s -> %s"
                       % (f, ", ".join(os.path.basename(u) for u in got[1][:4]), ", ".join(sorted(got[0]))))
    if not picked:
        return "none", why
    return ",".join(k for k in sections if k in picked), why


def main():
    rules = json.load(open(os.path.join(HERE, "sections.json")))
    pc = nf = None
    if sys.argv[1:2] == ["--files"]:
        files = sys.argv[2:]
    else:
        base, head = sys.argv[1], sys.argv[2]
        out = subprocess.run(["git", "diff", "--name-only", base + "..." + head], capture_output=True, text=True)
        if out.returncode != 0:
            print("all")
            print("git diff failed, so every section runs: " + out.stderr.strip(), file=sys.stderr)
            return
        files = [f for f in out.stdout.splitlines() if f]

        def nf(f):
            return unlisted_file_sections(f, head, rules)

        def pc():
            text = subprocess.run(["git", "show", head + ":" + PLAYTEST_CLIENT], capture_output=True, text=True).stdout
            return playtest_client_sections(text, changed_new_lines(base, head, PLAYTEST_CLIENT), rules) if text else None
    result, why = select(files, rules, pc, nf)
    for w in why:
        print("  " + w, file=sys.stderr)
    print(result)


if __name__ == "__main__":
    main()
