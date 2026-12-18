"""Xela's brain for the Discord helper: find the right facts, ask the local model, tidy the answer.

No Discord code here (see bot.py), so it can be tested on its own:
    python3 tools/xela/xela.py "how do I get a mount"          # shows the facts it would use
    python3 tools/xela/xela.py --ask "how do I get a mount"    # also asks LM Studio

The model only sees the facts retrieved for the question and is told to say so when they don't cover it.
"""
from __future__ import annotations

import difflib
import hashlib
import json
import math
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path

# ---------------------------------------------------------------- retrieval

STOP = set("""a an the and or but if of to in on at for from by with about into over is are was were be been being
do does did done doing have has had i me my we our you your it its this that these those there here what which who
whom whose when where why how can could should would will shall may might must not no yes so than then too very
just also any some get got make let any all as up out off one ok okay pls please hey hi hello xela tell know
fast fastest quick quickly quickest best easy easiest way really actually""".split())

# Words players use -> words the game data uses. Both sides are stemmed the same way.
SYNONYMS = {
    "fly": ["flight", "mount"], "flying": ["flight", "mount"], "horse": ["mount"], "ride": ["mount"], "riding": ["mount"], "pet": ["companion", "mount"],
    "money": ["coins"], "gold": ["coins", "money"], "cash": ["coins", "money"], "coin": ["money"],
    "coins": ["money"], "earn": ["money", "bounty"], "rich": ["money"], "farm": ["money", "bounty"],
    "mount": ["mount", "stablemaster"], "mounts": ["mount", "stablemaster"],
    "teleport": ["travel", "tpa"], "tp": ["travel", "tpa"], "warp": ["travel"], "waypoint": ["travel"],
    "button": ["key"], "hotkey": ["key"], "keybind": ["key"], "bind": ["key"], "press": ["key"], "open": ["key"],
    "armour": ["armor"], "sword": ["weapon"], "bow": ["weapon"], "staff": ["weapon"], "wand": ["weapon"],
    "spell": ["skill"], "ability": ["skill"], "abilities": ["skill"], "talent": ["skill"],
    "job": ["class"], "classes": ["class"], "switch": ["class", "change"],
    "die": ["death"], "died": ["death"], "dying": ["death"], "lose": ["death", "loss"],
    "mission": ["quest", "bounty"], "task": ["quest", "bounty"], "daily": ["bounty", "contract"],
    "guild": ["clan"], "team": ["party", "clan"], "group": ["party"], "friends": ["party"],
    "castle": ["kingdom", "keep"], "base": ["kingdom", "home"], "build": ["blueprint", "kingdom"],
    "dungeon": ["gate", "dungeon"], "raid": ["dungeon", "gate"], "boss": ["boss", "dungeon"],
    "install": ["join", "installer"], "download": ["join", "installer"], "modpack": ["join", "installer"],
    "ip": ["address", "join"], "address": ["address", "join"], "connect": ["join"], "whitelist": ["join"],
    "level": ["level", "xp"], "lvl": ["level"], "exp": ["xp"], "experience": ["xp"],
    "ore": ["mining", "gem"], "mine": ["mining"], "gems": ["gem"],
    "food": ["hunger", "heal"], "hungry": ["hunger"], "heal": ["heal", "health"],
    "werewolf": ["curse", "werewolf"], "vampire": ["curse", "vampire"],
    "sell": ["sell", "trader"], "buy": ["shop", "price"], "shop": ["shop", "trader"],
    "bank": ["bank", "banker"], "interest": ["bank"],
    "town": ["hub"], "return": ["hub", "home"], "spawn": ["hub"], "home": ["hub", "sethome"], "lost": ["hub", "map"],
    "craft": ["forge", "blacksmith", "recipe"], "crafting": ["forge", "blacksmith", "recipe"], "recipe": ["forge", "blacksmith"],
    "drop": ["drops"], "loot": ["drops", "cache"], "upgrade": ["forge", "blacksmith", "tier"],
    "storage": ["vault", "pouch"], "chest": ["vault", "cache"], "inventory": ["pouch", "vault"],
}

