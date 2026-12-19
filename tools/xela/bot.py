#!/usr/bin/env python3
"""Xela in Discord: players ask how Kingdom Core works and get a short answer from the game's own data.

Ask with /ask, "!ask <question>", by @mentioning the bot, or by replying to one of Xela's answers (follow-up).
In a DM with the bot, any message is a question. In game, /ask <question> reaches her too: the mod sends the
question to a small web address on this machine only (127.0.0.1, Settings.game_port) and shows her answer in chat.

Runs on xelabrain as its own service (server/xelabrain/xela-helper.service), so it answers whether the Minecraft
server is up or not. Uses the same bot token as the mod's Discord link (config/kingdom_core-discord.json).
The mod keeps /ask in the server's command list (DiscordGateway.COMMANDS); this program answers it.

Settings (all optional) in ~/kingdom-core-server/config/xela-helper.json, see xela.Settings and README.md.
"""
from __future__ import annotations

import asyncio
import hashlib
import json
import logging
import os
import re
import subprocess
import sys
import time
from collections import OrderedDict
from pathlib import Path

import discord
from aiohttp import web
from discord import app_commands

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import build_kb  # noqa: E402
from xela import Answer, Embedder, Index, Settings, Xela  # noqa: E402

REPO = HERE.parents[1]
SERVER_DIR = Path(os.environ.get("KC_SERVER_DIR", "~/kingdom-core-server")).expanduser()
DISCORD_CONFIG = SERVER_DIR / "config" / "kingdom_core-discord.json"
XELA_CONFIG = SERVER_DIR / "config" / "xela-helper.json"
COMMANDS_FILE = SERVER_DIR / "config" / "kingdom_core-player-commands.txt"

ASK = {"name": "ask", "description": "Ask Xela how something in Kingdom Core works", "type": 1,
       "options": [{"type": 3, "name": "question", "description": "What do you want to know?", "required": True,
                    "max_length": 300}]}
PREFIX = re.compile(r"^\s*!(ask|xela)\b[\s,:]*", re.I)
COOLDOWN_SECONDS = 8
MAX_WAITING = 4
GAME_STATUS = ("This player is asking from inside the game, so the Minecraft server is ONLINE and they are already "
               "playing. They can ask you again any time with /ask in the game chat.")

log = logging.getLogger("xela")


def server_status() -> str:
    try:
        up = subprocess.run(["tmux", "has-session", "-t", "kingdom"], capture_output=True, timeout=5).returncode == 0
    except (OSError, subprocess.SubprocessError):
        return ""
    if up:
        return "The Minecraft server is ONLINE right now. Address: cried-welch.tun.ply.gg"
    return ("The Minecraft server is OFFLINE right now. Someone the owner allowed can type !start in the Discord "
            "channel to start it (takes a minute or two); !status shows if it is up.")


def code_hash() -> str:
    h = hashlib.sha256()
    for f in sorted(HERE.glob("*.py")):
        h.update(f.read_bytes())
    return h.hexdigest()


class Knowledge:
    """The index, rebuilt when the repo moves to a new commit or the server writes a new command list."""

    def __init__(self, settings: Settings):
        self.stamp = None
        self.index: Index | None = None
        self.embedder = Embedder(settings.lm_url, SERVER_DIR / "xela-embed-cache.json")

    def _stamp(self):
        try:
            head = subprocess.run(["git", "-C", str(REPO), "rev-parse", "HEAD"], capture_output=True, text=True,
                                  timeout=10).stdout.strip()
        except (OSError, subprocess.SubprocessError):
            head = ""
        cmd = COMMANDS_FILE.stat().st_mtime if COMMANDS_FILE.exists() else 0
        guide = (REPO / build_kb.GUIDE).stat().st_mtime if (REPO / build_kb.GUIDE).exists() else 0
        return head, cmd, guide

    def refresh(self) -> bool:
        s = self._stamp()
        if s == self.stamp and self.index is not None:
            return False
        chunks = build_kb.build(REPO, COMMANDS_FILE)
        index = Index(chunks)
        try:
            n = self.embedder.attach(index)
        except Exception:
            log.exception("meaning vectors failed; word match only")
            n = 0
        self.index = index
        self.stamp = s
        log.info("knowledge pack: %d pages, %d with meaning vectors (repo %s)", len(chunks), n, (s[0] or "?")[:7])
        return True


