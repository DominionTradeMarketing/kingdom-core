package com.dominiontrademarketing.kingdomcore.discord;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * A small Discord Gateway client, only for slash commands (/join, /online).
 *
 * Slash commands reach a bot through the Gateway, which the REST polling in {@link DiscordBridge}
 * can't see. This connects with no intents (no message content, no member lists), registers the
 * commands in the linked channel's server, and answers each one. If anything goes wrong it waits
 * and connects again; "!join" in the channel keeps working through the poller either way.
 */
final class DiscordGateway {
    /** What the bridge gives the gateway: REST calls, the texts to answer with, and the scheduler. */
    interface Host {
        DiscordBridge.Result rest(String method, String url, JsonElement body);
        String joinText();
        String onlineText();
        ScheduledExecutorService scheduler();
    }

    private final String token;
    private final String channelId;
    private final Host host;
    private final HttpClient http;
    private volatile boolean running = true;
    private volatile WebSocket socket;
    private volatile ScheduledFuture<?> heartbeat;
    private volatile Integer seq;
    private volatile boolean acked = true;
    private volatile boolean commandsRegistered;
    private int failures;

    DiscordGateway(String token, String channelId, HttpClient http, Host host) {
        this.token = token;
        this.channelId = channelId;
        this.http = http;
        this.host = host;
    }

    void start() {
        schedule(this::connect, 3);
    }

    void stop() {
        running = false;
        cancelHeartbeat();
        WebSocket ws = socket;
        if (ws != null) ws.abort();
    }

    // ---------------------------------------------------------------- connection

    private void connect() {
        if (!running) return;
        try {
            DiscordBridge.Result r = host.rest("GET", DiscordBridge.API + "/gateway/bot", null);
            if (r.code() == 401) {
                KingdomCore.LOGGER.warn("Discord slash commands off: the bot token was refused.");
                running = false;
                return;
            }
            String url = r.json() != null && r.json().isJsonObject() && r.json().getAsJsonObject().has("url")
                    ? r.json().getAsJsonObject().get("url").getAsString() : "wss://gateway.discord.gg";
            http.newWebSocketBuilder()
                    .buildAsync(URI.create(url + "/?v=10&encoding=json"), new Listener())
                    .whenComplete((ws, err) -> {
                        if (err != null) retry("connect failed: " + err.getMessage());
                    });
        } catch (Exception e) {
            retry("connect failed: " + e.getMessage());
        }
    }

    private volatile boolean pending;

    private synchronized void retry(String why) {
        cancelHeartbeat();
        WebSocket ws = socket;
        socket = null;
        if (ws != null) ws.abort();
        if (!running || pending) return;
        pending = true;
        failures++;
        long wait = Math.min(300, 5L << Math.min(failures, 6));
        KingdomCore.LOGGER.debug("Discord gateway: {}; trying again in {} s", why, wait);
        schedule(() -> {
            pending = false;
            connect();
        }, wait);
    }

    private void schedule(Runnable r, long seconds) {
        try {
            host.scheduler().schedule(() -> {
                try {
                    r.run();
                } catch (Exception e) {
                    KingdomCore.LOGGER.debug("Discord gateway task failed", e);
                }
            }, seconds, TimeUnit.SECONDS);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // shutting down
        }
    }

    private void cancelHeartbeat() {
        ScheduledFuture<?> h = heartbeat;
        if (h != null) h.cancel(false);
        heartbeat = null;
    }

    private synchronized void send(JsonObject payload) {
        WebSocket ws = socket;
        if (ws == null) return;
        try {
            ws.sendText(payload.toString(), true).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            retry("send failed: " + e.getMessage());
        }
    }

    private static JsonObject op(int op, JsonElement d) {
        JsonObject o = new JsonObject();
        o.addProperty("op", op);
        o.add("d", d);
        return o;
    }

    // ---------------------------------------------------------------- gateway events

    private void handle(JsonObject msg) {
        int op = msg.get("op").getAsInt();
        if (msg.has("s") && !msg.get("s").isJsonNull()) seq = msg.get("s").getAsInt();
        switch (op) {
            case 10 -> { // Hello
                long interval = msg.getAsJsonObject("d").get("heartbeat_interval").getAsLong();
                acked = true;
                cancelHeartbeat();
                heartbeat = host.scheduler().scheduleAtFixedRate(this::beat,
                        (long) (interval * Math.random()), interval, TimeUnit.MILLISECONDS);
                identify();
            }
            case 11 -> acked = true;
            case 1 -> beatNow();
            case 7 -> retry("Discord asked to reconnect");
            case 9 -> retry("session invalid");
            case 0 -> dispatch(msg.get("t").getAsString(), msg.getAsJsonObject("d"));
            default -> { }
        }
    }

    private void beat() {
        if (!acked) {
            retry("no heartbeat reply");
            return;
        }
        acked = false;
        beatNow();
    }

    private void beatNow() {
        Integer s = seq;
        send(op(1, s == null ? com.google.gson.JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(s)));
    }