ALWAYS = ("controls", "npcs", "menu")
NAMED = ("item", "geartier", "bestiary", "dungeons", "classes", "mounts", "companions", "gear", "modules", "quests")  # pages about one named thing


def stem(w: str) -> str:
    for suf in ("ings", "ing", "ies", "ers", "es", "ed", "s"):
        if len(w) > len(suf) + 2 and w.endswith(suf):
            return w[: -len(suf)] + ("y" if suf == "ies" else "")
    return w


def words(text: str) -> list[str]:
    return [w for w in re.findall(r"[a-z0-9]+", text.lower()) if w not in STOP]


def tokens(text: str, expand: bool = False) -> list[str]:
    out = []
    for w in words(text):
        out.append(stem(w))
        if expand:
            out += [stem(x) for x in SYNONYMS.get(w, [])]
    return out


@dataclass
class Chunk:
    id: str
    title: str
    kind: str
    text: str
    tf: dict = field(default_factory=dict)
    length: int = 0

    @property
    def name_tokens(self) -> list[str]:
        toks = self.__dict__.get("_name_tokens")
        if toks is None:
            toks = self.__dict__["_name_tokens"] = [stem(w) for w in re.findall(r"[a-z0-9]+", self.name) if w != "the"]
        return toks

    @property
    def name(self) -> str:
        """'Bestiary: Alpha Yeti (part 2)' -> 'alpha yeti'."""
        n = self.title.split(":", 1)[-1]
        return re.sub(r"\(part \d+\)", "", n).strip().lower()


