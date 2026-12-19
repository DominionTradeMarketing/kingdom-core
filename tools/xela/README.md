# Xela, the Discord helper

Players ask how Kingdom Core works and Xela answers in a few lines, from the game's own data.

- **Ask:** `/ask question:...`, `!ask how do I get a mount?`, @mention the bot, reply to one of her answers
  (follow-up), or DM the bot. **In game:** `/ask how do I get a mount?` in chat; only the asker sees the answer.
- **Answers come only from the knowledge pack** (`build_kb.py`): `docs/player-guide.md`, every
  `data/kingdom_core/kingdom_*` JSON (bestiary, quests, dungeons, classes, gear, mounts, shops, rules...), the
  default keys (from the `KeyMapping`s), the town NPC list (`NpcManager.Role`), the class comments of the game
  systems, and the live list of player commands the mod writes on each start
  (`config/kingdom_core-player-commands.txt`, `PlayerCommandList`). The model is told to say "I'm not sure"
  when the facts don't cover a question. Each answer lists where it came from.
- **Stays current by itself:** every 2 minutes the bot checks the repo clone (moved by auto-deploy); a new commit
  rebuilds the pack, a change to `tools/xela/*.py` restarts the bot.

## Which model answers

| Minecraft server | Model |
|---|---|
| off (big Xela, `gpt-oss-20b`, is loaded) | big Xela |
| on (start.sh unloads big Xela to free RAM) | `qwen3.5-9b` (about 14 s an answer, most of it on the RTX 2060), loaded on the first question, unloaded after 15 quiet minutes. If it can't load: `qwen3.5-4b` (about 4 s, plus a check pass for keys and commands) |

The bot takes `~/imagegen/gpu.lock` (kc-img's lock) while it loads and thinks, so art runs and answers take turns.
If LM Studio is down or busy, Xela shows the best matching page instead of an AI answer.

## Files

- `bot.py`: the Discord bot (discord.py, its own gateway connection, same bot token as the mod's Discord link).
- `xela.py`: retrieval (BM25 over the pack), prompt, LM Studio client. `python3 tools/xela/xela.py "question"`
  shows the pages it would use; add `--ask` to get a real answer on xelabrain.
- `build_kb.py`: builds the pack. `python3 tools/xela/build_kb.py --out /tmp/kb.json`.
- `items.py`: one page per item (444) and per gear tier: every way to get it (Blacksmith, clan stations, crafting,
  shops, monster/boss/ore/Wild Cache loot tables, expeditions), where its ingredients come from, and what it is
  for. Read from the files the game itself uses, so a new item gets its page with no one writing it.
- `test_xela.py`: offline checks, no model: the pack builds; every item, creature, mount, class, companion,
  dungeon, quest and building is found by its own name (about 1,600 generated questions); every question in
  `eval_xela.py` finds pages that hold its answer; the in-game listener works. **Run it before every push that
  touches tools/xela, the data files or the guide** (it is not part of CI yet).
- `eval_xela.py`: about 100 questions with the facts a right answer must hold, most made from the data on each
  run (every alloy, every gear tier, a spread of drops, shop goods, gems, gear pieces, creatures).
  `python3 tools/xela/eval_xela.py --ask` on xelabrain asks the real model and fails under 90% right;
  `--out answers.json` keeps every answer. A wrong answer in Discord becomes a HAND case there first.

## On xelabrain

Installed by `server/xelabrain/xela-setup.sh` (run by `setup.sh` on every deploy): a venv in
`~/kingdom-core-server/xela-venv` and the systemd user unit `xela-helper`.

- Logs: `journalctl --user -u xela-helper -f` (each question, the model used and the time taken)
- Restart: `systemctl --user restart xela-helper`
- Off for good: `touch ~/kingdom-core-server/xela.off && systemctl --user disable --now xela-helper`
- Settings (optional) `~/kingdom-core-server/config/xela-helper.json`, for example
  `{"model": "qwen3.5-9b", "fallback_model": "qwen3.5-4b", "ttl_seconds": 900, "context": 12288}`.
  For fast answers over careful ones set `"model": "qwen3.5-4b"`.

The mod lists `/ask` in its own slash command list (`DiscordGateway.COMMANDS`) because it replaces the whole list
on every start; the mod ignores `/ask` and Xela answers it. Never call `tree.sync()` in `bot.py`: it would delete
the mod's `/join` and `/online`. `!ask` needs the bot's Message Content intent (Developer Portal, Bot, Privileged
Gateway Intents); without it Xela still answers `/ask`, mentions and DMs.

## /ask in game

The mod's `/ask <question>` (`discord/XelaAsk.java`) posts `{"player", "question"}` to `http://127.0.0.1:25588/ask`,
a tiny web address `bot.py` opens on xelabrain itself (never the network), and shows the JSON answer
(`text`, `sources`, `ok`) in the asker's chat, with Discord markup turned into colours and commands made clickable.
The game never waits: the question goes out on its own thread. Same queue, model and guards as Discord.

- Other port: `"game_port": 25590` in `xela-helper.json` and `"xelaAskUrl": "http://127.0.0.1:25590/ask"` in
  `config/kingdom_core-discord.json`. Off: `"game_port": 0`, or `"xelaAskUrl": ""` (then /ask says she can't answer).
- Try it by hand on xelabrain:
  `curl -s 127.0.0.1:25588/ask -H 'Content-Type: application/json' -d '{"player":"me","question":"how do I dodge?"}'`
- Helper off or restarting: the player gets "I can't answer right now... try again in a minute, or press H".

## When she answers wrong

1. `python3 tools/xela/xela.py "the question"` shows the pages she reads. The right page missing or not first:
   fix the lookup (`Index` in `xela.py`) or add the fact to the data / `docs/player-guide.md`.
2. The page is there but the answer is wrong: that is the model. Add the case to `eval_xela.py` (HAND) and run
   it with `--ask`; tighten the page wording or the prompt (`SYSTEM`) until it passes.
3. Never patch one answer by hand: fix the page maker so every item of that kind is right.

## What she reads (knowledge pack)

Besides the data files and the guide: one page per in-game dialog screen with its real buttons (`screen_chunks`),
the chat messages each system shows (`message_chunks`), the Kingdom menu tabs, and the notes on classes and their
parts. Lookup blends word match with LM Studio's embedding model (cache `~/kingdom-core-server/xela-embed-cache.json`);
without it, word match alone. `questions.txt` is the list for real-model runs on xelabrain.
