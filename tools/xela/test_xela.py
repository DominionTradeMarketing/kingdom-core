#!/usr/bin/env python3
"""Offline checks for Xela: the knowledge pack builds from the repo and real player questions find the right pages.

    python3 tools/xela/test_xela.py

No Discord, no model needed. Add a case whenever a player question gets a wrong page.
"""
from __future__ import annotations

import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import build_kb  # noqa: E402
from xela import Index, clean, finish  # noqa: E402

REPO = HERE.parents[1]

# question -> a page id (or id prefix) that must be among the pages Xela reads for it
CASES = {
    "how do I join the server": "guide/how-to-join-the-server",
    "what's the server ip": "guide/how-to-join-the-server",
    "it says channel missing when I join": "guide/problems-joining",
    "is the server on right now? how do I start it": "guide/is-the-server-on",
    "what key opens the menu": "controls",
    "how do I dodge": "controls",
    "what button summons my horse": "controls",
    "how do I fast travel": "controls",
    "who sells potions": "npcs",
    "where do I pick a class": "npcs",
    "how do I beat the alpha yeti": "kingdom_bestiary/alpha_yeti",
    "what does the naga drop": "kingdom_bestiary/naga",
    "what's in the naga dungeon": "kingdom_dungeons/naga",
    "where is the hydra gate": "kingdom_dungeons/hydra",
    "what skills does the mage have": "kingdom_classes/mage",
    "what does meteor do": "kingdom_classes/mage",
    "how much does it cost to switch class": "kingdom_settings/economy",
    "what happens to my coins when I die": "kingdom_settings/bank",
    "how does bank interest work": "kingdom_settings/bank",
    "how do I get the alchemist companion": "kingdom_quests/alchemist",
    "how do I get a cinder drake": "kingdom_mounts/cinder_drake",
    "what does the starfall set bonus do": "kingdom_gear/starfall",
    "how much is a healing potion": "kingdom_shops/",
    "what is a forge for in my kingdom": "kingdom_modules/forge",
    "how much does fast travel cost": "kingdom_settings/travel",
    "how do levels work": "kingdom_settings/levels",
    "is there hunger": "guide/health-food-and-dying",
    "how do I make money": "guide/coins-and-money",
    "what order do I fight the bosses in": "guide/getting-stronger",
    "how do I start a kingdom": "guide/playing-with-friends",
    "how does the werewolf curse work": "system/curse/",
    "how do i equip titles": "screen/titles-and-collections",
    "how do I change my title": "guide/titles-and-collections",
    "how do I sell gems": "screen/jeweler",
    "how do I put coins in the bank": "screen/banker",
    "how do I send coins to a friend": "screen/banker",
    "how do I invite someone to my clan": "screen/clan-registrar",
    "where is the stronger tab": "menu",
    "what do I do next": "guide/where-to-find-things-menu",
    "why can't I whistle for my mount": "messages/mount/",
    "how do I join a party": "guide/parties",
    "how do I find the blacksmith": "guide/finding-people-and-places-in-town",
    "how do bounties work": "guide/bounties-and-daily-contracts",
    "how do I enter the naga dungeon": "guide/boss-dungeons-how-to-enter",
    "how do I make money fast": "guide/coins-and-money",
    "how do I fly": "overview/mounts",
    "which mounts can fly": "overview/mounts",
    "what boss comes after the hydra": "overview/bosses",
    "what does the mage meteor skill do": "kingdom_classes/mage",
}


def main() -> int:
    chunks = build_kb.build(REPO)
    assert len(chunks) > 150, f"only {len(chunks)} pages"
    kinds = {c["kind"] for c in chunks}
    for need in ("guide", "controls", "npcs", "bestiary", "quests", "dungeons", "classes", "settings", "system"):
        assert need in kinds, f"no {need} pages"
    assert all(len(c["text"]) <= build_kb.MAX_CHUNK + 400 for c in chunks), "a page is too long"
    controls = next(c for c in chunks if c["id"] == "controls")["text"]
    for key in ("` (the key under Esc)", "Alt+R", "Alt+M", "Z: Ability 1", "Left Alt: Dodge"):
        assert key in controls, f"controls page lacks {key}"

    idx = Index(chunks)
    bad = 0
    for q, want in CASES.items():
        got = [c.id for c in idx.search(q)]
        if not any(g == want or g.startswith(want) for g in got):
            bad += 1
            print(f"FAIL {q!r}: wanted {want}, got {got}")
    # answer tidying
    assert clean("<think>hmm</think>Hello @everyone") == "Hello @\u200beveryone"
    pages = idx.search("what does the naga drop")
    text, src = finish("It drops scales [1]. Also [2,1].", pages, "")
    assert "[" not in text and src and src[0] == pages[0].title.split(" (part")[0], (text, src)
    from xela import drop_unknown_commands
    with_cmds = Index(chunks + [{"id": "commands", "title": "Chat commands", "kind": "commands", "text": "/hub\n/tpa <player>"}])
    fixed = drop_unknown_commands("Tap Left Alt to dodge. You can also type /dodge in chat. Use /hub to go home.", with_cmds)
    assert "/dodge" not in fixed and "/hub" in fixed and "Left Alt" in fixed, fixed
    from xela import drop_unknown_tabs
    menu = next((c["text"] for c in chunks if c["id"] == "menu"), "")
    assert "- Party" in menu and "- Vault" in menu and "Tab groups: Journey" in menu, "the Kingdom menu page lost its tabs:\n" + menu
    tabbed = drop_unknown_tabs("Press ` and select the Mining tab. Go to the **Party** tab and click Companions.", idx)
    assert "Mining tab" not in tabbed and "Party" in tabbed, tabbed
    assert "Character" in drop_unknown_tabs("Open the Character tab, then Vault.", idx)
    t, src = finish("I only know about Kingdom Core. [1]", pages, "")
    assert src == [], src
    mage = next(c for c in chunks if c["id"] == "kingdom_classes/mage")["text"]
    assert "cooldown: 40 seconds" in mage, "cooldowns need their unit"
    assert not any(c["id"].endswith("Definition") for c in chunks), "config docs leaked into the pack"
    print(f"{len(CASES) - bad}/{len(CASES)} questions found the right page; {len(chunks)} pages")
    named = own_pages(idx)
    import eval_xela
    facts = 0
    for case in eval_xela.HAND + eval_xela.generated(REPO):
        pages = idx.search(case["q"])
        why = eval_xela.check(case, "\n".join(p.text for p in pages))
        if case.get("page") and pages[0].title != case["page"]:
            why.append(f"first page is {pages[0].title!r}")
        if why:
            facts += 1
            print(f"FAIL facts for {case['q']!r}: {'; '.join(why)}")
    if not facts:
        print("every question in eval_xela.py finds pages that hold its answer")
    game = game_ask()
    return 1 if bad or named or facts or game else 0


