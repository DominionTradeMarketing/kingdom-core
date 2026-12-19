package com.dominiontrademarketing.kingdomcore.companion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.registry.ModEntities;
import com.dominiontrademarketing.kingdomcore.rules.CompanionDefinition;
import com.dominiontrademarketing.kingdomcore.rules.Cooldowns;
import com.dominiontrademarketing.kingdomcore.util.Chat;

import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Companions: own every one you unlock, one active at a time.
 * Knocked out companions go back to town and can be called again after a cooldown.
 */
public final class CompanionManager {
    /** Owner to the companion entity currently out. */
    private static final Map<UUID, UUID> OUT = new HashMap<>();

    private CompanionManager() {}

    public static Component unlock(ServerPlayer player, String companionId) {
        CompanionDefinition def = Definitions.companions().get(companionId);
        String name = def != null ? def.name() : companionId;
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        if (!record.companions.add(companionId)) {
            return Chat.info("You already have the " + name + ".");
        }
        if (record.activeCompanion.isEmpty()) record.activeCompanion = companionId;
        data.setDirty();
        Component msg = Component.literal("The " + name + " joins you! ").withStyle(ChatFormatting.AQUA);
        if (def != null && !def.summary().isEmpty()) {
            msg = msg.copy().append(Component.literal(def.role() + ": ").withStyle(ChatFormatting.GOLD))
                    .append(Component.literal(def.summary() + " ").withStyle(ChatFormatting.GRAY));
        }
        msg = msg.copy().append(Component.literal("Press G to call or send it home. ").withStyle(ChatFormatting.AQUA));
        return msg.copy().append(Chat.button("Call " + name, "/kingdom companion summon " + companionId, "Call your companion (G key)", ChatFormatting.GREEN))
                .append(" ").append(Chat.button("Companions", "/kingdom companion", "What each companion does", ChatFormatting.AQUA));
    }

