package com.dominiontrademarketing.kingdomcore.discord;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * /ask in game: the same Xela who answers /ask in Discord answers in the game chat.
 * <ul>
 * <li>/ask &lt;question&gt;: Xela reads the game's own notes and answers in a few lines, about 15 seconds later.
 * Only the player who asked sees the question and the answer, so chat stays clean for everyone else.</li>
 * <li>Commands in her answer are clickable: a click puts the command in the chat box.</li>
 * <li>One question at a time per player, and a short wait between questions.</li>
 * </ul>
 * The mod only passes the question on: Xela's helper program (tools/xela/bot.py) runs next to the server and
 * listens on this machine only (xelaAskUrl in config/kingdom_core-discord.json; empty turns /ask off in game).
 * The game never waits for her: the question goes out on its own thread and the answer comes back to chat.
 */
public final class XelaAsk {
    public static final String DEFAULT_URL = "http://127.0.0.1:25588/ask";
    static final int MAX_QUESTION = 300;
    static final long COOLDOWN_MS = 8_000;
    /** Longer than the helper's own limits (model load + answer), so the helper always answers first. */
    private static final Duration ANSWER_TIMEOUT = Duration.ofSeconds(240);

    /** What came back. {@code reached} false: the helper program didn't answer at all. */
    public record Reply(boolean reached, String text, List<String> sources) {}