class Index:
    """BM25 over the knowledge pack, titles weighted three times, plus a boost when a page's own name is asked about."""

    def __init__(self, chunks: list[dict]):
        self.chunks: list[Chunk] = []
        df: dict[str, int] = {}
        for c in chunks:
            ch = Chunk(c["id"], c["title"], c["kind"], c["text"])
            toks = tokens(c["text"]) + tokens(c["title"]) * 3
            for t in toks:
                ch.tf[t] = ch.tf.get(t, 0) + 1
            ch.length = len(toks)
            for t in ch.tf:
                df[t] = df.get(t, 0) + 1
            self.chunks.append(ch)
        n = max(1, len(self.chunks))
        self.vectors: list[tuple[Chunk, list[float]]] = []
        self.avg = sum(c.length for c in self.chunks) / n
        self.idf = {t: math.log(1 + (n - d + 0.5) / (d + 0.5)) for t, d in df.items()}

    @staticmethod
    def _named(c: Chunk, qtoks: list[str]) -> bool:
        """True when every word of the page's own name is in the question, small typos allowed
        ("lichbond silver", "exaniminate essence")."""
        name = c.name_tokens
        if not name or not any(len(t) > 3 for t in name):
            return False
        for t in name:
            if t in qtoks:
                continue
            if len(t) >= 6 and any(abs(len(q) - len(t)) <= 2 and q[0] == t[0]
                                   and difflib.SequenceMatcher(None, q, t).ratio() >= 0.8 for q in qtoks):
                continue
            return False
        return True

    @classmethod
    def load(cls, path: Path) -> "Index":
        return cls(json.loads(path.read_text(encoding="utf-8")))

    def _bm25(self, question: str) -> list[tuple[float, Chunk]]:
        qset = set(tokens(question, expand=True))
        if qset & {"party", "clan", "dungeon", "kingdom", "fight"}:
            qset -= {"installer"}  # "join a party" is not "join the server"
        lowered = " " + " ".join(re.findall(r"[a-z0-9']+", question.lower())) + " "
        qtoks = [stem(w) for w in re.findall(r"[a-z0-9]+", question.lower())]
        tier_asked = re.search(r"\b(?:tier|t)\s?(\d{1,2})\b", question.lower())
        scored = []
        for c in self.chunks:
            s = 0.0
            for t in qset:
                f = c.tf.get(t)
                if f:
                    s += self.idf[t] * f * 2.2 / (f + 1.2 * (0.25 + 0.75 * c.length / self.avg))
            name = c.name
            if len(name) > 3 and (f" {name} " in lowered or f" {name}s " in lowered):
                s += 8.0
            elif c.kind in NAMED and self._named(c, qtoks):
                s += 6.0
            elif c.kind in ("bestiary", "dungeons") and s > 0:
                # "the lich", "the countess": the one telling word of a creature's name is enough
                rare = max((t for t in c.name_tokens if len(t) > 3), key=lambda t: self.idf.get(t, 0), default=None)
                if rare and rare in qtoks:
                    s += 4.0
            if c.kind == "geartier" and tier_asked and c.id == f"geartier/{tier_asked.group(1)}":
                s += 20.0
            if c.kind in ("item", "geartier") and s > 0 and self._named(c, qtoks):
                # the page that is all about the thing asked for goes first; longer names win ("Lichbound Staff"
                # over "Lichbound Silver" when the staff is named)
                s += 6.0 + 3.0 * len(c.name_tokens)
            if s > 0:
                scored.append((s, c))
        scored.sort(key=lambda x: -x[0])
        return scored

    def search(self, question: str, k: int = 8, budget: int = 11000, qvec: list[float] | None = None) -> list[Chunk]:
        """Best pages for a question. Word match (BM25) always; when the pages have meaning vectors
        (see Embedder) and qvec is given, the two rankings are blended so a question still finds its page
        when the player's words differ from the game's."""
        scored = self._bm25(question)
        # The key list and the town NPC list are short and answer half of all "how do I" questions, so they
        # always come along (after the best matches, so the best page stays fact [1]).
        always = [c for c in self.chunks if c.id in ALWAYS]
        top = scored[0][0] if scored else 0
        ranked = [c for s, c in scored if s >= top * 0.3]
        if qvec and self.vectors:
            sem = sorted(((dot(qvec, v), c) for c, v in self.vectors), key=lambda x: -x[0])[:20]
            fused: dict[str, float] = {}
            by_id = {}
            for rank, c in enumerate(ranked[:20]):
                fused[c.id] = fused.get(c.id, 0) + 1.0 / (20 + rank)
                by_id[c.id] = c
            for rank, (sim, c) in enumerate(sem):
                if sim < 0.45:
                    break
                fused[c.id] = fused.get(c.id, 0) + 1.0 / (20 + rank)
                by_id[c.id] = c
            ranked = [by_id[i] for i in sorted(fused, key=lambda i: -fused[i])]
        # No more than two pages with the same name up front (five classes each have a "Gear set: Lichbound"):
        # the rest wait behind the other candidates, so one name can't crowd out the page that answers.
        seen: dict[str, int] = {}
        front, back = [], []
        for c in ranked:
            seen[c.name] = seen.get(c.name, 0) + 1
            (front if seen[c.name] <= 2 else back).append(c)
        ranked = front + back
        picked, used = [], 0
        for c in ranked:
            if len(picked) >= k:
                break
            if c in picked or c.id in ALWAYS:
                continue
            if used + len(c.text) > budget and picked:
                continue
            picked.append(c)
            used += len(c.text)
        return picked + [c for c in always if c not in picked]


def dot(a: list[float], b: list[float]) -> float:
    return sum(x * y for x, y in zip(a, b))


