#!/usr/bin/env python3
"""Does Xela answer right? About 100 player questions, each with the facts a right answer must hold.

    python3 tools/xela/eval_xela.py            # no model: do the pages she would read hold the facts?
    python3 tools/xela/eval_xela.py --ask      # on xelabrain: ask the real model and check its answers

Most questions are made from the game's own data on every run (every boss alloy, every gear tier, a spread of
drops, shop goods, gems and creatures), so a new item or a changed recipe is tested without anyone writing a
case. HAND holds the rest. A case passes when the text holds every "all" string, at least one "any" string,
and no "never" string (case ignored). Without --ask the text is the first pages she reads; a miss there means
the notes or the lookup are wrong, and no model could answer. With --ask it is her answer.

Exit code 1 when fewer than --pass percent pass (default 100 without --ask, 90 with it).
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import build_kb  # noqa: E402
import items as items_mod  # noqa: E402
from xela import Embedder, Index, Settings, Xela  # noqa: E402

REPO = HERE.parents[1]

# Questions the data can't make. Facts come from docs/player-guide.md and the controls list.
HAND = [
    {"q": "how do I dodge", "all": ["Left Alt"]},
    {"q": "what key opens the menu", "all": ["`"]},
    {"q": "how do I call my mount", "all": ["Alt+R"], "any": ["Stablemaster", "whistle"]},
    {"q": "how do I fast travel", "all": ["Alt+M"]},
    {"q": "how do I open my vault", "any": ["Alt+V", "/vault"]},
    {"q": "how do I teleport to my friend", "all": ["/tpa"]},
    {"q": "how do I get back to town", "all": ["/hub"]},
    {"q": "is there hunger", "any": ["no hunger", "isn't any hunger", "is no hunger", "not have hunger", "there isn't hunger"]},
    {"q": "what boss comes after the lich", "all": ["Minoshroom"]},
    {"q": "what is the boss order", "all": ["Naga", "Lich", "Hydra", "Snow Queen"]},
    {"q": "how do I send coins to a friend", "all": ["Banker"]},
    {"q": "where do I learn new skills", "all": ["Class Master"]},
    {"q": "who sells potions", "all": ["Alchemist"]},
    {"q": "where do I sell gems", "all": ["Jeweler"]},
    {"q": "how do I see my mining rank", "all": ["/kingdom mining"]},
    {"q": "how do I start a clan", "all": ["Clan Registrar"]},
    {"q": "what do I need before my clan can found a kingdom", "all": ["Naga"]},
    {"q": "how do I become a werewolf", "any": ["bitten", "bite"]},
    {"q": "where do I get bounties", "all": ["Bounty Master"]},
    {"q": "how do I join a party", "any": ["invite", "Join"]},
    {"q": "what level do I need to enter the hydra dungeon", "any": ["no level", "don't need a", "don't need any", "do not need", "isn't a level", "any level"]},
    {"q": "is the server on", "any": ["!status", "ONLINE", "OFFLINE"]},
    {"q": "how do I ask you a question in game", "all": ["/ask"]},
    {"q": "where do i find lichbound silver", "all": ["Blacksmith", "Exanimate Essence"], "any": ["Lich"],
     "never": ["repair your Lichbound gear at"]},
]


def generated(repo: Path) -> list[dict]:
    lang = json.loads((repo / build_kb.LANG).read_text(encoding="utf-8"))
    it = items_mod.Items(repo, lang, build_kb.Names(lang))
    it.build()
    cases: list[dict] = []

    def who(row: str) -> str | None:
        m = re.match(r"Drops from (.+?) \((?:enemy|rare boss|boss dungeon)\)", row)
        return re.sub(r"^The ", "", m.group(1)).split(",")[0] if m else None

    # every boss alloy: who makes it and from what
    for path in it.alloys:
        item = "kingdom_core:" + path
        ins = [it.n(i) for i in it.inputs.get(item, [])]
        if ins:
            cases.append({"q": f"where do I get {it.n(item)}", "all": ["Blacksmith"], "any": ins,
                          "page": "Item: " + it.n(item)})
    # every gear tier: level and boss
    for n, t in sorted(it.tiers.items()):
        if n == 1:
            continue
        boss = re.sub(r"^the ", "", t.get("boss_name", ""))
        case = {"q": f"what do I need to wear tier {n} gear", "all": [str(t["level"])], "page": f"Gear tier {n}: {t['name']}"}
        if boss:
            case["any"] = [boss, boss.rstrip("s")]
        cases.append(case)
        if t.get("part"):
            cases.append({"q": f"how do I get {t['name']} gear", "all": ["Blacksmith"], "any": [it.n(t["part"])]})
    # a spread of monster drops (every 3rd, so the set stays the same from run to run)
    drops = sorted(i for i in it.get if i.startswith("kingdom_core:") and i not in it.gear_piece
                   and any(who(r) for r in it.get[i]))
    for item in drops[::3][:22]:
        names = [w for w in (who(r) for r in it.get[item]) if w]
        cases.append({"q": f"what drops {it.n(item)}", "any": names, "page": "Item: " + it.n(item)})
    # shop goods
    sold = sorted(i for i in it.get if len(it.n(i)) > 3 and any(r.startswith("Buy it from") for r in it.get[i]))
    for item in sold[::max(1, len(sold) // 10)][:10]:
        npc = re.match(r"Buy it from the (.+?) in town", next(r for r in it.get[item] if r.startswith("Buy it from"))).group(1)
        cases.append({"q": f"where can I buy {it.n(item)}", "all": [npc], "page": "Item: " + it.n(item)})
    # gems and ores
    for gem in ("royal_ruby", "flawless_sapphire", "polished_jade"):
        if "kingdom_core:" + gem in it.get:
            cases.append({"q": f"how do I get a {it.n('kingdom_core:' + gem)}", "all": ["Jeweler"],
                          "page": "Item: " + it.n("kingdom_core:" + gem)})
    mined = sorted(i for i in it.get if i.startswith("kingdom_core:") and any(r.startswith("Mine ") for r in it.get[i]))
    for item in mined[::max(1, len(mined) // 5)][:5]:
        ore = re.match(r"Mine (.+?)(?: \(|\.)", next(r for r in it.get[item] if r.startswith("Mine "))).group(1)
        cases.append({"q": f"where do I find {it.n(item)}", "any": [ore, ore.replace("Deepslate ", "")],
                      "page": "Item: " + it.n(item)})
    # class gear pieces: how they are made
    forged = sorted(i for i in it.gear_piece if any("forges it from your" in r for r in it.get.get(i, [])))
    for item in forged[::max(1, len(forged) // 8)][:8]:
        base = it.n(it.inputs[item][0])
        cases.append({"q": f"how do I make the {it.n(item)}", "all": ["Blacksmith"], "any": [base],
                      "page": "Item: " + it.n(item)})
    # creatures: where they live (first words of the bestiary's own "where")
    for entity, c in sorted(it.creatures.items())[::4][:10]:
        where = re.findall(r"[A-Za-z]{5,}", c.get("where", ""))
        if where:
            name = re.sub(r"^The ", "", c["name"]).split(",")[0]
            cases.append({"q": f"where do I find {name}", "any": where[:4]})
    return cases


def check(case: dict, text: str) -> list[str]:
    low = text.lower()
    why = [f"missing {s!r}" for s in case.get("all", []) if s.lower() not in low]
    if case.get("any") and not any(s.lower() in low for s in case["any"]):
        why.append(f"none of {case['any']}")
    why += [f"says {s!r}" for s in case.get("never", []) if s.lower() in low]
    return why


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--ask", action="store_true", help="ask the real model (LM Studio on this machine)")
    ap.add_argument("--config", default=None, help="xela-helper.json with model settings")
    ap.add_argument("--pass", dest="need", type=float, default=None, help="percent that must pass")
    ap.add_argument("--only", default="", help="only questions containing this text")
    ap.add_argument("--out", default="", help="write every question, answer and verdict here (JSON)")
    a = ap.parse_args()
    need = a.need if a.need is not None else (90.0 if a.ask else 100.0)

    cases = [c for c in HAND + generated(REPO) if a.only.lower() in c["q"].lower()]
    idx = Index(build_kb.build(REPO, None))
    xela = None
    if a.ask:
        settings = Settings.load(Path(a.config).expanduser() if a.config else None)
        emb = Embedder(settings.lm_url, Path("~/.cache/xela-embed.json").expanduser())
        emb.attach(idx)
        xela = Xela(idx, settings, emb)
    failed, log = 0, []
    t0 = time.time()
    for c in cases:
        pages = idx.search(c["q"])
        if xela:
            ans = xela.answer(c["q"])
            text, why = ans.text, check(c, ans.text)
            if not ans.ok:
                why.append("no model answer (fallback page shown)")
        else:
            text = "\n".join(p.text for p in pages)
            why = check(c, text)
            if c.get("page") and pages[0].title != c["page"]:
                why.append(f"first page is {pages[0].title!r}")
        log.append({"q": c["q"], "ok": not why, "why": why, "answer": text if xela else "", "pages": [p.title for p in pages[:3]]})
        if why:
            failed += 1
            print(f"FAIL {c['q']!r}: {'; '.join(why)}")
            if xela:
                print("     " + text.replace("\n", "\n     "))
    done = len(cases) - failed
    pct = 100.0 * done / max(1, len(cases))
    print(f"{done}/{len(cases)} right ({pct:.0f}%), {'real model' if xela else 'pages only'}, {time.time() - t0:.0f}s")
    if a.out:
        Path(a.out).write_text(json.dumps(log, ensure_ascii=False, indent=1), encoding="utf-8")
    return 0 if pct >= need else 1


if __name__ == "__main__":
    sys.exit(main())