    private static final Set<UUID> WAITING = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Long> LAST_ASK = new ConcurrentHashMap<>();
    private static final ExecutorService ASKER = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "kingdom-xela-ask");
        t.setDaemon(true);
        return t;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    private XelaAsk() {}

    public static void register(IEventBus bus) {
        bus.addListener(XelaAsk::onRegisterCommands);
        bus.addListener(XelaAsk::onLogout);
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ask")
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> hint(), false);
                    return 1;
                })
                .then(Commands.argument("question", StringArgumentType.greedyString()).executes(XelaAsk::ask)));
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_ASK.remove(event.getEntity().getUUID());
    }

    private static MutableComponent hint() {
        return Component.literal("Ask Xela how anything in Kingdom Core works, like: ").withStyle(ChatFormatting.GRAY)
                .append(command("/ask how do I get a mount?"));
    }

    // ------------------------------------------------------------ the command

    private static int ask(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String question = tidy(StringArgumentType.getString(ctx, "question"));
        if (question.isEmpty()) {
            player.sendSystemMessage(hint());
            return 0;
        }
        String blocked = blocked(player.getUUID(), System.currentTimeMillis());
        if (blocked != null) {
            player.sendSystemMessage(Component.literal(blocked).withStyle(ChatFormatting.GRAY));
            return 0;
        }
        String url = DiscordBridge.xelaAskUrl();
        if (url.isBlank()) {
            player.sendSystemMessage(format(new Reply(false, "", List.of())));
            return 0;
        }
        UUID id = player.getUUID();
        String name = player.getGameProfile().getName();
        MinecraftServer server = player.server;
        WAITING.add(id);
        LAST_ASK.put(id, System.currentTimeMillis());
        player.sendSystemMessage(Component.literal("You asked Xela: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(question).withStyle(ChatFormatting.WHITE)));
        player.sendSystemMessage(Component.literal("Xela is thinking... about 15 seconds. Keep playing, the answer shows up here.")
                .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        ASKER.execute(() -> {
            Reply reply;
            try {
                reply = fetch(url, name, question);
            } catch (RuntimeException e) {
                lastError = e.toString();
                reply = new Reply(false, "", List.of());
            }
            if (!reply.reached()) KingdomCore.LOGGER.info("Xela didn't answer {}'s /ask: {}", name, lastError);
            Reply r = reply;
            server.execute(() -> {
                WAITING.remove(id);
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null) p.sendSystemMessage(format(r));
            });
        });
        return 1;
    }

    /** Why this player can't ask right now, or null. Package-private for the self test. */
    static String blocked(UUID id, long now) {
        if (WAITING.contains(id)) return "Xela is still on your last question. Her answer is on its way.";
        long left = COOLDOWN_MS - (now - LAST_ASK.getOrDefault(id, 0L));
        if (left > 0) return "One moment, ask Xela again in " + (left / 1000 + 1) + "s.";
        return null;
    }

    static String tidy(String question) {
        String q = question.replaceAll("\\s+", " ").trim();
        return q.length() > MAX_QUESTION ? q.substring(0, MAX_QUESTION) : q;
    }

    // ------------------------------------------------------------ talking to the helper

    /** Sends the question to Xela's helper and waits for her answer. Blocks: never call it on the server thread in play. */
    static Reply fetch(String url, String player, String question) {
        JsonObject body = new JsonObject();
        body.addProperty("player", player);
        body.addProperty("question", question);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(ANSWER_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                lastError = "HTTP " + response.statusCode();
                return new Reply(false, "", List.of());
            }
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            String text = json.has("text") ? json.get("text").getAsString().trim() : "";
            List<String> sources = new ArrayList<>();
            if (json.has("sources") && json.get("sources").isJsonArray()) {
                for (JsonElement e : json.getAsJsonArray("sources")) sources.add(e.getAsString());
            }
            if (text.isEmpty()) {
                lastError = "empty answer";
                return new Reply(false, "", List.of());
            }
            return new Reply(true, text, sources);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Reply(false, "", List.of());
        } catch (Exception e) {
            // helper off, restarting after an update, or an answer that isn't JSON
            lastError = e.toString();
            return new Reply(false, "", List.of());
        }
    }

    /** Why the last question got no answer (for the log and the boot check). */
    private static volatile String lastError = "";

    // ------------------------------------------------------------ chat formatting

    private static final Pattern INLINE = Pattern.compile("\\*\\*(.+?)\\*\\*|`([^`]+)`");

    /** Xela writes for Discord (bold, code, bullets). This turns her answer into game chat. */
    static MutableComponent format(Reply reply) {
        if (!reply.reached()) {
            return Component.literal("Xela: ").withStyle(ChatFormatting.GOLD)
                    .append(Component.literal("I can't answer right now (I may be restarting after an update). Try again in a minute, "
                            + "or press H for the guide.").withStyle(ChatFormatting.GRAY));
        }
        MutableComponent out = Component.literal("Xela: ").withStyle(ChatFormatting.GOLD);
        boolean first = true;
        for (String raw : reply.text().split("\n")) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("```")) continue;
            if (line.startsWith("-# ")) line = line.substring(3);
            line = line.replaceFirst("^#+\\s*", "");
            if (line.startsWith("- ") || line.startsWith("* ")) line = " \u2022 " + line.substring(2).strip();
            else line = line.replaceFirst("^(\\d+)[.)]\\s+", " $1. ");
            if (!first) out.append("\n");
            first = false;
            appendInline(out, line);
        }
        if (!reply.sources().isEmpty()) {
            out.append(Component.literal("\nFrom: " + String.join(" \u00b7 ", reply.sources()))
                    .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        }
        return out;
    }

    private static void appendInline(MutableComponent out, String line) {
        Matcher m = INLINE.matcher(line);
        int at = 0;
        while (m.find()) {
            if (m.start() > at) out.append(plain(line.substring(at, m.start())));
            if (m.group(1) != null) {
                out.append(Component.literal(m.group(1).replace("`", "")).withStyle(ChatFormatting.YELLOW));
            } else {
                String code = m.group(2).strip();
                out.append(code.startsWith("/") ? command(code) : Component.literal(code).withStyle(ChatFormatting.AQUA));
            }
            at = m.end();
        }
        if (at < line.length()) out.append(plain(line.substring(at)));
    }

    private static MutableComponent plain(String text) {
        return Component.literal(text.replace("**", "").replace("`", "")).withStyle(ChatFormatting.WHITE);
    }

    /** A command you can click: it lands in the chat box, ready to send or edit. */
    private static MutableComponent command(String command) {
        return Component.literal(command).withStyle(style -> style
                .withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Click to put this in chat"))));
    }

    // ------------------------------------------------------------ self test (CI boot check)

    /** A stand-in for Xela's helper: answers one request with {@code json} and hands back the body it was sent. */
    private static final class FakeHelper implements AutoCloseable {
        final ServerSocket socket;
        volatile String received = "";

        FakeHelper(String json) throws Exception {
            socket = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
            Thread t = new Thread(() -> {
                try (Socket s = socket.accept()) {
                    InputStream in = s.getInputStream();
                    ByteArrayOutputStream head = new ByteArrayOutputStream();
                    int b;
                    while ((b = in.read()) >= 0) {
                        head.write(b);
                        if (head.toString(StandardCharsets.ISO_8859_1).endsWith("\r\n\r\n")) break;
                    }
                    Matcher len = Pattern.compile("(?i)content-length:\\s*(\\d+)").matcher(head.toString(StandardCharsets.ISO_8859_1));
                    int n = len.find() ? Integer.parseInt(len.group(1)) : 0;
                    received = new String(in.readNBytes(n), StandardCharsets.UTF_8);
                    byte[] out = json.getBytes(StandardCharsets.UTF_8);
                    s.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + out.length
                            + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
                    s.getOutputStream().write(out);
                    s.getOutputStream().flush();
                } catch (Exception e) {
                    received = "(stand-in helper failed: " + e + ")";
                }
            }, "kingdom-xela-ask-test");
            t.setDaemon(true);
            t.start();
        }

        String url() {
            return "http://127.0.0.1:" + socket.getLocalPort() + "/ask";
        }

        @Override
        public void close() throws Exception {
            socket.close();
        }
    }

    public static String selfTest() {
        List<String> bad = new ArrayList<>();
        // 1. a real round trip to a stand-in helper on this machine
        String answer = "Press **Left Alt** to dodge.\n- Or type `/hub` to go home.\n```\nnot shown\n```";
        JsonObject json = new JsonObject();
        json.addProperty("text", answer);
        json.add("sources", JsonParser.parseString("[\"Controls and hotkeys\"]"));
        int closedPort;
        try (FakeHelper helper = new FakeHelper(json.toString())) {
            closedPort = helper.socket.getLocalPort();
            Reply r = fetch(helper.url(), "Hero", "how do I dodge?");
            if (!r.reached() || !r.text().equals(answer) || r.sources().size() != 1) bad.add("round trip: " + r + " " + lastError);
            if (!helper.received.contains("how do I dodge?") || !helper.received.contains("Hero")) bad.add("helper got: " + helper.received);
            // 2. Discord markup becomes game chat, and the command can be clicked
            MutableComponent chat = format(r);
            String shown = chat.getString();
            if (!shown.startsWith("Xela: Press Left Alt to dodge.") || !shown.contains(" \u2022 Or type /hub to go home.")
                    || shown.contains("*") || shown.contains("`") || !shown.contains("From: Controls and hotkeys")) bad.add("chat text: " + shown);
            boolean clickable = chat.getSiblings().stream().anyMatch(c -> c.getStyle().getClickEvent() != null
                    && c.getStyle().getClickEvent().getAction() == ClickEvent.Action.SUGGEST_COMMAND
                    && c.getStyle().getClickEvent().getValue().equals("/hub"));
            if (!clickable) bad.add("/hub isn't clickable");
        } catch (Exception e) {
            return "FAIL stand-in helper: " + e;
        }
        // 3. helper off: a quick, friendly answer instead of an error or a hang
        long t = System.currentTimeMillis();
        Reply off = fetch("http://127.0.0.1:" + closedPort + "/ask", "Hero", "anyone there?");
        if (off.reached()) bad.add("an unreachable helper counted as an answer");
        if (System.currentTimeMillis() - t > 5_000) bad.add("helper off took " + (System.currentTimeMillis() - t) + " ms");
        if (!format(off).getString().contains("can't answer right now")) bad.add("helper off text: " + format(off).getString());
        // 4. one question at a time, then a short wait
        UUID id = UUID.randomUUID();
        long now = System.currentTimeMillis();
        if (blocked(id, now) != null) bad.add("first question blocked");
        WAITING.add(id);
        if (blocked(id, now) == null) bad.add("second question allowed while the first is out");
        WAITING.remove(id);
        LAST_ASK.put(id, now);
        if (blocked(id, now + 1_000) == null || blocked(id, now + COOLDOWN_MS + 1) != null) bad.add("cooldown");
        LAST_ASK.remove(id);
        if (!tidy("  how   do\nI dodge ").equals("how do I dodge") || tidy("x".repeat(500)).length() != MAX_QUESTION) bad.add("tidy");
        return bad.isEmpty() ? "OK" : "FAIL " + String.join("; ", bad);
    }
}