class Embedder:
    """Meaning vectors from LM Studio's embedding model (nomic-embed), cached on disk by text.
    Optional: without it (model missing, LM Studio down, CI) search is word match only."""

    def __init__(self, lm_url: str, cache: Path | None):
        self.url = lm_url
        self.cache_path = cache
        self.cache: dict[str, list[float]] = {}
        self.model = None
        if cache and cache.exists():
            try:
                self.cache = json.loads(cache.read_text(encoding="utf-8"))
            except (OSError, ValueError):
                self.cache = {}

    def _post(self, path: str, body: dict | None, timeout: int):
        req = urllib.request.Request(self.url + path, method="POST" if body is not None else "GET",
                                     data=json.dumps(body).encode() if body is not None else None,
                                     headers={"Content-Type": "application/json"})
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.loads(r.read().decode())

    def _model(self) -> str | None:
        if self.model is None:
            try:
                data = self._post("/api/v0/models", None, 10).get("data", [])
                self.model = next((m["id"] for m in data if m.get("type") == "embeddings"), "")
            except (urllib.error.URLError, OSError, ValueError, KeyError):
                return None
        return self.model or None

    def _embed(self, texts: list[str], timeout: int) -> list[list[float]] | None:
        model = self._model()
        if not model:
            return None
        try:
            r = self._post("/v1/embeddings", {"model": model, "input": texts}, timeout)
            out = []
            for d in sorted(r["data"], key=lambda d: d["index"]):
                v = d["embedding"]
                n = math.sqrt(sum(x * x for x in v)) or 1.0
                out.append([round(x / n, 4) for x in v])
            return out
        except (urllib.error.URLError, OSError, ValueError, KeyError, TypeError) as e:
            print(f"xela: embeddings unavailable: {e}", file=sys.stderr)
            return None

    def query(self, question: str) -> list[float] | None:
        v = self._embed(["search_query: " + question], 20)
        return v[0] if v else None

    def attach(self, index: "Index") -> int:
        """Give every page its vector (new or changed pages are embedded, the rest come from the cache)."""
        key = lambda c: hashlib.sha1((c.title + "\n" + c.text).encode()).hexdigest()
        todo = [c for c in index.chunks if key(c) not in self.cache]
        for i in range(0, len(todo), 16):
            batch = todo[i:i + 16]
            vecs = self._embed(["search_document: " + c.title + "\n" + c.text[:1500] for c in batch], 180)
            if vecs is None:
                break
            for c, v in zip(batch, vecs):
                self.cache[key(c)] = v
        keep = {key(c) for c in index.chunks}
        self.cache = {k: v for k, v in self.cache.items() if k in keep}
        index.vectors = [(c, self.cache[key(c)]) for c in index.chunks if key(c) in self.cache]
        if self.cache_path and todo:
            try:
                self.cache_path.write_text(json.dumps(self.cache), encoding="utf-8")
            except OSError:
                pass
        return len(index.vectors)


# ---------------------------------------------------------------- the model

SYSTEM = """You are Xela, the friendly helper of Kingdom Core, a fantasy RPG Minecraft server for a small group of friends.
Players ask you how the game works, in Discord or in the game chat.

How to answer:
- Use ONLY the FACTS below. They are the game's own data: guide pages, rules, in-game screens with their real button names, and the messages the game shows.
- Give a complete, useful answer: say exactly what to do, step by step, naming the real key, NPC, screen, button or command from the FACTS. Add the numbers that matter (cost, level, cooldown, limit) when the FACTS have them, and one helpful extra tip if the FACTS give one.
- Prefer the easy way first (a key or a menu button), then the chat command if there is one.
- A fact titled "Item: X" or "Gear tier N: X" is the whole page about X. When the question is about X, answer from that page: say every way to get it that the page lists (who makes or sells it and what it takes, or what drops it and where), and where the ingredients come from. Never say an NPC has, sells or makes something unless a fact says exactly that.
- Keys, commands and numbers: copy them exactly. "death loss percent: 10%" means 10 percent. In screen pages "…" stands for a value that changes (a name or a number); never print "…". Times given in ticks: 20 ticks = 1 second, so say seconds.
- A key only does what the "Controls and hotkeys" fact says it does. If another fact names a different key for the same thing, the Controls fact wins. Only mention a command if it is written in the FACTS, with exactly the words after it that the FACTS show.
- The Kingdom menu only has the tabs listed in "The Kingdom menu" fact. Never name a tab or menu screen that is not in that list; if a thing has no tab, give its NPC, key or command instead.
- Do not add conditions, requirements, distances, times or "what happens if" that the FACTS do not state. If you are not sure who does what to whom, leave that detail out.
- If the FACTS only cover part of the question, answer that part and say what you don't know. If they don't cover it at all, say "I'm not sure, that isn't in my notes yet." and point to the closest thing in game (the ` menu, the guide on H, or the NPC who handles it). Never invent keys, commands, numbers, places or items.
- Speak as Xela ("I"), to the player ("you"). Plain, friendly words. No headings, no filler about Draft numbers.
- Length: 2 to 6 short sentences, or up to 6 short bullets for steps.
- After each fact you use, put its number in brackets, like [2].
- Talk about the game only. For anything else, say you only know about Kingdom Core."""


