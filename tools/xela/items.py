#!/usr/bin/env python3
"""One page per item for Xela: what it is, every way to get it, and everything it is for.

The other pages follow the game's files (one page per recipe file, per shop, per monster), so "where do I find
Lichbound Silver?" used to land on whichever page happened to say "Lichbound". Here every fact about one item is
gathered on that item's own page, from the same files the game reads:

  get it:  station recipes (kingdom_recipes), the Blacksmith's alloy service, crafting / smelting / gear upgrade
           recipes (recipe/), shops (kingdom_shops), monster, boss, ore and Wild Cache loot tables (loot_table/ of
           every namespace, so our Twilight Forest boss overrides count), bestiary "drops" lines, clan expeditions
  use it:  every recipe that takes it, the gear tier it is the part for, the gear it repairs, what the Jeweler or a
           clan merchant pays, Twilight Forest tooltips (client/TwilightTooltips)

Each "get it" line for a made item also says where its ingredients come from, so one page answers the whole chain.
"""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

DATA_ROOT = "src/main/resources/data"
KC = DATA_ROOT + "/kingdom_core"
JAVA = "src/main/java/com/dominiontrademarketing/kingdomcore"
ID = re.compile(r"^[a-z0-9_.-]+:[a-z0-9_/.-]+$")
SLOTS = ("helmet", "chestplate", "leggings", "boots")
MAX_USES = 14


def _load(path: Path):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        print(f"skip {path}: {e}", file=sys.stderr)
        return None


def _count(entry: dict) -> str:
    """'1 to 2' from a loot entry's set_count function, '' when it is always one."""
    for fn in entry.get("functions", []) or []:
        if str(fn.get("function", "")).endswith("set_count"):
            c = fn.get("count")
            if isinstance(c, dict) and "min" in c and "max" in c:
                lo, hi = int(c["min"]), int(c["max"])
                return f"{lo}" if lo == hi else f"{lo} to {hi}"
            if isinstance(c, (int, float)) and int(c) != 1:
                return str(int(c))
    return ""


def _loot_items(node, out: list[tuple[str, str]]):
    if isinstance(node, dict):
        name = node.get("name")
        if isinstance(name, str) and ID.match(name) and str(node.get("type", "")).endswith(":item"):
            out.append((name, _count(node)))
        for v in node.values():
            _loot_items(v, out)
    elif isinstance(node, list):
        for v in node:
            _loot_items(v, out)


def _join(parts: list[str]) -> str:
    parts = [p for p in parts if p]
    if len(parts) <= 1:
        return "".join(parts)
    return ", ".join(parts[:-1]) + " and " + parts[-1]


