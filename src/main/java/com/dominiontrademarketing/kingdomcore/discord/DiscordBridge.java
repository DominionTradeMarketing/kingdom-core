package com.dominiontrademarketing.kingdomcore.discord;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * Links the server to a Discord channel. Server side only, no extra mod or bot program.
 *
 * Minecraft to Discord (needs only a webhook URL): chat, joins, leaves, deaths,
 * advancements, server online/offline, and an optional status message that is
 * kept up to date with who is online.
 *
 * Discord to Minecraft (optional, needs a bot token and channel id): messages
 * typed in the channel show up in game. "!online" or /online lists who is on, and "!join" or
 * /join posts how to install the modpack and join (slash commands come in over the Gateway,
 * see {@link DiscordGateway}; turn them off with slashCommands=false).
 *
 * Settings live in config/kingdom_core-discord.json on the server (never in the repo).
 * With an empty webhook the bridge does nothing.
 */
public final class DiscordBridge {
    static final String API = "https://discord.com/api/v10";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Pattern WEBHOOK = Pattern.compile("https://(?:\\w+\\.)?discord(?:app)?\\.com/api/(?:v\\d+/)?webhooks/(\\d+)/([\\w-]+)");

    /** What the server owner fills in. */
    static final class Config {
        String webhookUrl = "";
        String statusWebhookUrl = "";
        String botToken = "";
        String channelId = "";
        boolean relayChat = true;
        boolean relayJoinLeave = true;
        boolean relayDeaths = true;
        boolean relayAdvancements = true;
        String serverName = "Kingdom Core";
        String serverAddress = "cried-welch.tun.ply.gg";
        boolean slashCommands = true;
        /** Where /ask in game reaches Xela's helper (tools/xela/bot.py, this machine only). Empty: /ask is off in game. */
        String xelaAskUrl = XelaAsk.DEFAULT_URL;
    }

    /** Things the bridge remembers between restarts. */
    static final class State {
        String statusMessageId = "";
        String lastDiscordMessageId = "";
        /** The Kingdom Core jar last announced, so each update is posted once. */
        String lastJarHash = "";
    }

    private static Config config = new Config();
    private static State state = new State();
    private static Path statePath;
    private static HttpClient http;
    private static ExecutorService sender;
    private static ScheduledExecutorService poller;
    private static MinecraftServer server;
    private static volatile boolean enabled;
    private static java.util.concurrent.ScheduledFuture<?> pollTask;
    private static DiscordGateway gateway;

    static final String INSTALLER_URL = "https://github.com/xelaton/kingdom-core/raw/pack/Install%20Kingdom%20Core.bat";
    static final String PRISM_URL = "https://github.com/xelaton/kingdom-core/raw/pack/KingdomCore-Prism.zip";

    private DiscordBridge() {}

    public static void register(IEventBus bus) {
        bus.addListener(DiscordBridge::onServerStarted);
        bus.addListener(DiscordBridge::onServerStopping);
        bus.addListener(DiscordBridge::onChat);
        bus.addListener(DiscordBridge::onLogin);
        bus.addListener(DiscordBridge::onLogout);
        bus.addListener(DiscordBridge::onDeath);
        bus.addListener(DiscordBridge::onAdvancement);
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /** The address of Xela's helper for /ask in game; empty when the owner turned it off. */
    static String xelaAskUrl() {
        String url = config.xelaAskUrl;
        return url == null ? XelaAsk.DEFAULT_URL : url.trim();
    }

    // ---------------------------------------------------------------- setup

    private static void onServerStarted(ServerStartedEvent event) {
        if (!event.getServer().isDedicatedServer()) return;
        server = event.getServer();
        Path dir = FMLPaths.CONFIGDIR.get();
        Path configPath = dir.resolve("kingdom_core-discord.json");
        statePath = dir.resolve("kingdom_core-discord-state.json");
        config = load(configPath, Config.class, new Config());
        state = load(statePath, State.class, new State());
        if (!Files.exists(configPath)) save(configPath, config);

        if (config.webhookUrl.isBlank()) {
            KingdomCore.LOGGER.info("Discord link off (no webhookUrl in {}).", configPath);
            return;
        }
        if (!WEBHOOK.matcher(config.webhookUrl).find()) {
            KingdomCore.LOGGER.warn("Discord link off: webhookUrl in {} doesn't look like a Discord webhook.", configPath);
            return;
        }
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        sender = Executors.newSingleThreadExecutor(r -> daemon(r, "kingdom-discord-send"));
        poller = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "kingdom-discord-poll"));
        enabled = true;
        KingdomCore.LOGGER.info("Discord link on.");