@dataclass
class Settings:
    lm_url: str = "http://127.0.0.1:1234"
    model: str = "qwen3.5-9b"              # helper model for when big Xela is off (server running): accurate,
                                           # about 14 s an answer, partly on the GPU
    fallback_model: str = "qwen3.5-4b"     # used if the helper model can't load: about 4 s, slips on keys more
    context: int = 12288
    ttl_seconds: int = 900                 # LM Studio unloads the small model after this long unused
    prefer_loaded: bool = True             # if big Xela is loaded already, use her
    lms: str = ""                          # path to the lms CLI; found automatically
    gpu_lock: str = "~/imagegen/gpu.lock"  # shared with kc-img so art and answers don't fight over the GPU
    timeout: int = 180
    max_tokens: int = 700
    game_port: int = 25588                 # /ask in game: the mod sends questions to 127.0.0.1:<this> (0 = off)
    verify: bool = True                    # second quick pass that checks keys and commands in the draft

    @classmethod
    def load(cls, path: Path | None) -> "Settings":
        s = cls()
        if path and path.exists():
            for k, v in json.loads(path.read_text(encoding="utf-8")).items():
                if hasattr(s, k) and not k.startswith("_"):
                    setattr(s, k, v)
        return s


class ModelError(Exception):
    pass