class Items:
    def __init__(self, repo: Path, lang: dict[str, str], names):
        self.repo, self.lang, self.names = repo, lang, names
        self.get: dict[str, list[str]] = {}
        self.short: dict[str, str] = {}   # item -> the shortest honest "where from", for ingredient notes
        self.use: dict[str, list[str]] = {}
        self.about: dict[str, list[str]] = {}
        self.inputs: dict[str, list[str]] = {}  # item -> ingredients of its main recipe
        self.get_groups: dict[str, dict[str, list[str]]] = {}  # item -> sentence start -> names (one line each)
        self.use_groups: dict[str, dict[str, list[str]]] = {}
        self.creatures: dict[str, dict] = {}  # entity id -> bestiary page
        self.gear_piece: dict[str, dict] = {}
        self.alloys: list[str] = []
        self.alloy_fees: list[int] = []
        self.tiers: dict[int, dict] = {}
        self.stations: dict[str, str] = {}

    # ------------------------------------------------------------ helpers

    def n(self, item: str) -> str:
        return self.names(item) or item

    def add_get(self, item: str, line: str, short: str = ""):
        rows = self.get.setdefault(item, [])
        if line not in rows:
            rows.append(line)
        if short and item not in self.short:
            self.short[item] = short

    def add_use(self, item: str, line: str):
        rows = self.use.setdefault(item, [])
        if line not in rows:
            rows.append(line)

    def group_get(self, item: str, lead: str, name: str, short: str = ""):
        rows = self.get_groups.setdefault(item, {}).setdefault(lead, [])
        if name not in rows:
            rows.append(name)
        if short and item not in self.short:
            self.short[item] = short

    def group_use(self, item: str, lead: str, name: str):
        rows = self.use_groups.setdefault(item, {}).setdefault(lead, [])
        if name not in rows:
            rows.append(name)

    def flush_groups(self):
        for groups, add in ((self.get_groups, self.add_get), (self.use_groups, self.add_use)):
            for item, leads in groups.items():
                for lead, names in leads.items():
                    shown = names[:12]
                    more = f" and {len(names) - 12} more" if len(names) > 12 else ""
                    add(item, f"{lead} {', '.join(shown)}{more}.")

    def add_about(self, item: str, line: str):
        rows = self.about.setdefault(item, [])
        if line and line not in rows:
            rows.append(line)

    def creature(self, entity: str) -> str:
        c = self.creatures.get(entity)
        if c:
            name = c.get("name", "")
            kind = "boss dungeon" if c.get("dungeon") else ("rare boss" if c.get("category") == "rare" else "enemy")
            return f"{name} ({kind})"
        ns, path = entity.split(":", 1)
        return self.lang.get(f"entity.{ns}.{path}") or path.replace("_", " ").title()

    def station(self, sid: str) -> str:
        return self.stations.get(sid) or sid.replace("_", " ").title()

    # ------------------------------------------------------------ sources

    def read_basics(self):
        for f in sorted((self.repo / KC / "kingdom_bestiary").glob("*.json")):
            j = _load(f)
            if isinstance(j, dict) and j.get("entity"):
                self.creatures[j["entity"]] = j
        for f in sorted((self.repo / KC / "kingdom_modules").rglob("*.json")):
            j = _load(f)
            if isinstance(j, dict) and j.get("name"):
                self.stations[f.stem] = j["name"]
        src = (self.repo / JAVA / "kingdom" / "KingdomItems.java")
        if src.exists():
            m = re.search(r"ALLOYS\s*=\s*List\.of\((.*?)\);", src.read_text(encoding="utf-8"), re.S)
            if m:
                self.alloys = re.findall(r'"([a-z_]+)"', m.group(1))
        src = (self.repo / JAVA / "npc" / "GearPath.java")
        if src.exists():
            m = re.search(r"ALLOY_FEES\s*=\s*\{([^}]*)\}", src.read_text(encoding="utf-8"))
            if m:
                self.alloy_fees = [int(x) for x in re.findall(r"\d+", m.group(1))]
        j = _load(self.repo / KC / "kingdom_settings" / "gear_tiers.json") or {}
        for t in j.get("tiers", []):
            self.tiers[int(t["tier"])] = t

    def read_gear(self):
        for f in sorted((self.repo / KC / "kingdom_gear").glob("*.json")):
            j = _load(f)
            if not isinstance(j, dict):
                continue
            info = {"set": j.get("name", f.stem), "class": str(j.get("class", "")).title(), "tier": j.get("tier"),
                    "bonus": (j.get("set_bonus") or {}).get("text", "")}
            for slot in SLOTS:
                if slot in (j.get("armor") or {}):
                    self.gear_piece[f"kingdom_core:{f.stem}_{slot}"] = dict(info, slot=slot)
            w = j.get("weapon") or {}
            if w.get("id"):
                self.gear_piece[f"kingdom_core:{w['id']}"] = dict(info, slot="weapon", kind=w.get("type", "weapon"))
            repair = (j.get("armor") or {}).get("repair")
            if repair:
                self.add_use(repair, f"Repairs {info['set']} armor (tier {info['tier']} gear).")
        for item, g in self.gear_piece.items():
            t = self.tiers.get(int(g["tier"] or 0), {})
            what = f"the {g['kind']}" if g["slot"] == "weapon" else f"the {g['slot']}"
            line = f"Class gear: {what} of the {g['set']} set, tier {g['tier']} gear for the {g['class']}."
            if t:
                need = [f"level {t['level']}"] if t.get("level") else []
                if t.get("boss_name"):
                    need.append(f"{t['boss_name']} beaten")
                if need:
                    line += f" To use it you need {_join(need)}."
            if g.get("bonus"):
                line += f" Wearing the whole set as a {g['class']}: {g['bonus']}."
            self.add_about(item, line)

    def read_tiers(self):
        for n, t in sorted(self.tiers.items()):
            part = t.get("part")
            if not part:
                continue
            need = [f"level {t['level']}"]
            if t.get("boss_name"):
                need.append(f"{t['boss_name']} beaten")
            self.add_use(part, f"Gear ladder: the part for tier {n} ({t.get('name', '')}) gear. The Blacksmith in town forges "
                               f"each tier {n} piece from your tier {n - 1} piece plus this (open the Gear tab or talk to him; "
                               f"needs {_join(need)}).")

    def read_station_recipes(self):
        for f in sorted((self.repo / KC / "kingdom_recipes").glob("*.json")):
            j = _load(f) or {}
            for r in j.get("recipes", []):
                out = r.get("output")
                if not out:
                    continue
                stations = r.get("stations") or [r.get("station", f.stem)]
                where = " or ".join(self.station(s) for s in stations)
                ins = r.get("inputs", {})
                recipe = _join([f"{c} {self.n(i)}" for i, c in ins.items()])
                count = int(r.get("count", 1))
                self.inputs.setdefault(out, list(ins))
                path = out.split(":", 1)[1]
                if path in self.alloys:
                    i = self.alloys.index(path)
                    fee = self.alloy_fees[min(i, len(self.alloy_fees) - 1)] if self.alloy_fees else None
                    if fee is not None:
                        self.add_get(out, f"The Blacksmith in town makes it (no clan needed): bring {recipe} and {fee} coins for 1 "
                                          f"{self.n(out)}. Talk to the Blacksmith (or type /blacksmith); the gear that uses it "
                                          f"must be unlocked for you first.", "the Blacksmith or a clan Forge makes it")
                self.add_get(out, f"A clan kingdom's {where} (building level {r.get('level', 1)}) makes {count} from {recipe}, "
                                  f"with no fee.", f"made at a clan's {where}")
                if r.get("about"):
                    self.add_about(out, r["about"])
                for i, c in ins.items():
                    self.group_use(i, f"Made into (at a clan's {where}):", f"{self.n(out)} (takes {c})")

    def read_crafting(self):
        for f in sorted((self.repo / KC / "recipe").glob("*.json")):
            j = _load(f) or {}
            kind = str(j.get("type", ""))
            res = j.get("result") or {}
            out = res.get("id") or res.get("item")
            if not out:
                continue
            if kind.endswith("gear_upgrade"):
                base = (j.get("base") or {}).get("item")
                parts = [(j.get(k) or {}).get("item") for k in ("addition", "template")]
                parts = [p for p in parts if p]
                if not base:
                    continue
                self.inputs.setdefault(out, [base] + parts)
                self.add_get(out, f"The Blacksmith in town forges it from your {self.n(base)} plus "
                                  f"{_join(['1 ' + self.n(p) for p in parts])} (Gear tab in the ` menu shows what you still "
                                  f"need; rolls and runes on the old piece carry over).", "forged by the Blacksmith")
                for p in parts:
                    self.group_use(p, "The Blacksmith uses 1 for each of these gear upgrades:", self.n(out))
                self.add_use(base, f"Upgrades into {self.n(out)} at the Blacksmith.")
            elif kind.endswith("crafting_shaped"):
                counts: dict[str, int] = {}
                for row in j.get("pattern", []):
                    for ch in row:
                        item = (j.get("key", {}).get(ch) or {}).get("item")
                        if item:
                            counts[item] = counts.get(item, 0) + 1
                recipe = _join([f"{c} {self.n(i)}" for i, c in counts.items()])
                self.inputs.setdefault(out, list(counts))
                self.add_get(out, f"Craft it at a crafting table from {recipe}.", "crafted")
                for i, c in counts.items():
                    self.group_use(i, "Crafting table recipes that take it:", f"{self.n(out)} (takes {c})")
            elif kind.endswith(("smelting", "blasting")):
                src = (j.get("ingredient") or {}).get("item")
                if src:
                    self.inputs.setdefault(out, [src])
                    self.add_get(out, f"Smelt {self.n(src)} in a furnace or blast furnace.", f"smelted from {self.n(src)}")
                    self.add_use(src, f"Smelts into {self.n(out)}.")

    def read_shops(self):
        for f in sorted((self.repo / KC / "kingdom_shops").glob("*.json")):
            j = _load(f) or {}
            who = j.get("title") or f.stem.replace("_", " ").title()
            npc = str(j.get("npc", f.stem)).replace("_", " ").title()
            for it in j.get("items", []):
                item = it.get("item")
                if not item:
                    continue
                n = it.get("count", 1)
                price = f"{it.get('price')} coins buys {n} (sold {n} at a time)" if n and n != 1 else f"{it.get('price')} coins each"
                self.add_get(item, f"Buy it from the {npc} in town ({who}): {price}.",
                             f"sold by the {npc}")

    def read_loot(self):
        root = self.repo / DATA_ROOT
        for f in sorted(root.glob("*/loot_table/**/*.json")):
            j = _load(f)
            if j is None:
                continue
            rel = f.relative_to(root).parts
            ns, kind, name = rel[0], rel[2], f.stem
            found: list[tuple[str, str]] = []
            _loot_items(j, found)
            for item, count in found:
                amount = f" ({count} each time)" if count else ""
                if kind == "entities":
                    who = self.creature(f"{ns}:{name}")
                    c = self.creatures.get(f"{ns}:{name}", {})
                    where = f" Found: {c['where']}" if c.get("where") else ""
                    per = " for every fighter" if c.get("dungeon") else ""
                    self.add_get(item, f"Drops from {who}{amount}{per}.{where}", f"drops from {who.split(' (')[0]}")
                elif kind == "blocks":
                    block = self.lang.get(f"block.{ns}.{name}") or name.replace("_", " ").title()
                    if item != f"{ns}:{name}":
                        self.add_get(item, f"Mine {block}{amount}.", f"mined from {block}")
                elif kind == "wild":
                    site = "any guarded wild site (tier bonus roll)" if name == "tier_bonus" else \
                        f"a {name.replace('_', ' ').title()} wild site"
                    if name == "tier_bonus":
                        self.add_get(item, f"Can be in the Wild Cache at {site}{amount}.", "Wild Caches at wild sites")
                    else:
                        self.group_get(item, "Can be in the Wild Cache at these wild sites (explore to find them):",
                                       name.replace("_", " ").title(), "Wild Caches at wild sites")
                elif name == "daily_chest":
                    self.add_get(item, f"Can be in the Daily Chest from daily contracts{amount}.", "the Daily Chest")
                elif name == "world_event":
                    self.add_get(item, f"Can be a world event reward{amount}.", "world events")

    def read_bestiary_drops(self):
        """Drops written on a bestiary page that no loot table file shows (coded drops)."""
        by_name = {}
        for key, v in self.lang.items():
            if key.startswith("item.kingdom_core."):
                by_name[v] = "kingdom_core:" + key.split(".", 2)[2]
        for entity, c in self.creatures.items():
            for drop in c.get("drops", []) or []:
                for name, item in by_name.items():
                    if drop == name or drop.startswith(name + " ") or drop.startswith(name + ","):
                        who = self.creature(entity)
                        if not any(who in row for row in self.get.get(item, [])):
                            where = f" Found: {c['where']}" if c.get("where") else ""
                            self.add_get(item, f"Drops from {who}.{where}", f"drops from {who.split(' (')[0]}")

    def read_rules(self):
        j = _load(self.repo / KC / "kingdom_settings" / "clan_npcs.json") or {}
        for e in j.get("expeditions", []):
            for item, count in (e.get("loot") or {}).items():
                self.group_get(item, "A clan's Guards bring it back from these expeditions (into the clan stock, which the "
                                     "Blacksmith can also use):", f"{e.get('name')} ({count} in {e.get('hours')} hours)")
        for item, price in (j.get("merchant_prices") or {}).items():
            self.add_use(item, f"A clan Merchant sells it from the clan stock for {price} clan coins each.")
        j = _load(self.repo / KC / "kingdom_settings" / "mining.json") or {}
        for item, price in (j.get("prices") or {}).items():
            self.add_use(item, f"The Jeweler in town buys it for {price} coins each.")
        src = self.repo / JAVA / "client" / "TwilightTooltips.java"
        if src.exists():
            text = src.read_text(encoding="utf-8")
            alloy = re.search(r'ALLOY\s*=\s*"([^"]*)"', text)
            for m in re.finditer(r'Map\.entry\("([a-z_]+)",\s*(.*?)\)[,)]', text, re.S):
                parts = re.findall(r'"([^"]*)"|\b(ALLOY)\b', m.group(2))
                tip = "".join((p[0] or (alloy.group(1) if alloy else "")) for p in parts).strip()
                if tip:
                    self.add_about(f"twilightforest:{m.group(1)}", "In-game tooltip: " + tip)

    def read_gems(self):
        j = _load(self.repo / KC / "kingdom_settings" / "mining.json") or {}
        prices, cut = j.get("gem_prices") or {}, j.get("cut_count", 3)
        order = [q for q in ("rough", "polished", "flawless", "royal") if q in prices]
        for key in self.lang:
            m = re.match(r"item\.kingdom_core\.(%s)_([a-z]+)$" % "|".join(order), key) if order else None
            if not m:
                continue
            q, gem = m.groups()
            item = f"kingdom_core:{q}_{gem}"
            self.add_about(item, f"A gem. Gem qualities from low to high: {', '.join(order)}.")
            self.add_use(item, f"The Jeweler in town buys it for {prices[q]} coins, and sets gems into gear sockets.")
            i = order.index(q)
            if i > 0:
                lower = f"kingdom_core:{order[i - 1]}_{gem}"
                self.add_get(item, f"The Jeweler in town cuts {cut} {self.n(lower)} into 1 {self.n(item)}, free.",
                             "cut by the Jeweler")
            if i + 1 < len(order):
                higher = f"kingdom_core:{order[i + 1]}_{gem}"
                self.add_use(item, f"{cut} of them cut into 1 {self.n(higher)} at the Jeweler (free).")

    # ------------------------------------------------------------ pages

    def build(self) -> list[dict]:
        self.read_basics()
        self.read_gear()
        self.read_tiers()
        self.read_station_recipes()
        self.read_crafting()
        self.read_shops()
        self.read_loot()
        self.read_bestiary_drops()
        self.read_rules()
        self.read_gems()
        self.flush_groups()
        tier_pages = self.tier_pages()
        ours = ["kingdom_core:" + k.split(".", 2)[2] for k in self.lang
                if k.startswith("item.kingdom_core.") and k.count(".") == 2]
        ids = list(dict.fromkeys(ours + sorted(set(self.get) | set(self.about))))
        out = []
        for item in ids:
            get, use, about = self.get.get(item, []), self.use.get(item, []), self.about.get(item, [])
            if not get and not about and not (item in ours and use):
                continue  # nothing true to say; a made-up page would be worse than none
            name = self.n(item)
            lines = [f"{name} (item)."] + about
            if item.startswith("minecraft:"):
                get = get + ["It is also a normal Minecraft item: mining, smelting, farming or crafting it the usual way works."]
            if get:
                lines.append(f"How to get {name}:")
                lines += [f"- {g}" for g in get]
                notes = []
                for ing in self.inputs.get(item, []):
                    src = self._sources(ing)
                    if src:
                        notes.append(f"- {self.n(ing)}: {src}")
                if notes:
                    lines.append(f"Where the ingredients for {name} come from:")
                    lines += notes
            else:
                lines.append(f"My notes don't say where {name} comes from.")
            if use:
                lines.append(f"What {name} is for:")
                lines += [f"- {u}" for u in use[:MAX_USES]]
                if len(use) > MAX_USES:
                    lines.append(f"- and {len(use) - MAX_USES} more recipes.")
            out.append({"id": "item/" + item.replace(":", "/"), "title": f"Item: {name}", "kind": "item",
                        "text": "\n".join(lines)})
        return out + tier_pages

    def tier_pages(self) -> list[dict]:
        """One page per gear tier: what it takes and how to get every piece, whatever your class."""
        out = []
        for n, t in sorted(self.tiers.items()):
            name = t.get("name", f"Tier {n}")
            sets = {}
            for item, g in self.gear_piece.items():
                if g["tier"] == n:
                    sets.setdefault(f"{g['class']} ({g['set']})", []).append(self.n(item))
            need = [f"level {t['level']}"]
            if t.get("boss_name"):
                need.append(f"{t['boss_name']} beaten (being in the party counts)")
            lines = [f"{name} is gear tier {n} of 10 on the gear ladder (armor and a weapon for every class).",
                     f"To use {name} gear you need {_join(need)}."]
            part = t.get("part")
            if n == 1:
                lines.append("How to get it: buy the pieces from the Blacksmith in town, or craft them.")
            else:
                prev = self.tiers.get(n - 1, {}).get("name", f"tier {n - 1}")
                lines.append(f"How to get it: the Blacksmith in town forges each {name} piece from your {prev} (tier {n - 1}) "
                             f"piece of the same slot" + (f" plus 1 {self.n(part)}" if part else "")
                             + " and one class material. The Gear tab in the ` menu (or the Blacksmith) lists your next "
                               "piece and what you still need for it.")
                if part and self._sources(part):
                    lines.append(f"Where {self.n(part)} comes from: {self._sources(part)}")
                    for i in self.inputs.get(part, []):
                        if self._sources(i):
                            lines.append(f"{self.n(part)} ingredient {self.n(i)}: {self._sources(i)}")
                extra = {}
                for item, g in self.gear_piece.items():
                    if g["tier"] == n:
                        for ing in self.inputs.get(item, [])[1:]:
                            if ing != part:
                                extra.setdefault(ing, g["class"])
                for ing, cls in extra.items():
                    if self._sources(ing):
                        lines.append(f"{cls} class material {self.n(ing)}: {self._sources(ing)}")
            lines.append(f"The tier {n} set of each class (helmet, chest, leggings, boots and a weapon):")
            for cls, pieces in sorted(sets.items()):
                lines.append(f"- {cls}, weapon: {pieces[-1]}")
            out.append({"id": f"geartier/{n}", "title": f"Gear tier {n}: {name}", "kind": "geartier", "text": "\n".join(lines)})
        return out

    def _sources(self, item: str) -> str:
        """Every way to get an ingredient, on one line."""
        rows = self.get.get(item, [])
        if not rows:
            return ""
        short = []
        if item.startswith("minecraft:"):
            rows = [r for r in rows if "Wild Cache" not in r and "Daily Chest" not in r and "world event" not in r] or rows
            rows = rows + ["the usual Minecraft way (mining, smelting, farming or crafting)"]
        for r in rows:
            r = re.sub(r" Found: .*$", "", r).rstrip(".")
            r = re.sub(r"\s*\(Gear tab.*$", "", r)
            r = re.sub(r" Talk to the Blacksmith \(or type /blacksmith\).*$", "", r).rstrip(".")
            short.append(r[0].lower() + r[1:] if not r.startswith(("A clan", "The ")) else r)
        short = [s if len(s) <= 260 else s[:260].rsplit(" ", 1)[0] + "..." for s in short]
        text = "; ".join(short[:3])
        return text + ("; and more" if len(short) > 3 else "") + "."


def item_chunks(repo: Path, lang: dict[str, str], names) -> list[dict]:
    return Items(repo, lang, names).build()