    private void identify() {
        JsonObject props = new JsonObject();
        props.addProperty("os", "linux");
        props.addProperty("browser", "kingdom_core");
        props.addProperty("device", "kingdom_core");
        JsonObject d = new JsonObject();
        d.addProperty("token", token);
        d.addProperty("intents", 0);
        d.add("properties", props);
        send(op(2, d));
    }

    private void dispatch(String type, JsonObject d) {
        if ("READY".equals(type)) {
            failures = 0;
            if (!commandsRegistered) {
                String appId = d.getAsJsonObject("application").get("id").getAsString();
                schedule(() -> registerCommands(appId), 0);
            }
            KingdomCore.LOGGER.info("Discord slash commands on (/join, /online).");
        } else if ("INTERACTION_CREATE".equals(type)) {
            answer(d);
        }
    }

    // ---------------------------------------------------------------- slash commands

    /** Xela's command; keep the same name and option as tools/xela/bot.py. */
    static final String ASK = "ask";

    static final List<String[]> COMMANDS = List.of(
            new String[] {"join", "How to install the modpack and join the server"},
            new String[] {"online", "Who is playing right now"},
            // Answered by Xela (tools/xela/bot.py, its own program), not by the mod. It is listed here only because
            // the PUT below replaces the whole command list: leaving it out would delete Xela's command on every start.
            new String[] {ASK, "Ask Xela how something in Kingdom Core works", "question", "What do you want to know?"});


    private void registerCommands(String appId) {
        DiscordBridge.Result ch = host.rest("GET", DiscordBridge.API + "/channels/" + channelId, null);
        if (ch.json() == null || !ch.json().isJsonObject() || !ch.json().getAsJsonObject().has("guild_id")) {
            KingdomCore.LOGGER.warn("Discord slash commands: couldn't find the server of channel {} (HTTP {}).", channelId, ch.code());
            return;
        }
        String guildId = ch.json().getAsJsonObject().get("guild_id").getAsString();
        JsonArray cmds = new JsonArray();
        for (String[] c : COMMANDS) {
            JsonObject o = new JsonObject();
            o.addProperty("name", c[0]);
            o.addProperty("description", c[1]);
            o.addProperty("type", 1);
            if (c.length >= 4) {
                JsonObject opt = new JsonObject();
                opt.addProperty("type", 3); // string
                opt.addProperty("name", c[2]);
                opt.addProperty("description", c[3]);
                opt.addProperty("required", true);
                opt.addProperty("max_length", 300);
                JsonArray opts = new JsonArray();
                opts.add(opt);
                o.add("options", opts);
            }
            cmds.add(o);
        }
        // PUT replaces this bot's commands in that server with exactly these (safe to repeat every start).
        DiscordBridge.Result r = host.rest("PUT", DiscordBridge.API + "/applications/" + appId + "/guilds/" + guildId + "/commands", cmds);
        if (r.code() / 100 == 2) {
            commandsRegistered = true;
        } else {
            KingdomCore.LOGGER.warn("Discord slash commands couldn't be added (HTTP {}). Re-invite the bot with the "
                    + "applications.commands scope; !join still works.", r.code());
        }
    }

    private void answer(JsonObject interaction) {
        if (interaction.get("type").getAsInt() != 2) return; // 2 = slash command
        String name = interaction.getAsJsonObject("data").get("name").getAsString();
        Supplier<String> text = switch (name) {
            case "join" -> host::joinText;
            case "online" -> host::onlineText;
            default -> null; // includes /ask, which Xela answers
        };
        if (text == null) return;
        JsonObject data = new JsonObject();
        data.addProperty("content", text.get());
        JsonObject mentions = new JsonObject();
        mentions.add("parse", new JsonArray());
        data.add("allowed_mentions", mentions);
        JsonObject body = new JsonObject();
        body.addProperty("type", 4); // reply in the channel
        body.add("data", data);
        String url = DiscordBridge.API + "/interactions/" + interaction.get("id").getAsString() + "/"
                + interaction.get("token").getAsString() + "/callback";
        // must answer within 3 seconds, so not on the scheduler queue
        CompletableFuture.runAsync(() -> host.rest("POST", url, body));
    }

    // ---------------------------------------------------------------- websocket

    private final class Listener implements WebSocket.Listener {
        private final StringBuilder buf = new StringBuilder();

        @Override
        public void onOpen(WebSocket ws) {
            socket = ws; // before Hello arrives, so the reply to it can be sent
            ws.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            buf.append(data);
            if (last) {
                String text = buf.toString();
                buf.setLength(0);
                try {
                    handle(JsonParser.parseString(text).getAsJsonObject());
                } catch (Exception e) {
                    KingdomCore.LOGGER.debug("Discord gateway message failed", e);
                }
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
            if (status == 4004) {
                KingdomCore.LOGGER.warn("Discord slash commands off: the bot token was refused.");
                running = false;
            }
            if (ws == socket) retry("closed " + status + " " + reason);
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            if (ws == socket) retry("error: " + error.getMessage());
        }
    }
}