        post(config.webhookUrl, config.serverName, null, ":green_circle: **" + config.serverName + " is online.**");
        announceUpdate();
        poller.scheduleWithFixedDelay(DiscordBridge::safeUpdateStatus, 2, 60, TimeUnit.SECONDS);
        if (!config.botToken.isBlank() && !config.channelId.isBlank()) {
            pollTask = poller.scheduleWithFixedDelay(DiscordBridge::safePoll, 5, 3, TimeUnit.SECONDS);
            KingdomCore.LOGGER.info("Discord to Minecraft chat on.");
            if (config.slashCommands) {
                gateway = new DiscordGateway(config.botToken, config.channelId, http, new DiscordGateway.Host() {
                    @Override
                    public Result rest(String method, String url, JsonElement body) {
                        return request(method, url, body, "Bot " + config.botToken);
                    }

                    @Override
                    public String joinText() {
                        return DiscordBridge.joinText();
                    }

                    @Override
                    public String onlineText() {
                        return DiscordBridge.onlineText();
                    }

                    @Override
                    public ScheduledExecutorService scheduler() {
                        return poller;
                    }
                });
                gateway.start();
            }
        }
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        if (!enabled) return;
        enabled = false;
        if (gateway != null) gateway.stop();
        gateway = null;
        poller.shutdownNow();
        // Run these last two on the sender queue, then wait a little so they get out before the JVM ends.
        sender.submit(() -> {
            send(config.webhookUrl, config.serverName, null, ":red_circle: **" + config.serverName + " is offline.**");
            updateStatus(List.of(), false);
        });
        sender.shutdown();
        try {
            sender.awaitTermination(8, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        server = null;
    }

    // ---------------------------------------------------------------- Minecraft -> Discord

    private static void onChat(ServerChatEvent event) {
        if (!enabled || !config.relayChat) return;
        ServerPlayer p = event.getPlayer();
        post(config.webhookUrl, p.getGameProfile().getName(), avatar(p), event.getRawText());
    }

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!enabled || !config.relayJoinLeave || !(event.getEntity() instanceof ServerPlayer p)) return;
        post(config.webhookUrl, config.serverName, avatar(p), ":arrow_right: **" + p.getGameProfile().getName() + "** joined.");
        refreshStatusSoon();
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!enabled || !config.relayJoinLeave || !(event.getEntity() instanceof ServerPlayer p)) return;
        post(config.webhookUrl, config.serverName, avatar(p), ":arrow_left: **" + p.getGameProfile().getName() + "** left.");
        refreshStatusSoon();
    }

    private static void refreshStatusSoon() {
        try {
            poller.schedule(DiscordBridge::safeUpdateStatus, 1, TimeUnit.SECONDS);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // shutting down
        }
    }

    private static void onDeath(LivingDeathEvent event) {
        if (!enabled || !config.relayDeaths || !(event.getEntity() instanceof ServerPlayer p)) return;
        String msg = p.getCombatTracker().getDeathMessage().getString();
        post(config.webhookUrl, config.serverName, avatar(p), ":skull: " + msg);
    }

    private static void onAdvancement(AdvancementEvent.AdvancementEarnEvent event) {
        if (!enabled || !config.relayAdvancements || !(event.getEntity() instanceof ServerPlayer p)) return;
        event.getAdvancement().value().display().ifPresent(display -> {
            if (!display.shouldAnnounceChat()) return;
            post(config.webhookUrl, config.serverName, avatar(p), ":trophy: **" + p.getGameProfile().getName()
                    + "** earned **" + display.getTitle().getString() + "**");
        });
    }

    /** Lets other parts of the mod announce things, like a rare boss appearing. */
    public static void announce(String text) {
        if (enabled) post(config.webhookUrl, config.serverName, null, text);
    }

    /** After an update, tell Discord once that players need to update too. */
    private static void announceUpdate() {
        String hash = com.dominiontrademarketing.kingdomcore.update.ClientVersion.jarHash();
        if (com.dominiontrademarketing.kingdomcore.update.ClientVersion.DEV.equals(hash) || hash.equals(state.lastJarHash)) return;
        boolean first = state.lastJarHash.isBlank();
        state.lastJarHash = hash;
        save(statePath, state);
        if (first) return; // nothing to compare with yet
        post(config.webhookUrl, config.serverName, null, UPDATE_TEXT);
    }

    public static final String UPDATE_TEXT = ":arrows_counterclockwise: **" + "The server just updated.** To get the update, close Minecraft and "
            + "start it again from the **Kingdom Core desktop shortcut** (opening the launcher directly skips updates). "
            + "New here? Type `/join`.";

    // ---------------------------------------------------------------- status message

    private static void safeUpdateStatus() {
        try {
            MinecraftServer s = server;
            if (s == null) return;
            List<String> names = new ArrayList<>();
            for (ServerPlayer p : s.getPlayerList().getPlayers()) names.add(p.getGameProfile().getName());
            updateStatus(names, true);
        } catch (Exception e) {
            KingdomCore.LOGGER.debug("Discord status update failed", e);
        }
    }

    private static String lastStatus = "";

    /** Edits one message in the status channel so it always shows who is online. */
    private static synchronized void updateStatus(List<String> names, boolean online) {
        if (config.statusWebhookUrl.isBlank()) return;
        String text = online
                ? ":green_circle: **" + config.serverName + "** is online. **" + names.size() + "** playing"
                        + (names.isEmpty() ? "." : ": " + String.join(", ", names))
                : ":red_circle: **" + config.serverName + "** is offline.";
        if (text.equals(lastStatus)) return;
        JsonObject body = message(config.serverName, null, text);
        Matcher m = WEBHOOK.matcher(config.statusWebhookUrl);
        if (!m.find()) return;
        String base = API + "/webhooks/" + m.group(1) + "/" + m.group(2);
        if (!state.statusMessageId.isBlank()) {
            int code = request("PATCH", base + "/messages/" + state.statusMessageId, body, null).code;
            if (code / 100 == 2) {
                lastStatus = text;
                return;
            }
        }
        Result r = request("POST", base + "?wait=true", body, null);
        if (r.code / 100 == 2 && r.json != null && r.json.isJsonObject()) {
            state.statusMessageId = r.json.getAsJsonObject().get("id").getAsString();
            save(statePath, state);
            lastStatus = text;
        }
    }

    // ---------------------------------------------------------------- Discord -> Minecraft

    private static void safePoll() {
        try {
            poll();
        } catch (Exception e) {
            KingdomCore.LOGGER.debug("Discord poll failed", e);
        }
    }

    private static void poll() {
        String url = API + "/channels/" + config.channelId + "/messages?limit=50";
        boolean first = state.lastDiscordMessageId.isBlank();
        if (!first) url += "&after=" + state.lastDiscordMessageId;
        Result r = request("GET", url, null, "Bot " + config.botToken);
        if (r.code == 401 || r.code == 403) {
            KingdomCore.LOGGER.warn("Discord bot can't read channel {} (HTTP {}). Discord to Minecraft chat paused.", config.channelId, r.code);
            if (pollTask != null) pollTask.cancel(false);
            return;
        }
        if (r.code / 100 != 2 || r.json == null || !r.json.isJsonArray()) return;
        JsonArray arr = r.json.getAsJsonArray();
        if (arr.isEmpty()) return;
        // Discord returns newest first.
        state.lastDiscordMessageId = arr.get(0).getAsJsonObject().get("id").getAsString();
        save(statePath, state);
        if (first) return; // don't replay old history on the very first run
        for (int i = arr.size() - 1; i >= 0; i--) {
            JsonObject msg = arr.get(i).getAsJsonObject();
            if (msg.has("webhook_id")) continue;
            JsonObject author = msg.getAsJsonObject("author");
            if (author == null || (author.has("bot") && author.get("bot").getAsBoolean())) continue;
            String name = str(msg.getAsJsonObject("member"), "nick");
            if (name.isBlank()) name = str(author, "global_name");
            if (name.isBlank()) name = str(author, "username");
            String content = str(msg, "content").strip();
            if (msg.has("attachments") && !msg.getAsJsonArray("attachments").isEmpty()) {
                content = (content + " [image]").strip();
            }
            if (content.isBlank()) continue;
            if (isForXela(msg, content)) continue; // questions for Xela stay in Discord; she answers there
            if (content.equalsIgnoreCase("!join") || content.equalsIgnoreCase("!install")) {
                post(config.webhookUrl, config.serverName, null, joinText());
                continue;
            }
            if (content.equalsIgnoreCase("!online") || content.equalsIgnoreCase("!players")) {
                replyOnline();
                continue;
            }
            if (content.length() > 256) content = content.substring(0, 256) + "...";
            String finalName = name;
            String finalContent = content;
            MinecraftServer s = server;
            if (s != null) s.execute(() -> s.getPlayerList().broadcastSystemMessage(
                    Component.literal("[Discord] ").withStyle(ChatFormatting.BLUE)
                            .append(Component.literal(finalName + ": ").withStyle(ChatFormatting.AQUA))
                            .append(Component.literal(finalContent).withStyle(ChatFormatting.WHITE)),
                    false));
        }
    }

    /** "!ask ..." or a message that @mentions a bot: a question for Xela (tools/xela), not chat for the game. */
    static boolean isForXela(JsonObject msg, String content) {
        String c = content.toLowerCase(java.util.Locale.ROOT);
        if (c.equals("!ask") || c.startsWith("!ask ") || c.startsWith("!xela")) return true;
        if (msg.has("mentions") && msg.get("mentions").isJsonArray()) {
            for (JsonElement m : msg.getAsJsonArray("mentions")) {
                if (m.isJsonObject() && m.getAsJsonObject().has("bot") && m.getAsJsonObject().get("bot").getAsBoolean()) return true;
            }
        }
        return false;
    }

    /** The join guide, for /join and !join. Same steps as server/xelabrain/post-modpack.sh. */
    public static String joinText() {
        return "**:crossed_swords: How to join " + config.serverName + "** (Windows, normal Minecraft Launcher, about 5 minutes, once)\n"
                + "**1.** Open the Minecraft Launcher once and sign in, then **close it**.\n"
                + "**2.** Download **Install Kingdom Core.bat**: <" + INSTALLER_URL + "> and double-click it. "
                + "If Windows says \"Windows protected your PC\", click **More info**, then **Run anyway**.\n"
                + "**3.** Wait for **All set!** It adds NeoForge, the mods, a **Kingdom Core** launcher profile and a desktop shortcut.\n"
                + "**4.** **Always start from the Kingdom Core desktop shortcut.** It updates your mods to match the server, "
                + "then opens the launcher. Pick the **Kingdom Core** profile, **Play**, then **Multiplayer**: the server is already listed.\n"
                + "Server address: `" + config.serverAddress + "`\n"
                + "Mac or Linux: Prism Launcher, import <" + PRISM_URL + ">\n"
                + "\"Channel missing\" or version error? Close Minecraft and start again from the shortcut.\n"
                + "Not whitelisted yet? Post your Minecraft name here.";
    }

    static String onlineText() {
        MinecraftServer s = server;
        if (s == null) return config.serverName + " is offline.";
        try {
            List<String> names = s.submit(() -> {
                List<String> n = new ArrayList<>();
                for (ServerPlayer p : s.getPlayerList().getPlayers()) n.add(p.getGameProfile().getName());
                return n;
            }).get(2, TimeUnit.SECONDS);
            return names.isEmpty() ? "Nobody is online right now." : "**" + names.size() + "** online: " + String.join(", ", names);
        } catch (Exception e) {
            return config.serverName + " is busy, try again in a moment.";
        }
    }

    private static void replyOnline() {
        MinecraftServer s = server;
        if (s == null) return;
        s.execute(() -> {
            List<String> names = new ArrayList<>();
            for (ServerPlayer p : s.getPlayerList().getPlayers()) names.add(p.getGameProfile().getName());
            post(config.webhookUrl, config.serverName, null, names.isEmpty()
                    ? "Nobody is online right now."
                    : "**" + names.size() + "** online: " + String.join(", ", names));
        });
    }

    // ---------------------------------------------------------------- HTTP

    private static void post(String webhookUrl, String username, String avatarUrl, String content) {
        if (sender == null || sender.isShutdown()) return;
        try {
            sender.submit(() -> send(webhookUrl, username, avatarUrl, content));
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // shutting down
        }
    }

    private static void send(String webhookUrl, String username, String avatarUrl, String content) {
        try {
            request("POST", webhookUrl, message(username, avatarUrl, content), null);
        } catch (Exception e) {
            KingdomCore.LOGGER.debug("Discord send failed", e);
        }
    }

    private static JsonObject message(String username, String avatarUrl, String content) {
        JsonObject body = new JsonObject();
        if (content.length() > 1900) content = content.substring(0, 1900) + "...";
        body.addProperty("content", content);
        if (username != null) body.addProperty("username", username.length() > 80 ? username.substring(0, 80) : username);
        if (avatarUrl != null) body.addProperty("avatar_url", avatarUrl);
        // Never ping anyone (stops @everyone from in-game chat).
        JsonObject mentions = new JsonObject();
        mentions.add("parse", new JsonArray());
        body.add("allowed_mentions", mentions);
        return body;
    }

    record Result(int code, JsonElement json) {}

    /** One request, with a single retry when Discord says "slow down". */
    static Result request(String method, String url, JsonElement body, String auth) {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(15))
                        .header("User-Agent", "DiscordBot (https://github.com/xelaton/kingdom-core, 1.0)");
                if (auth != null) b.header("Authorization", auth);
                if (body != null) {
                    b.header("Content-Type", "application/json");
                    b.method(method, HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));
                } else {
                    b.method(method, HttpRequest.BodyPublishers.noBody());
                }
                HttpResponse<String> resp = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
                JsonElement json = null;
                if (!resp.body().isBlank()) {
                    try {
                        json = JsonParser.parseString(resp.body());
                    } catch (Exception ignored) {
                        // not JSON
                    }
                }
                if (resp.statusCode() == 429 && attempt == 0) {
                    double wait = 1.0;
                    if (json != null && json.isJsonObject() && json.getAsJsonObject().has("retry_after")) {
                        wait = json.getAsJsonObject().get("retry_after").getAsDouble();
                    }
                    Thread.sleep((long) (Math.min(wait, 10.0) * 1000));
                    continue;
                }
                if (resp.statusCode() / 100 != 2) {
                    KingdomCore.LOGGER.debug("Discord {} -> HTTP {}", method, resp.statusCode());
                }
                return new Result(resp.statusCode(), json);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new Result(0, null);
            } catch (Exception e) {
                KingdomCore.LOGGER.debug("Discord request failed", e);
                return new Result(0, null);
            }
        }
        return new Result(429, null);
    }

    // ---------------------------------------------------------------- helpers

    private static String avatar(ServerPlayer p) {
        return "https://mc-heads.net/avatar/" + p.getUUID() + "/64";
    }

    private static String str(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return "";
        return o.get(key).getAsString();
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    private static <T> T load(Path path, Class<T> type, T fallback) {
        try {
            if (Files.exists(path)) {
                T value = GSON.fromJson(Files.readString(path), type);
                if (value != null) return value;
            }
        } catch (Exception e) {
            KingdomCore.LOGGER.warn("Couldn't read {}: {}", path, e.getMessage());
        }
        return fallback;
    }

    private static synchronized void save(Path path, Object value) {
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(value));
        } catch (IOException e) {
            KingdomCore.LOGGER.warn("Couldn't write {}: {}", path, e.getMessage());
        }
    }
}