class XelaBot(discord.Client):
    def __init__(self, settings: Settings, content_intent: bool):
        intents = discord.Intents.none()
        intents.guilds = True
        intents.guild_messages = True
        intents.dm_messages = True
        intents.message_content = content_intent
        super().__init__(intents=intents, allowed_mentions=discord.AllowedMentions.none())
        self.settings = settings
        self.tree = app_commands.CommandTree(self)
        self.kb = Knowledge(settings)
        self.kb.refresh()
        self.code = code_hash()
        self.busy = asyncio.Semaphore(1)
        self.waiting = 0
        self.last_ask: dict[int, float] = {}
        self.history: OrderedDict[int, tuple[str, str]] = OrderedDict()  # Xela's message id -> (question, answer)

        @self.tree.command(name=ASK["name"], description=ASK["description"])
        @app_commands.describe(question="What do you want to know?")
        async def ask(interaction: discord.Interaction, question: app_commands.Range[str, 1, 300]):
            wait = self._cooldown(interaction.user.id)
            if wait:
                await interaction.response.send_message(f"One moment, ask again in {wait}s.", ephemeral=True)
                return
            await interaction.response.defer(thinking=True)
            text, _ = await self._answer(question, interaction.user.display_name)
            msg = await interaction.followup.send(f"> {_quote(question)}\n{text}", wait=True)
            self._remember(msg.id, question, text)

    # ------------------------------------------------------------ lifecycle

    async def setup_hook(self):
        self.loop.create_task(self._watch())
        await self._listen_for_game()

    async def _listen_for_game(self):
        """/ask typed in game: the mod posts {"player", "question"} here and shows the answer in chat."""
        port = int(self.settings.game_port or 0)
        if port <= 0:
            log.info("in-game /ask is off (game_port 0)")
            return
        app = web.Application(client_max_size=16 * 1024)
        app.router.add_post("/ask", self._game_ask)
        runner = web.AppRunner(app, access_log=None)
        try:
            await runner.setup()
            await web.TCPSite(runner, "127.0.0.1", port).start()  # this machine only, never the network
        except OSError as e:
            log.warning("in-game /ask is off: can't listen on 127.0.0.1:%d (%s)", port, e)
            return
        self.game_runner = runner
        log.info("in-game /ask listening on 127.0.0.1:%d", port)

    async def _game_ask(self, request: web.Request) -> web.Response:
        try:
            body = await request.json()
            question = re.sub(r"\s+", " ", str(body.get("question") or "")).strip()[:300]
            who = str(body.get("player") or "a player")[:32]
        except (ValueError, AttributeError):
            return web.json_response({"error": "send JSON with a question"}, status=400)
        if not question:
            return web.json_response({"error": "no question"}, status=400)
        text, ans = await self._answer(question, who + " (in game)", status=GAME_STATUS)
        if ans is None:  # too many questions at once, or something broke: text says which
            return web.json_response({"text": text, "sources": [], "ok": False})
        return web.json_response({"text": ans.text, "sources": ans.sources, "ok": ans.ok})

    async def close(self):
        runner = getattr(self, "game_runner", None)
        if runner is not None:
            self.game_runner = None
            await runner.cleanup()
        await super().close()

    async def on_ready(self):
        log.info("Xela online as %s in %d server(s)", self.user, len(self.guilds))
        app = await self.application_info()
        for g in self.guilds:
            try:
                # Upsert only /ask. Never tree.sync(): that would replace (delete) the mod's /join and /online.
                await self.http.upsert_guild_command(app.id, g.id, ASK)
            except discord.HTTPException as e:
                log.warning("couldn't add /ask in %s (%s). Re-invite the bot with the applications.commands scope.",
                            g.name, e)

    async def _watch(self):
        """Every 2 minutes: rebuild the knowledge pack after an update; restart if Xela's own code changed."""
        while not self.is_closed():
            await asyncio.sleep(120)
            try:
                rebuilt = await asyncio.to_thread(self.kb.refresh)
                idx = self.kb.index
                if not rebuilt and idx is not None and len(idx.vectors) < len(idx.chunks):
                    # LM Studio wasn't ready when the pack was built: fill in the missing vectors now
                    await asyncio.to_thread(self.kb.embedder.attach, idx)
            except Exception:
                log.exception("knowledge pack rebuild failed; keeping the old one")
            if code_hash() != self.code:
                log.info("Xela's code changed; restarting to load it")
                await self.close()
                return

    # ------------------------------------------------------------ messages

    async def on_message(self, message: discord.Message):
        if message.author.bot or self.user is None:
            return
        content = message.content or ""
        history = None
        dm = message.guild is None
        if (m := PREFIX.match(content)):
            question = content[m.end():]
        elif self.user in message.mentions:
            question = re.sub(rf"<@!?{self.user.id}>", "", content)
        elif message.reference and message.reference.message_id in self.history:
            question = content
            history = [self.history[message.reference.message_id]]
        elif dm:
            question = content
        else:
            return
        question = re.sub(r"<@[!&]?\d+>", "", question).strip()
        if not question:
            await message.reply("Ask me anything about Kingdom Core, like `!ask how do I get a mount?`")
            return
        if message.reference and history is None and message.reference.message_id in self.history:
            history = [self.history[message.reference.message_id]]
        wait = self._cooldown(message.author.id)
        if wait:
            await message.add_reaction("⏳")
            return
        async with message.channel.typing():
            text, _ = await self._answer(question, message.author.display_name, history)
        sent = await message.reply(text, mention_author=False)
        self._remember(sent.id, question, text)

    # ------------------------------------------------------------ answering

    def _cooldown(self, user_id: int) -> int:
        now = time.time()
        left = COOLDOWN_SECONDS - (now - self.last_ask.get(user_id, 0))
        if left > 0:
            return int(left) + 1
        self.last_ask[user_id] = now
        return 0

    async def _answer(self, question: str, who: str, history=None, status: str | None = None) -> tuple[str, Answer | None]:
        if self.waiting >= MAX_WAITING:
            return "Lots of questions at once! Give me a minute and ask again.", None
        self.waiting += 1
        try:
            async with self.busy:
                xela = Xela(self.kb.index, self.settings, self.kb.embedder)
                ans = await asyncio.to_thread(xela.answer, question, status or server_status(), history)
        except Exception:
            log.exception("answer failed")
            return "Something went wrong on my side. Try again in a moment.", None
        finally:
            self.waiting -= 1
        log.info("Q from %s: %r -> %d chars (%s)", who, question[:120], len(ans.text), ans.model or "fallback")
        footer = f"\n-# From: {' · '.join(ans.sources)}" if ans.sources else ""
        return (ans.text + footer)[:1990], ans

    def _remember(self, msg_id: int, question: str, text: str):
        self.history[msg_id] = (question, re.sub(r"\n-# From:.*$", "", text))
        while len(self.history) > 300:
            self.history.popitem(last=False)


def _quote(q: str) -> str:
    return q.replace("\n", " ")[:300]


def main() -> int:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
    logging.getLogger("discord").setLevel(logging.WARNING)
    try:
        cfg = json.loads(DISCORD_CONFIG.read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        log.error("can't read %s: %s", DISCORD_CONFIG, e)
        time.sleep(300)  # let systemd retry later instead of spinning
        return 1
    token = (cfg.get("botToken") or "").strip()
    if not token:
        log.error("no botToken in %s; Xela stays off", DISCORD_CONFIG)
        time.sleep(300)
        return 1
    settings = Settings.load(XELA_CONFIG)
    try:
        XelaBot(settings, content_intent=True).run(token, log_handler=None)
    except discord.PrivilegedIntentsRequired:
        log.warning("Message Content intent is off in the Discord developer portal: !ask won't work, "
                    "but /ask, @mentions and DMs will. Turn it on under Bot > Privileged Gateway Intents.")
        XelaBot(settings, content_intent=False).run(token, log_handler=None)
    except discord.LoginFailure:
        log.error("the bot token was refused")
        time.sleep(300)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
