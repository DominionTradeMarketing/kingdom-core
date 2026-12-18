# Xela, the Discord helper

Players ask how Kingdom Core works and Xela answers in a few lines, from the game's own data.

- **Ask:** `/ask question:...`, `!ask how do I get a mount?`, @mention the bot, reply to one of her answers
  (follow-up), or DM the bot.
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
| on (start.sh unloads big Xela to free RAM) | `qwen3.5-4b`, loaded on the RTX 2060 on the first question, unloaded after 15 quiet minutes |

The bot takes `~/imagegen/gpu.lock` (kc-img's lock) while it loads and thinks, so art runs and answers take turns.
If LM Studio is down or busy, Xela shows the best matching page instead of an AI answer.

## Files

- `bot.py`: the Discord bot (discord.py, its own gateway connection, same bot token as the mod's Discord link).
- `xela.py`: retrieval (BM25 over the pack), prompt, LM Studio client. `python3 tools/xela/xela.py "question"`
  shows the pages it would use; add `--ask` to get a real answer on xelabrain.
- `build_kb.py`: builds the pack. `python3 tools/xela/build_kb.py --out /tmp/kb.json`.
- `test_xela.py`: offline checks (pack builds; ~30 real questions find the right page). Add a case when a question
  gets a bad page.

## On xelabrain

Installed by `server/xelabrain/xela-setup.sh` (run by `setup.sh` on every deploy): a venv in
`~/kingdom-core-server/xela-venv` and the systemd user unit `xela-helper`.

- Logs: `journalctl --user -u xela-helper -f` (each question, the model used and the time taken)
- Restart: `systemctl --user restart xela-helper`
- Off for good: `touch ~/kingdom-core-server/xela.off && systemctl --user disable --now xela-helper`
- Settings (optional) `~/kingdom-core-server/config/xela-helper.json`, for example
  `{"model": "qwen3.5-4b", "ttl_seconds": 900, "context": 8192, "prefer_loaded": true}`.

The mod lists `/ask` in its own slash command list (`DiscordGateway.COMMANDS`) because it replaces the whole list
on every start; the mod ignores `/ask` and Xela answers it. Never call `tree.sync()` in `bot.py`: it would delete
the mod's `/join` and `/online`. `!ask` needs the bot's Message Content intent (Developer Portal, Bot, Privileged
Gateway Intents); without it Xela still answers `/ask`, mentions and DMs.