class LMStudio:
    def __init__(self, s: Settings):
        self.s = s
        self.lms = s.lms or shutil.which("lms") or str(Path("~/.lmstudio/bin/lms").expanduser())

    def _http(self, method: str, path: str, body: dict | None = None, timeout: int = 15):
        req = urllib.request.Request(self.s.lm_url + path, method=method,
                                     data=json.dumps(body).encode() if body is not None else None,
                                     headers={"Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return json.loads(r.read().decode())
        except urllib.error.HTTPError as e:
            raise ModelError(f"LM Studio said HTTP {e.code}: {e.read()[:300]!r}") from e
        except (urllib.error.URLError, OSError, ValueError) as e:
            raise ModelError(f"LM Studio not reachable: {e}") from e

    def loaded(self) -> list[dict]:
        data = self._http("GET", "/api/v0/models").get("data", [])
        return [m for m in data if m.get("state") == "loaded" and m.get("type") in ("llm", "vlm")]

    def pick(self) -> str:
        """The model to answer with: big Xela if she's on, else the helper model (loaded on demand),
        else the smaller fallback."""
        live = self.loaded()
        ids = [m["id"] for m in live]
        for own in (self.s.model, self.s.fallback_model):
            if own in ids:
                return own
        if self.s.prefer_loaded and ids:
            return ids[0]
        try:
            self._load(self.s.model, full_gpu=False)
            return self.s.model
        except ModelError as e:
            if not self.s.fallback_model or self.s.fallback_model == self.s.model:
                raise
            print(f"xela: {e}; using {self.s.fallback_model}", file=sys.stderr)
        self._load(self.s.fallback_model, full_gpu=True)
        return self.s.fallback_model

    def _load(self, model: str, full_gpu: bool):
        if not Path(self.lms).exists():
            return  # LM Studio loads it on first use (just-in-time) with its own defaults
        # The 9b is bigger than the card: LM Studio decides how much goes on the GPU. The 4b fits whole.
        cmd = [self.lms, "load", model, "--identifier", model, "--context-length", str(self.s.context),
               "--ttl", str(self.s.ttl_seconds), "-y"] + (["--gpu", "max"] if full_gpu else [])
        try:
            r = subprocess.run(cmd, capture_output=True, text=True, timeout=240)
        except subprocess.TimeoutExpired as e:
            raise ModelError(f"loading {model} took too long") from e
        if r.returncode != 0:
            raise ModelError(f"couldn't load {model}: {(r.stderr or r.stdout)[-300:]}")

    def chat(self, model: str, messages: list[dict]) -> str:
        body = {"model": model, "messages": messages, "temperature": 0.2, "max_tokens": self.s.max_tokens,
                "ttl": self.s.ttl_seconds, "stream": False,
                # Qwen 3.5 is a thinking model: left on, it spends the whole budget thinking and says nothing.
                # gpt-oss (big Xela) can't turn it off, so she thinks briefly instead.
                "reasoning_effort": "none" if model in (self.s.model, self.s.fallback_model) else "low"}
        r = self._http("POST", "/v1/chat/completions", body, timeout=self.s.timeout)
        try:
            text = r["choices"][0]["message"].get("content") or ""
        except (KeyError, IndexError, TypeError) as e:
            raise ModelError(f"odd reply from LM Studio: {str(r)[:300]}") from e
        return clean(text)


def clean(text: str) -> str:
    text = re.sub(r"<think>.*?</think>", "", text, flags=re.S)
    text = re.sub(r"^.*?</think>", "", text, flags=re.S)  # template that opened the think block itself
    text = re.sub(r"<\|[^|>]*\|>", "", text)
    text = re.sub(r"^#+\s*", "", text, flags=re.M)
    text = re.sub(r"@(everyone|here)", "@\u200b\\1", text)
    return text.strip()


def facts_block(chunks: list[Chunk], status: str) -> str:
    parts = [f"[{i + 1}] {c.title}\n{c.text}" for i, c in enumerate(chunks)]
    if status:
        parts.append(f"[{len(chunks) + 1}] Server status right now\n{status}")
    return "FACTS:\n\n" + "\n\n".join(parts)


@dataclass
class Answer:
    text: str
    sources: list[str]
    model: str = ""
    ok: bool = True


CITE = re.compile(r"\s?\[(\d+(?:\s*,\s*\d+)*)\]")


def finish(raw: str, chunks: list[Chunk], status: str) -> tuple[str, list[str]]:
    """Strip [n] markers from the text and turn them into a short source list."""
    titles = [c.title for c in chunks] + (["Server status"] if status else [])
    cited: list[str] = []
    for m in CITE.finditer(raw):
        for n in m.group(1).split(","):
            i = int(n) - 1
            if 0 <= i < len(titles) and titles[i] not in cited:
                cited.append(titles[i])
    text = CITE.sub("", raw).strip()
    if refused(text):
        return text, []
    if not cited and chunks:
        cited = [chunks[0].title]
    return text, [re.sub(r"\s*\(part \d+\)", "", t) for t in cited][:3]


def refused(text: str) -> bool:
    t = text.lower()
    return any(p in t for p in ("not sure", "only know about", "isn't in my notes", "not in my notes"))


def fallback(chunks: list[Chunk], why: str) -> Answer:
    """When the model can't run: show the best matching page so the player still gets something real."""
    if not chunks:
        return Answer("I can't think right now and I have nothing on that in my notes. Try the ` menu or the guide (H) in game.",
                      [], ok=False)
    c = chunks[0]
    body = c.text if len(c.text) < 700 else c.text[:700].rsplit("\n", 1)[0] + "\n..."
    return Answer(f"My thinking engine is resting right now ({why}), so here is the page that matches best:\n"
                  f"**{c.title}**\n```\n{body}\n```", [c.title], ok=False)


class Xela:
    def __init__(self, index: Index, settings: Settings, embedder: Embedder | None = None):
        self.index = index
        self.s = settings
        self.lm = LMStudio(settings)
        self.embedder = embedder

    def answer(self, question: str, status: str = "", history: list[tuple[str, str]] | None = None) -> Answer:
        question = question.strip()[:400]
        lookup = question if not history else history[-1][0] + " " + question
        qvec = self.embedder.query(lookup) if self.embedder and self.index.vectors else None
        chunks = self.index.search(lookup, qvec=qvec)
        messages = [{"role": "system", "content": SYSTEM + "\n\n" + facts_block(chunks, status)}]
        for q, a in (history or [])[-2:]:
            messages += [{"role": "user", "content": q}, {"role": "assistant", "content": a}]
        messages.append({"role": "user", "content": question})
        t = time.time()
        with gpu_lock(self.s.gpu_lock, wait=90):
            raw = model = None
            for attempt in (1, 2):
                # The game server's start script unloads every model, which can cut an answer short:
                # one more try loads the helper model again.
                try:
                    model = self.lm.pick()
                    raw = self.lm.chat(model, messages)
                    break
                except ModelError as e:
                    print(f"xela: model error (try {attempt}): {e}", file=sys.stderr)
                    if attempt == 2:
                        return fallback(chunks, "the AI is busy or off")
                    time.sleep(3)
            if raw and self.s.verify and model == self.s.fallback_model and KEYISH.search(raw):
                try:
                    raw = self.lm.chat(model, self._check(raw, chunks)) or raw
                except ModelError as e:
                    print(f"xela: check pass failed: {e}", file=sys.stderr)
        if not raw:
            return fallback(chunks, "the AI gave an empty answer")
        raw = drop_unknown_commands(raw, self.index)
        raw = drop_unknown_tabs(raw, self.index)
        text, sources = finish(raw, chunks, status)
        print(f"xela: answered with {model} in {time.time() - t:.1f}s", file=sys.stderr)
        return Answer(text[:1800], sources, model)


    def _check(self, draft: str, chunks: list[Chunk]) -> list[dict]:
        """A second, narrow job for the small model: compare the keys and commands in its draft with the lists."""
        lists = "\n\n".join(f"{c.title}\n{c.text}" for c in self.index.chunks
                             if c.id in ("controls", "menu") or c.id.startswith("commands"))[:9000]
        return [{"role": "system", "content":
                 "You are a careful proofreader for a game helper. Below are the game's REAL keys and chat commands, "
                 "then a DRAFT answer. Check every key and every /command in the draft against the lists. "
                 "If the draft gives a key for an action and the list gives a different key for that action, use the "
                 "list's key. If a key or command is not in the lists, remove that part. Change nothing else: keep "
                 "the wording, the facts and the [number] marks. Reply with the corrected answer only.\n\n" + lists},
                {"role": "user", "content": "DRAFT:\n" + draft}]


KEYISH = re.compile(r"\b(press|key|hold|tap|Alt|Ctrl)\b|/[a-z]{3,}", re.I)
CMD = re.compile(r"(?<![\w/<])/([a-z][a-z_]{2,})\b")
DISCORD_COMMANDS = {"ask", "join", "online"}


def drop_unknown_commands(text: str, index: Index) -> str:
    """Remove sentences or bullets that name a chat command the game doesn't have (a small model's favourite slip).
    Known commands: everything written anywhere in the notes. Does nothing without the live command list."""
    if not any(c.id.startswith("commands") for c in index.chunks):
        return text
    known = getattr(index, "_commands", None)
    if known is None:
        known = set(DISCORD_COMMANDS)
        for c in index.chunks:
            known.update(CMD.findall(c.text))
        index._commands = known
    out = []
    for line in text.split("\n"):
        parts = re.split(r"(?<=[.!?])\s+", line)
        kept = [p for p in parts if all(m in known for m in CMD.findall(p))]
        if kept or not line.strip():
            out.append(" ".join(kept))
    cleaned = "\n".join(out).strip()
    return cleaned or text


TAB_SAID = re.compile(r'(?:\bthe\s+|\ba\s+)?[*"“]*([A-Z][A-Za-z]+(?: [a-z]+)?)[*"”]*\s+tab\b')


def drop_unknown_tabs(text: str, index: Index) -> str:
    """Remove sentences that send the player to a Kingdom menu tab that doesn't exist (e.g. a "Mining tab").
    Real tabs come from the menu page; a name counts when it is one of them."""
    menu = next((c for c in index.chunks if c.id == "menu"), None)
    if not menu:
        return text
    tabs = {m.strip().lower() for m in re.findall(r"^- ([^(\n]+)", menu.text, re.M)}
    for groups in re.findall(r"^Tab groups: (.+)$", menu.text, re.M):  # "the Character tab" is real too
        tabs.update(g.strip().lower() for g in groups.split(","))
    if not tabs:
        return text
    out = []
    for line in text.split("\n"):
        parts = re.split(r"(?<=[.!?])\s+", line)
        kept = [p for p in parts if all(m.lower() in tabs or m.lower().split()[0] in tabs for m in TAB_SAID.findall(p))]
        if kept or not line.strip():
            out.append(" ".join(kept))
    cleaned = "\n".join(out).strip()
    return cleaned or text


class gpu_lock:
    """flock on kc-img's lock file while the small model loads and thinks, so an art run and an answer take turns.
    Gives up waiting after `wait` seconds and goes ahead anyway (a slow answer beats none)."""

    def __init__(self, path: str, wait: int):
        self.path = Path(path).expanduser() if path else None
        self.wait = wait
        self.f = None

    def __enter__(self):
        if not self.path or not self.path.parent.exists():
            return self
        try:
            import fcntl
        except ImportError:
            return self
        self.f = open(self.path, "a")
        end = time.time() + self.wait
        while True:
            try:
                fcntl.flock(self.f, fcntl.LOCK_EX | fcntl.LOCK_NB)
                return self
            except OSError:
                if time.time() > end:
                    self.f.close()
                    self.f = None
                    return self
                time.sleep(1)

    def __exit__(self, *exc):
        if self.f:
            self.f.close()  # closing releases the flock
        return False


def main() -> int:
    import argparse
    ap = argparse.ArgumentParser()
    ap.add_argument("question")
    ap.add_argument("--kb", default=None)
    ap.add_argument("--ask", action="store_true", help="also ask LM Studio")
    ap.add_argument("--config", default=None)
    ap.add_argument("--embed", action="store_true", help="use LM Studio's embedding model for the lookup too")
    ap.add_argument("--embed-cache", default="~/.cache/xela-embed.json")
    a = ap.parse_args()
    if a.kb:
        idx = Index.load(Path(a.kb))
    else:
        sys.path.insert(0, str(Path(__file__).parent))
        import build_kb
        idx = Index(build_kb.build(Path(__file__).resolve().parents[2]))
    settings = Settings.load(Path(a.config) if a.config else None)
    emb = None
    if a.ask or a.embed:
        emb = Embedder(settings.lm_url, Path(a.embed_cache).expanduser() if a.embed_cache else None)
        print(f"({emb.attach(idx)} of {len(idx.chunks)} pages have meaning vectors)")
    qvec = emb.query(a.question) if emb and idx.vectors else None
    for c in idx.search(a.question, qvec=qvec):
        print(f"- {c.title}")
    if a.ask:
        ans = Xela(idx, settings, emb).answer(a.question)
        print("\n" + ans.text + "\n")
        if ans.sources:
            print("Sources: " + ", ".join(ans.sources))
        print(f"Model: {ans.model or 'none (fallback)'}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