    /** Makes {@code companionId} active (if given) and calls it out next to the player. */
    public static Component summon(ServerPlayer player, String companionId) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        String id = companionId == null || companionId.isEmpty() ? record.activeCompanion : companionId;
        if (id.isEmpty()) return Chat.error("You don't have a companion yet. Companions come from quests at the tavern.");
        if (!record.companions.contains(id)) return Chat.error("You haven't unlocked that companion.");
        CompanionDefinition def = Definitions.companions().get(id);
        if (def == null) return Chat.error("Companion " + id + " is missing its data file.");
        long now = player.server.overworld().getGameTime();
        if (now < record.companionReadyAt) {
            return Chat.error(your(record, def) + " is recovering in town. Ready in " + Cooldowns.ticksToSeconds(record.companionReadyAt - now) + "s.");
        }
        removeEntity(player.server, player.getUUID());
        record.activeCompanion = id;
        record.companionOut = true;
        data.setDirty();
        CompanionEntity c = spawnNear(player, def);
        if (c != null) c.bark(player, def, "call", true);
        return Component.literal(your(record, def) + " (" + def.role() + ") is with you. ").withStyle(ChatFormatting.AQUA)
                .append(Component.literal(def.summary()).withStyle(ChatFormatting.GRAY));
    }

    public static Component dismiss(ServerPlayer player) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        record.companionOut = false;
        data.setDirty();
        removeEntity(player.server, player.getUUID());
        return Chat.info("Your companion heads back to the tavern.");
    }

    /** Keybind: call the active companion if it's away, otherwise send it home. */
    public static Component toggle(ServerPlayer player) {
        PlayerRecord record = KingdomData.get(player.server).player(player.getUUID());
        return record.companionOut ? dismiss(player) : summon(player, "");
    }

    static void onKnockedOut(CompanionEntity companion) {
        UUID ownerId = companion.ownerId();
        if (ownerId == null || !(companion.level() instanceof ServerLevel level)) return;
        MinecraftServer server = level.getServer();
        UUID current = OUT.get(ownerId);
        if (current == null || !current.equals(companion.getUUID())) return;
        OUT.remove(ownerId);
        KingdomData data = KingdomData.get(server);
        PlayerRecord record = data.player(ownerId);
        CompanionDefinition def = Definitions.companions().get(companion.companionId());
        int recall = def != null ? def.recallSeconds() : 60;
        record.companionOut = false;
        record.companionReadyAt = server.overworld().getGameTime() + recall * 20L;
        data.setDirty();
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (owner != null) {
            String name = def != null ? your(record, def) : "Your companion";
            owner.sendSystemMessage(Chat.error(name + " was knocked out and went back to town. Call again in " + recall + "s."));
        }
    }

    /** Every second: make sure each player whose companion should be out has one next to them, in their dimension. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        KingdomData data = KingdomData.get(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PlayerRecord record = data.player(player.getUUID());
            if (!record.companionOut || player.isSpectator() || !player.isAlive()) continue;
            Entity existing = find(server, player.getUUID());
            if (existing != null && existing.isAlive() && existing.level() == player.level()) continue;
            CompanionDefinition def = Definitions.companions().get(record.activeCompanion);
            if (def == null) continue;
            removeEntity(server, player.getUUID());
            spawnNear(player, def);
        }
    }

    public static void onLogout(ServerPlayer player) {
        removeEntity(player.server, player.getUUID());
    }

    /**
     * Boot check: one companion per player. Calling twice leaves one; a stray copy (like the two Clerics in the
     * 2026-12-18 play test) removes itself on its next tick, and the real one stays. Returns problems, empty if none.
     */
    public static List<String> selfTestOnlyOne(ServerPlayer player, String companionId) {
        List<String> bad = new ArrayList<>();
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        r.companionReadyAt = 0;
        summon(player, companionId);
        summon(player, companionId);
        if (allOf(player).size() != 1) bad.add("calling twice left " + allOf(player).size() + " companions");
        CompanionDefinition def = Definitions.companions().get(companionId);
        CompanionEntity stray = ModEntities.COMPANION.get().create(player.serverLevel());
        if (def != null && stray != null) {
            stray.moveTo(player.getX() - 1, player.getY(), player.getZ() - 1, 0, 0);
            stray.setup(def, player);
            player.serverLevel().addFreshEntity(stray);
            stray.tick();
            if (!stray.isRemoved()) bad.add("a stray copy stayed");
            List<CompanionEntity> left = allOf(player);
            if (left.size() != 1) bad.add("after the stray copy: " + left.size() + " companions");
            CompanionEntity real = out(player);
            if (real == null) bad.add("the real companion went missing");
            else real.tick();
            if (out(player) == null) bad.add("the real companion removed itself");
        }
        dismiss(player);
        if (!allOf(player).isEmpty()) bad.add("still out after dismiss");
        return bad;
    }

    /** Whether this is the owner's one current companion. Any other copy removes itself on its next tick. */
    static boolean isCurrent(CompanionEntity c) {
        UUID owner = c.ownerId();
        return owner != null && c.getUUID().equals(OUT.get(owner));
    }

    /** Every companion entity of this owner in the player's world (should be at most one). */
    public static List<CompanionEntity> allOf(ServerPlayer player) {
        return new ArrayList<>(player.serverLevel().getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(CompanionEntity.class),
                e -> player.getUUID().equals(e.ownerId()) && !e.isRemoved()));
    }

    private static CompanionEntity spawnNear(ServerPlayer player, CompanionDefinition def) {
        ServerLevel level = player.serverLevel();
        // one companion per player: clear out any copy left behind before making the new one
        for (CompanionEntity old : allOf(player)) old.discard();
        // animals (Wolfhound, War Boar, ...) are their own entity type, drawn with their GeckoLib model
        CompanionEntity companion = def.animal() ? ModEntities.ANIMAL_COMPANION.get().create(level) : ModEntities.COMPANION.get().create(level);
        if (companion == null) return null;
        companion.moveTo(player.getX() + 1, player.getY(), player.getZ() + 1, player.getYRot(), 0);
        companion.setup(def, player);
        level.addFreshEntity(companion);
        OUT.put(player.getUUID(), companion.getUUID());
        return companion;
    }

    /** The companion out with this player, or null. */
    public static CompanionEntity out(ServerPlayer player) {
        return find(player.server, player.getUUID()) instanceof CompanionEntity c && c.isAlive() ? c : null;
    }

    /**
     * The companion's row for the party frame (like a party member: name, health, and what it's doing, such as
     * "Healing you"), or null when none is out.
     */
    public static JsonObject hud(ServerPlayer player) {
        CompanionEntity c = out(player);
        CompanionDefinition def = c == null ? null : c.definition();
        if (def == null) return null;
        JsonObject m = new JsonObject();
        m.addProperty("name", c.calledName());
        m.addProperty("companion", true);
        m.addProperty("icon", def.iconItem());
        m.addProperty("hp", Math.min(c.getMaxHealth(), Math.round(c.getHealth() * 2) / 2.0));
        m.addProperty("max", c.getMaxHealth());
        m.addProperty("status", c.status());
        return m;
    }

    // ------------------------------------------------------------ names and looks

    private static final int NAME_MAX = CompanionDefinition.NAME_MAX;

    /** What the owner calls this companion: the name they gave it, else its own ("Cleric"). */
    public static String nameOf(PlayerRecord record, CompanionDefinition def) {
        String custom = record.companionNames.get(def.id());
        return custom == null || custom.isEmpty() ? def.name() : custom;
    }

    /** Starts a sentence about it: "Biscuit" when it has a name, else "Your Wolfhound". */
    static String your(PlayerRecord record, CompanionDefinition def) {
        String custom = record.companionNames.get(def.id());
        return custom == null || custom.isEmpty() ? "Your " + def.name() : custom;
    }

    /** The owned companion {@code id}, or null (with nothing changed) when the player doesn't have it. */
    private static CompanionDefinition owned(PlayerRecord record, String id) {
        return record.companions.contains(id) ? Definitions.companions().get(id) : null;
    }

    /** Gives a companion a name. It shows on its name tag, the party frame, its lines and the menus. Free, any time. */
    public static Component rename(ServerPlayer player, String id, String typed) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        CompanionDefinition def = owned(record, id);
        if (def == null) return Chat.error("You don't have that companion.");
        String name = CompanionDefinition.cleanName(typed);
        if (name.isEmpty()) return Chat.error("Use letters and numbers for the name, up to " + NAME_MAX + " long.");
        record.companionNames.put(id, name);
        data.setDirty();
        refresh(player, record, def);
        openPage(player, id);
        return Component.literal("Your " + def.name() + " is now called " + name + ".").withStyle(ChatFormatting.AQUA);
    }

    /** Takes a companion's given name away again. */
    public static Component resetName(ServerPlayer player, String id) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        CompanionDefinition def = owned(record, id);
        if (def == null) return Chat.error("You don't have that companion.");
        record.companionNames.remove(id);
        data.setDirty();
        refresh(player, record, def);
        openPage(player, id);
        return Chat.info("It goes by " + def.name() + " again.");
    }

    /** Changes how a companion looks (a new outfit for a person, a new coat for an animal). Free, any time. */
    public static Component look(ServerPlayer player, String id, String lookId) {
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord record = data.player(player.getUUID());
        CompanionDefinition def = owned(record, id);
        if (def == null) return Chat.error("You don't have that companion.");
        CompanionDefinition.Look look = def.looks().get(lookId);
        if (look == null) return Chat.error("The " + def.name() + " has no look called " + lookId + ".");
        if (CompanionDefinition.CLASSIC.equals(lookId)) record.companionLooks.remove(id);
        else record.companionLooks.put(id, lookId);
        data.setDirty();
        refresh(player, record, def);
        openPage(player, id);
        return Component.literal(nameOf(record, def) + " now wears the " + look.name() + " look.").withStyle(ChatFormatting.AQUA);
    }

    /** If this companion is out right now, it changes in front of the player at once. */
    private static void refresh(ServerPlayer player, PlayerRecord record, CompanionDefinition def) {
        CompanionEntity c = out(player);
        if (c == null || !def.id().equals(c.companionId())) return;
        c.showLook(def.look(record.companionLooks.get(def.id())).texture());
        c.showName(player.getGameProfile().getName(), def, record.companionNames.get(def.id()), record.companionLevel(def.id()));
    }

    /**
     * Boot check for the Companions tab: a name and a look can be set on every companion, show on the one that is
     * out (name tag, party frame, skin or coat) at once and on the next call, and can be taken off again; a
     * companion you don't own can't be changed; every look's texture is in the jar. Returns problems, empty if none.
     */
    public static List<String> selfTestNamesAndLooks(ServerPlayer player) {
        List<String> bad = new ArrayList<>();
        KingdomData data = KingdomData.get(player.server);
        PlayerRecord r = data.player(player.getUUID());
        java.util.Set<String> hadCompanions = new java.util.LinkedHashSet<>(r.companions);
        Map<String, String> hadNames = new HashMap<>(r.companionNames), hadLooks = new HashMap<>(r.companionLooks);
        String hadActive = r.activeCompanion;
        r.companions.clear();
        r.companionNames.clear();
        r.companionLooks.clear();
        String anyId = Definitions.companions().keySet().stream().findFirst().orElse("");
        if (!anyId.isEmpty()) {
            rename(player, anyId, "Sneaky");
            look(player, anyId, CompanionDefinition.CLASSIC);
            if (!r.companionNames.isEmpty() || !r.companionLooks.isEmpty()) bad.add("changed a companion the player doesn't own");
        }
        for (CompanionDefinition def : Definitions.companions().values()) {
            String id = def.id();
            if (def.looks().size() < 2) bad.add(id + " has no second look");
            for (CompanionDefinition.Look look : def.looks().values()) {
                var tex = net.minecraft.resources.ResourceLocation.tryParse(look.texture());
                if (look.texture().isEmpty()) continue;
                if (tex == null) bad.add(id + " look " + look.id() + " has a bad texture name " + look.texture());
                else if (tex.getNamespace().equals("kingdom_core") && CompanionManager.class.getResource("/assets/kingdom_core/" + tex.getPath()) == null)
                    bad.add(id + " look " + look.id() + " texture missing " + tex);
            }
            r.companions.add(id);
            r.companionReadyAt = 0;
            summon(player, id);
            CompanionEntity c = out(player);
            if (c == null) {
                bad.add(id + " didn't come out");
                continue;
            }
            String first = shown(c);
            if (!c.calledName().equals(def.name())) bad.add(id + " starts with the name " + c.calledName());
            // a name: on the one that is out, on the party frame, in its menus, and still there on the next call
            rename(player, id, "  Sir   Bis\u00a7cuit!  ");
            if (!"Sir Biscuit".equals(r.companionNames.get(id))) bad.add(id + " name saved as " + r.companionNames.get(id));
            if (!"Sir Biscuit".equals(c.calledName())) bad.add(id + " out now isn't renamed: " + c.calledName());
            String tag = c.getCustomName() == null ? "" : c.getCustomName().getString();
            if (!tag.startsWith("Sir Biscuit") || !tag.contains(def.name())) bad.add(id + " name tag: " + tag);
            JsonObject hud = hud(player);
            if (hud == null || !"Sir Biscuit".equals(hud.get("name").getAsString())) bad.add(id + " party frame name: " + hud);
            if (rename(player, id, "!!!").getString().contains("now called")) bad.add(id + " took a name with no letters");
            if (!"Sir Biscuit".equals(r.companionNames.get(id))) bad.add(id + " lost its name to a bad one");
            // every look: on the one that is out at once
            for (CompanionDefinition.Look look : def.looks().values()) {
                look(player, id, look.id());
                String want = look.texture().isEmpty() ? first : look.texture();
                if (!shown(c).equals(want)) bad.add(id + " look " + look.id() + " shows " + shown(c));
            }
            String last = def.looks().keySet().stream().reduce((a, b) -> b).orElse(CompanionDefinition.CLASSIC);
            // called again: same name, same look
            summon(player, id);
            c = out(player);
            if (c == null) bad.add(id + " didn't come back");
            else {
                if (!"Sir Biscuit".equals(c.calledName())) bad.add(id + " forgot its name when called again");
                String want = def.look(last).texture().isEmpty() ? first : def.look(last).texture();
                if (!shown(c).equals(want)) bad.add(id + " forgot its look when called again: " + shown(c));
                look(player, id, "no_such_look");
                if (!shown(c).equals(want)) bad.add(id + " changed to a look that doesn't exist");
                look(player, id, CompanionDefinition.CLASSIC);
                resetName(player, id);
                if (!shown(c).equals(first)) bad.add(id + " didn't go back to its first look: " + shown(c));
                if (!c.calledName().equals(def.name())) bad.add(id + " kept the name after it was taken away");
            }
            if (r.companionNames.containsKey(id) || r.companionLooks.containsKey(id)) bad.add(id + " left a name or look saved after resetting");
            dismiss(player);
        }
        r.companions.clear();
        r.companions.addAll(hadCompanions);
        r.companionNames.putAll(hadNames);
        r.companionLooks.putAll(hadLooks);
        r.activeCompanion = hadActive;
        data.setDirty();
        return bad;
    }

    /** The skin (person) or coat (animal) a companion is drawn with right now. */
    private static String shown(CompanionEntity c) {
        return c instanceof AnimalCompanionEntity a ? a.texture() : c.skin();
    }

    // ------------------------------------------------------------ the Companions tab

    /** The item shown on the Companions tab and its pages. */
    private static final String TAB_ICON = "minecraft:goat_horn";

    /**
     * Companions tab of the Kingdom menu (beside Mounts; /kingdom companion): every companion you have, by the name
     * you gave it, and the ones still to find. Click one for its page: call it, name it, change its look. Like a
     * Guild Wars hero panel or FFXIV's Trust list.
     */
    public static void openScreen(ServerPlayer player) {
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        ClientSync.Dialog d = new ClientSync.Dialog("Companions", TAB_ICON);
        d.tab("companions");
        d.subtitle("Allies who fight beside you");
        d.chip("One out at a time", "info").chip("G: call / send home", "info");
        CompanionEntity outNow = out(player);
        if (outNow != null && outNow.definition() != null) d.chip("Out: " + outNow.calledName(), "good");
        d.section("Your companions");
        List<CompanionDefinition> locked = new ArrayList<>();
        for (CompanionDefinition def : Definitions.companions().values()) {
            if (!r.companions.contains(def.id())) {
                locked.add(def);
                continue;
            }
            int lv = r.companionLevel(def.id());
            boolean isOut = outNow != null && def.id().equals(outNow.companionId());
            d.action(def.iconItem(), title(r, def), "Call, name or change the look of your " + def.name() + ".", "kingdom companion page " + def.id())
                    .tag(isOut ? "Out" : lv > 1 ? "Lv " + lv : "Open");
        }
        if (r.companions.isEmpty()) d.line("You have no companions yet. Take the Wolfhound's quest at the Tavern to get your first one now, or beat the Naga for the Cleric.");
        if (!locked.isEmpty()) {
            d.section("Still to find");
            for (CompanionDefinition def : locked) {
                String where = "Tavern quest";
                for (var q : Definitions.quests().values()) {
                    if (!def.id().equals(q.rewardCompanion())) continue;
                    var boss = q.requiresBoss().isEmpty() ? null : Definitions.dungeons().get(q.requiresBoss());
                    where = "Tavern quest \"" + q.name() + "\"" + (boss != null ? ", after the " + boss.name() : "");
                }
                // only where to get it: what it does is on its page once you have it (a row holds 3 lines at most)
                d.locked(def.iconItem(), def.name() + " \u00b7 " + kindLabel(def) + def.role(), where + ".");
            }
        }
        d.after("Companions attack what you hit, or what hits you, and stay near you. Train them at your kingdom's Barracks for more health and power.");
        d.after("If one is knocked out it goes back to town; call it again after a minute.");
        d.close("Close");
        ClientSync.openDialog(player, d);
    }

    /** A companion's row title: "Biscuit \u00b7 Wolfhound \u00b7 Animal \u00b7 Hunter", or "Cleric \u00b7 Healer" with no given name. */
    private static String title(PlayerRecord r, CompanionDefinition def) {
        String custom = r.companionNames.get(def.id());
        String what = kindLabel(def) + def.role();
        return custom == null || custom.isEmpty() ? def.name() + " \u00b7 " + what : custom + " \u00b7 " + def.name() + " \u00b7 " + what;
    }

    /**
     * One companion's page (/kingdom companion page &lt;id&gt;): call it or send it home, give it a name, and pick its
     * look. Names and looks are free and change at once if it is out. Like the Mounts tab's coats.
     */
    public static void openPage(ServerPlayer player, String id) {
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        CompanionDefinition def = owned(r, id);
        if (def == null) {
            openScreen(player);
            return;
        }
        String custom = r.companionNames.getOrDefault(id, "");
        ClientSync.Dialog d = new ClientSync.Dialog(nameOf(r, def), def.iconItem());
        d.tab("companions");
        d.subtitle((custom.isEmpty() ? "" : def.name() + " \u00b7 ") + kindLabel(def) + def.role());
        int lv = r.companionLevel(id);
        if (lv > 1) d.chip("Lv " + lv, "info");
        CompanionEntity outNow = out(player);
        boolean isOut = outNow != null && id.equals(outNow.companionId());
        long wait = r.companionReadyAt - player.server.overworld().getGameTime();
        if (isOut) d.chip("Out with you", "good");
        else if (wait > 0 && id.equals(r.activeCompanion)) d.chip("Recovering: " + Cooldowns.ticksToSeconds(wait) + "s", "warn");
        d.line(def.summary());     // what it does, as text: too long for a row
        if (isOut) d.action("minecraft:red_bed", "Send home", "Back to the tavern until you call again (G key).", "kingdom companion dismiss");
        else d.action(TAB_ICON, "Call to your side", "Fights beside you until you send it home (G key).", "kingdom companion summon " + id).tag("Call");

        d.section("Name");
        // a command that ends in a space opens the chat with it typed in, ready for the name
        d.action("minecraft:name_tag", custom.isEmpty() ? "Give a name" : "Change the name",
                "Type a name and press Enter. Up to " + NAME_MAX + " letters. Free.", "kingdom companion name " + id + " ");
        if (!custom.isEmpty()) d.action("minecraft:paper", "Use \"" + def.name() + "\" again", "Takes the name " + custom + " away.", "kingdom companion unname " + id);

        d.section("Look");
        String wearing = def.look(r.companionLooks.get(id)).id();
        String lookIcon = def.animal() ? "minecraft:brush" : "minecraft:leather_chestplate";
        for (CompanionDefinition.Look look : def.looks().values()) {
            if (look.id().equals(wearing)) d.info(lookIcon, look.name(), nameOf(r, def) + " wears this now.").tag("Wearing");
            else d.action(lookIcon, look.name(), "Free \u00b7 change any time", "kingdom companion look " + id + " " + look.id());
        }
        d.after(isOut ? "Changes show on " + nameOf(r, def) + " right away." : "Call " + nameOf(r, def) + " to see the look in the world.");
        d.close("Close");
        ClientSync.openDialog(player, d);
    }

    /** "Animal · " before an animal's role in menus, so players see which allies are beasts. */
    private static String kindLabel(CompanionDefinition def) {
        return def.animal() ? "Animal \u00b7 " : "";
    }

    private static Entity find(MinecraftServer server, UUID owner) {
        UUID entityId = OUT.get(owner);
        if (entityId == null) return null;
        for (ServerLevel level : server.getAllLevels()) {
            Entity e = level.getEntity(entityId);
            if (e != null) return e;
        }
        return null;
    }

    private static void removeEntity(MinecraftServer server, UUID owner) {
        Entity e = find(server, owner);
        OUT.remove(owner);
        if (e != null) e.discard();
    }
}
