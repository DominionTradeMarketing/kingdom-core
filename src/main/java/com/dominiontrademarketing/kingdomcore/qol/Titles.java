package com.dominiontrademarketing.kingdomcore.qol;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.bestiary.Bestiary;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.rules.BestiaryEntry;
import com.dominiontrademarketing.kingdomcore.rules.TitleSettings;
import com.dominiontrademarketing.kingdomcore.rules.TitleSettings.Collection;
import com.dominiontrademarketing.kingdomcore.rules.TitleSettings.Title;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Titles and collections (pick #9, person 2026-12-17). Collections work like Hypixel SkyBlock's: picking up bones,
 * ores, logs, crops or monster trophies counts toward tiers that pay coins once each. Titles work like WoW's: earned
 * for bosses, kills, the bestiary, world events, Daily Chests and finished collections, checked every few seconds,
 * and one can be worn: it shows before your name in chat and the player list. Opened with /kingdom titles or the
 * Titles button in the quest log.
 */
public final class Titles {
    private Titles() {}

    private static final int CHECK_TICKS = 100;

    private static TitleSettings settings() {
        return Definitions.titles();
    }

    private static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    // ------------------------------------------------------------ collections

    /** Plain pick-ups (the pouch calls {@link #collected} itself, since it takes the item before vanilla does). */
    public static void onPickup(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer p)) return;
        int picked = event.getOriginalStack().getCount() - event.getCurrentStack().getCount();
        if (picked > 0) collected(p, event.getItemEntity(), event.getOriginalStack().getItem(), picked);
    }

    /** Counts {@code count} of {@code item} toward every collection it belongs to. Items a player threw don't count. */
    public static void collected(ServerPlayer p, @Nullable ItemEntity from, Item item, int count) {
        if (count <= 0 || p.isCreative() || p.isSpectator()) return;
        if (from != null && thrown(from)) return;
        PlayerRecord r = record(p);
        boolean changed = false;
        for (Collection c : settings().collections()) {
            if (!matches(c, item)) continue;
            long before = r.collected.getOrDefault(c.id(), 0L);
            long after = before + count;
            r.collected.put(c.id(), after);
            changed = true;
            int t0 = c.tier(before), t1 = c.tier(after);
            for (int t = t0; t < t1; t++) {
                // one banner with the rewards on it (play test 2026-12-18)
                java.util.List<String> chips;
                com.dominiontrademarketing.kingdomcore.network.Toasts.begin(p);
                try {
                    Coins.give(p, c.coins()[t], c.name() + " collection");
                    com.dominiontrademarketing.kingdomcore.level.Levels.onCollectionTier(p, c.name());
                } finally {
                    chips = com.dominiontrademarketing.kingdomcore.network.Toasts.end(p);
                }
                com.dominiontrademarketing.kingdomcore.network.Toasts.show(p, "found", "Collection tier " + (t + 1) + " of " + c.tiers().length, c.name(), "", chips);
                p.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.5f, 1.3f);
            }
        }
        if (changed) KingdomData.get(p.server).setDirty();
    }

    /** True if someone dropped this item (players' drops carry a thrower; mob and block drops don't). */
    static boolean thrown(ItemEntity item) {
        if (item.getOwner() instanceof Player) return true;
        // the thrower may not be loaded or may be a test player, so look at the saved data too
        return item.saveWithoutId(new net.minecraft.nbt.CompoundTag()).hasUUID("Thrower");
    }

    static boolean matches(Collection c, Item item) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        for (String s : c.items()) {
            if (s.startsWith("#")) {
                ResourceLocation tag = ResourceLocation.tryParse(s.substring(1));
                if (tag != null && item.builtInRegistryHolder().is(TagKey.create(Registries.ITEM, tag))) return true;
            } else if (s.equals(id.toString())) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------ titles

    /** Progress toward a title: {have, need}. */
    public static long[] progress(ServerPlayer p, Title t) {
        PlayerRecord r = record(p);
        return switch (t.type()) {
            case BOSS -> new long[] {r.bossClears.contains(t.target()) ? 1 : 0, 1};
            case ALL_BOSSES -> {
                long have = Definitions.dungeons().keySet().stream().filter(r.bossClears::contains).count();
                yield new long[] {have, Math.max(1, Definitions.dungeons().size())};
            }
            case MONSTER_KILLS -> new long[] {p.getStats().getValue(Stats.CUSTOM.get(Stats.MOB_KILLS)), t.count()};
            case KILL -> {
                var type = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.tryParse(t.target())).orElse(null);
                yield new long[] {type == null ? 0 : p.getStats().getValue(Stats.ENTITY_KILLED.get(type)), t.count()};
            }
            case BESTIARY -> {
                long have = 0, need = 0;
                for (BestiaryEntry e : Definitions.creatures().values()) {
                    if (!"enemy".equals(e.category())) continue;
                    need++;
                    if (Bestiary.kills(p, e) > 0) have++;
                }
                yield new long[] {have, Math.max(1, need)};
            }
            case COLLECTION -> {
                Collection c = settings().collection(t.target());
                yield new long[] {c == null ? 0 : c.tier(r.collected.getOrDefault(c.id(), 0L)), t.count()};
            }
            case WORLD_EVENTS -> new long[] {r.eventsWon, t.count()};
            case DAILY_CHESTS -> new long[] {r.chestsEarned, t.count()};
            case SITES_FOUND -> new long[] {r.sitesFound, t.count()};
            case SITES_LOOTED -> new long[] {r.sitesLooted, t.count()};
            case LORE -> {
                var pages = Definitions.wild().pages();
                yield new long[] {pages.stream().filter(pg -> r.lore.contains(pg.id())).count(), Math.max(1, pages.size())};
            }
            case LEVEL -> new long[] {r.level, t.count()};
            case ORES_MINED -> new long[] {r.oresMined, t.count()};
        };
    }

    public static boolean earned(ServerPlayer p, Title t) {
        long[] pr = progress(p, t);
        return pr[0] >= pr[1];
    }

    /** Every few seconds: newly earned titles are saved and announced. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % CHECK_TICKS != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) check(p);
    }

    /** Saves and announces titles the player has just earned. Returns how many were new. */
    public static int check(ServerPlayer p) {
        PlayerRecord r = record(p);
        int fresh = 0;
        for (Title t : settings().titles()) {
            if (r.titles.contains(t.id()) || !earned(p, t)) continue;
            r.titles.add(t.id());
            fresh++;
            p.sendSystemMessage(Component.literal("★ New title: ").withStyle(ChatFormatting.GOLD)
                    .append(styled(t))
                    .append(Component.literal(" (" + t.desc() + ") ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal("[Wear it]").withStyle(s -> s.withColor(ChatFormatting.GREEN)
                            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/kingdom titles wear " + t.id()))
                            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Show it before your name"))))));
            p.playNotifySound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.6f, 1.2f);
        }
        if (fresh > 0) KingdomData.get(p.server).setDirty();
        // a title that no longer exists in the settings is taken off
        if (!r.title.isEmpty() && settings().title(r.title) == null) wear(p, "");
        return fresh;
    }

    private static MutableComponent styled(Title t) {
        ChatFormatting color = ChatFormatting.getByName(t.color());
        return Component.literal(t.name()).withStyle(color == null ? ChatFormatting.GOLD : color);
    }

    /** Wears a title ("" for none). */
    public static Component wear(ServerPlayer p, String id) {
        PlayerRecord r = record(p);
        if (!id.isEmpty()) {
            Title t = settings().title(id);
            if (t == null) return Chat.error("No title called " + id + ".");
            if (!r.titles.contains(id)) return Chat.error("You haven't earned " + t.name() + " yet: " + t.desc() + ".");
        }
        r.title = id;
        KingdomData.get(p.server).setDirty();
        p.refreshDisplayName();
        p.refreshTabListName();
        ClientSync.sync(p, true);
        return id.isEmpty() ? Chat.info("You're wearing no title.")
                : Component.literal("You're now ").withStyle(ChatFormatting.GREEN).append(p.getDisplayName()).append(".");
    }

    /** "Lv 12 [Adventurer] Name" in chat, or "Lv 12 [Naga Slayer] Name" when a title is worn. The name stays plain. */
    public static void onNameFormat(PlayerEvent.NameFormat event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        MutableComponent prefix = prefix(p);
        if (prefix != null) event.setDisplayname(Component.empty().append(prefix).append(event.getDisplayname()));
    }

    /** ... and in the player list. */
    public static void onTabListName(PlayerEvent.TabListNameFormat event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        MutableComponent prefix = prefix(p);
        if (prefix == null) return;
        Component base = event.getDisplayName() != null ? event.getDisplayName() : p.getName();
        event.setDisplayName(Component.empty().append(prefix).append(base));
    }

    /**
     * "Lv 12 " in the level's rank colour (levels.json ranks, picked by the person 2026-12-18), then "[Adventurer] "
     * (the rank) or "[Naga Slayer] " when a title is worn.
     */
    @Nullable
    private static MutableComponent prefix(ServerPlayer p) {
        PlayerRecord r = KingdomData.get(p.server).player(p.getUUID());
        var rank = com.dominiontrademarketing.kingdomcore.data.Definitions.levels().rank(r.level);
        net.minecraft.network.chat.TextColor rc = net.minecraft.network.chat.TextColor.fromRgb(rank.color());
        MutableComponent out = Component.literal("Lv " + r.level + " ").withStyle(st -> st.withColor(rc));
        Title t = r.title.isEmpty() ? null : settings().title(r.title);
        MutableComponent tag = t != null ? styled(t) : Component.literal(rank.name()).withStyle(st -> st.withColor(rc));
        return out.append(Component.literal("[").withStyle(ChatFormatting.DARK_GRAY)).append(tag)
                .append(Component.literal("] ").withStyle(ChatFormatting.DARK_GRAY));
    }

    // ------------------------------------------------------------ the screen

    public static Component open(ServerPlayer p) {
        check(p);
        PlayerRecord r = record(p);
        TitleSettings s = settings();
        ClientSync.Dialog d = new ClientSync.Dialog("Titles and Collections", "minecraft:name_tag");
        d.subtitle("Earn titles, wear one before your name");
        d.greet("Collections pay coins as you gather. Titles come from bosses, hunts, events and finished collections.");
        d.chip("Titles: " + r.titles.size() + " / " + s.titles().size(), r.titles.isEmpty() ? "info" : "good");
        Title worn = r.title.isEmpty() ? null : s.title(r.title);
        d.chip("Wearing: " + (worn == null ? "none" : worn.name()), worn == null ? "info" : "good");

        d.section("Titles");
        if (worn != null) d.action("minecraft:barrier", "Wear no title", "Take " + worn.name() + " off", "kingdom titles wear none");
        for (Title t : s.titles()) {
            if (!r.titles.contains(t.id())) continue;
            if (t.id().equals(r.title)) d.info("minecraft:name_tag", t.name(), t.desc()).tag("Wearing");
            else d.action("minecraft:name_tag", t.name(), t.desc() + " · click to wear", "kingdom titles wear " + t.id());
        }
        for (Title t : s.titles()) {
            if (r.titles.contains(t.id())) continue;
            long[] pr = progress(p, t);
            String how = pr[1] > 1 ? t.desc() + " (" + Math.min(pr[0], pr[1]) + " / " + pr[1] + ")" : t.desc();
            d.locked("minecraft:paper", t.name(), how);
        }

        d.section("Collections");
        for (Collection c : s.collections()) {
            long have = r.collected.getOrDefault(c.id(), 0L);
            int tier = c.tier(have);
            int next = c.next(have);
            String label = c.name() + " · tier " + tier + " / " + c.tiers().length;
            String detail = next < 0 ? "Complete! " + have + " collected" : have + " / " + next + " for the next tier (+" + c.coins()[tier] + " coins)";
            d.locked(c.icon(), label, detail);
        }
        d.close("Done");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    // ------------------------------------------------------------ self test

    public static String selfTest(ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        KingdomData data = KingdomData.get(hero.server);
        PlayerRecord r = data.player(hero.getUUID());
        TitleSettings s = settings();
        var savedCollected = new java.util.LinkedHashMap<>(r.collected);
        var savedTitles = new java.util.LinkedHashSet<>(r.titles);
        var savedClears = new java.util.LinkedHashSet<>(r.bossClears);
        String savedTitle = r.title;
        int savedEvents = r.eventsWon, savedChests = r.chestsEarned;
        try {
            if (s.titles().isEmpty() || s.collections().isEmpty()) return "FAIL no titles or collections loaded";
            // every target exists
            for (Title t : s.titles()) {
                switch (t.type()) {
                    case BOSS -> { if (Definitions.dungeon(t.target()) == null) bad.add(t.id() + ": no dungeon " + t.target()); }
                    case KILL -> {
                        if (BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.tryParse(t.target())).isEmpty()) bad.add(t.id() + ": no entity " + t.target());
                    }
                    case COLLECTION -> {
                        Collection c = s.collection(t.target());
                        if (c == null) bad.add(t.id() + ": no collection " + t.target());
                        else if (t.count() > c.tiers().length) bad.add(t.id() + ": collection has only " + c.tiers().length + " tiers");
                    }
                    default -> {}
                }
            }
            for (Collection c : s.collections()) {
                for (String item : c.items()) {
                    if (item.startsWith("#")) continue;
                    if (BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(item)).isEmpty()) bad.add(c.id() + ": no item " + item);
                }
            }
            r.collected.clear();
            r.titles.clear();
            r.title = "";
            r.bossClears.clear();
            r.eventsWon = 0;
            r.chestsEarned = 0;

            // collections: tiers pay once each, thrown items don't count
            Collection bones = s.collection("bones");
            if (bones == null) return "FAIL no bones collection";
            long coins = r.coins;
            collected(hero, null, net.minecraft.world.item.Items.BONE, bones.tiers()[0] - 1);
            if (r.coins != coins) bad.add("paid before reaching a tier");
            collected(hero, null, net.minecraft.world.item.Items.BONE, 1);
            if (r.coins - coins != bones.coins()[0]) bad.add("tier 1 paid " + (r.coins - coins) + ", expected " + bones.coins()[0]);
            coins = r.coins;
            collected(hero, null, net.minecraft.world.item.Items.DIRT, 500);
            if (r.collected.getOrDefault("bones", 0L) != bones.tiers()[0]) bad.add("dirt counted as bones");
            ItemEntity thrown = new ItemEntity(hero.level(), hero.getX(), hero.getY(), hero.getZ(), new ItemStack(net.minecraft.world.item.Items.BONE, 64));
            thrown.setThrower(hero);
            collected(hero, thrown, net.minecraft.world.item.Items.BONE, 64);
            thrown.discard();
            if (r.collected.getOrDefault("bones", 0L) != bones.tiers()[0]) bad.add("bones the player threw down counted");
            Collection logs = s.collection("logs");
            if (logs != null) {
                collected(hero, null, net.minecraft.world.item.Items.SPRUCE_LOG, 3);
                if (r.collected.getOrDefault("logs", 0L) != 3) bad.add("log tag didn't count spruce logs");
            }
            // every tier at once: each pays
            long big = bones.tiers()[bones.tiers().length - 1];
            coins = r.coins;
            collected(hero, null, net.minecraft.world.item.Items.BONE, (int) big);
            int want = 0;
            for (int i = 1; i < bones.coins().length; i++) want += bones.coins()[i];
            if (r.coins - coins != want) bad.add("later tiers paid " + (r.coins - coins) + ", expected " + want);

            // titles: earned, announced once, worn in chat and the player list
            r.bossClears.add("naga");
            r.eventsWon = 5;
            int fresh = check(hero);
            if (!r.titles.contains("naga_slayer")) bad.add("Naga Slayer not earned after beating the Naga");
            if (!r.titles.contains("bonecollector")) bad.add("Bonecollector not earned after finishing Bones");
            if (!r.titles.contains("event_hero")) bad.add("Hero of the Wilds not earned after 5 events");
            if (r.titles.contains("champion")) bad.add("Champion earned with one boss beaten");
            if (fresh < 3) bad.add("only " + fresh + " new titles announced");
            if (check(hero) != 0) bad.add("titles announced twice");
            wear(hero, "champion");
            if (!r.title.isEmpty()) bad.add("wore a title that wasn't earned");
            wear(hero, "naga_slayer");
            if (!hero.getDisplayName().getString().matches("Lv \\d+ \\[Naga Slayer\\] .*")) bad.add("chat name is '" + hero.getDisplayName().getString() + "'");
            wear(hero, "");
            // with no title worn, the level rank takes its place ("Lv 3 [Wanderer] Name")
            String rank = com.dominiontrademarketing.kingdomcore.data.Definitions.levels().rank(r.level).name();
            if (hero.getDisplayName().getString().contains("Naga Slayer")) bad.add("title still shown after taking it off");
            if (!hero.getDisplayName().getString().contains("[" + rank + "]")) bad.add("rank not shown with no title: '" + hero.getDisplayName().getString() + "'");
            open(hero);
        } finally {
            r.collected.clear();
            r.collected.putAll(savedCollected);
            r.titles.clear();
            r.titles.addAll(savedTitles);
            r.bossClears.clear();
            r.bossClears.addAll(savedClears);
            r.title = savedTitle;
            r.eventsWon = savedEvents;
            r.chestsEarned = savedChests;
            hero.refreshDisplayName();
            data.setDirty();
        }
        return bad.isEmpty() ? "OK" : "FAIL " + bad;
    }
}