# What players ask about a named thing. Its own page must be among the first three she reads, for EVERY item,
# creature, mount, class, companion, dungeon, quest and kingdom building in the game.
ASKED = {"item": ["where do I get {n}", "what is {n} for", "how do i make {n}"],
         "bestiary": ["where do I find {n}", "how do I beat {n}", "what does {n} drop"],
         "mounts": ["how do I get the {n} mount"], "classes": ["what does the {n} class do"],
         "companions": ["how do I get the {n} companion"], "dungeons": ["where is the {n} dungeon"],
         "quests": ["how do I do the quest {n}"], "modules": ["what does the {n} building do"]}


def own_pages(idx) -> int:
    asked = missed = 0
    for c in idx.chunks:
        if c.kind not in ASKED or len(c.name) < 4 or ("(part" in c.title and "(part 1)" not in c.title):
            continue
        for template in ASKED[c.kind]:
            asked += 1
            q = template.format(n=c.name)
            if not any(p.name == c.name and p.kind == c.kind for p in idx.search(q)[:3]):
                missed += 1
                print(f"FAIL {q!r} doesn't find {c.title!r}")
    items = sum(1 for c in idx.chunks if c.kind == "item")
    assert items > 300, f"only {items} item pages: the item notes are broken"
    if not missed:
        print(f"{asked} questions about named things each find that thing's own page ({items} item pages)")
    return missed


def game_ask() -> int:
    """/ask in game: the mod's question comes in on 127.0.0.1 and the answer goes back as JSON (no model needed)."""
    try:
        import asyncio
        import socket

        import aiohttp
        import bot
    except ImportError as e:
        print(f"in-game /ask check skipped ({e}); pip install -r tools/xela/requirements.txt to run it")
        return 0
    from xela import Answer, Settings

    seen = {}

    class FakeXela:
        def __init__(self, *a):
            pass

        def answer(self, question, status="", history=None):
            seen.update(question=question, status=status)
            return Answer("Press **Left Alt** to dodge.", ["Controls and hotkeys"], "test-model")

    async def run() -> list[str]:
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            port = s.getsockname()[1]
        bot.Knowledge.refresh = lambda self: False  # the pack is checked above; no LM Studio here
        bot.Xela = FakeXela
        b = bot.XelaBot(Settings(game_port=port), content_intent=False)
        await b._listen_for_game()
        bad = []
        url = f"http://127.0.0.1:{port}/ask"
        try:
            async with aiohttp.ClientSession() as http:
                async with http.post(url, json={"player": "H0rizin", "question": "  how do\nI   dodge? "}) as r:
                    got = await r.json()
                    if r.status != 200 or got != {"text": "Press **Left Alt** to dodge.", "sources": ["Controls and hotkeys"], "ok": True}:
                        bad.append(f"answer: {r.status} {got}")
                if seen.get("question") != "how do I dodge?" or "inside the game" not in seen.get("status", ""):
                    bad.append(f"Xela was asked: {seen}")
                async with http.post(url, json={"player": "H0rizin", "question": "   "}) as r:
                    if r.status != 400:
                        bad.append(f"empty question: {r.status}")
                async with http.post(url, data=b"not json") as r:
                    if r.status != 400:
                        bad.append(f"not JSON: {r.status}")
                b.waiting = bot.MAX_WAITING
                async with http.post(url, json={"player": "H0rizin", "question": "busy?"}) as r:
                    got = await r.json()
                    if got.get("ok") or "minute" not in got.get("text", ""):
                        bad.append(f"busy: {got}")
            host = b.game_runner.addresses[0][0]
            if host != "127.0.0.1":
                bad.append(f"listening on {host}, must be this machine only")
        finally:
            await b.game_runner.cleanup()
        return bad

    bad = asyncio.run(run())
    for line in bad:
        print("FAIL in-game /ask:", line)
    if not bad:
        print("in-game /ask: question in, answer out, bad requests refused, this machine only")
    return len(bad)


if __name__ == "__main__":
    sys.exit(main())
