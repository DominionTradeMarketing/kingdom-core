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
            return Chat.error("Your " + def.name() + " is recovering in town. Ready in " + Cooldowns.ticksToSeconds(record.companionReadyAt - now) + "s.");
        }
        removeEntity(player.server, player.getUUID());
        record.activeCompanion = id;
        record.companionOut = true;
        data.setDirty();
        CompanionEntity c = spawnNear(player, def);
        if (c != null) c.bark(player, def, "call", true);
        return Component.literal("Your " + def.name() + " (" + def.role() + ") is with you. ").withStyle(ChatFormatting.AQUA)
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
            String name = def != null ? def.name() : "companion";
            owner.sendSystemMessage(Chat.error("Your " + name + " was knocked out and went back to town. Call again in " + recall + "s."));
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
        m.addProperty("name", def.name());
        m.addProperty("companion", true);
        m.addProperty("icon", def.iconItem());
        m.addProperty("hp", Math.min(c.getMaxHealth(), Math.round(c.getHealth() * 2) / 2.0));
        m.addProperty("max", c.getMaxHealth());
        m.addProperty("status", c.status());
        return m;
    }

    /**
     * Companions page (Party tab, /kingdom companion): every companion, its role and what it does, where to get the ones
     * you don't have, and buttons to call one. Like a Guild Wars hero panel or FFXIV's Trust list.
     */
    public static void openScreen(ServerPlayer player) {
        PlayerRecord r = KingdomData.get(player.server).player(player.getUUID());
        ClientSync.Dialog d = new ClientSync.Dialog("Companions", "minecraft:totem_of_undying");
        d.tab("party");
        d.subtitle("Allies who fight beside you");
        d.chip("One out at a time: a person or an animal", "info").chip("G: call / send home", "info").chip("Fights what you fight", "good");
        CompanionEntity outNow = out(player);
        if (outNow != null && outNow.definition() != null) d.chip("Out: " + outNow.definition().name(), "good");
        d.section("Your companions");
        List<CompanionDefinition> locked = new ArrayList<>();
        for (CompanionDefinition def : Definitions.companions().values()) {
            if (!r.companions.contains(def.id())) {
                locked.add(def);
                continue;
            }
            int lv = r.companionLevel(def.id());
            boolean isOut = outNow != null && def.id().equals(outNow.companionId());
            String icon = def.iconItem();
            if (isOut) d.action(icon, def.name() + " \u00b7 " + kindLabel(def) + def.role() + " (out now)", def.summary() + " Click to send home.", "kingdom companion dismiss").tag("Out");
            else d.action(icon, "Call the " + def.name() + " \u00b7 " + kindLabel(def) + def.role(), def.summary(), "kingdom companion summon " + def.id())
                    .tag(lv > 1 ? "Lv " + lv : "Call");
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
                d.locked(def.iconItem(), def.name() + " \u00b7 " + kindLabel(def) + def.role(),
                        def.summary() + " " + where + ".");
            }
        }
        d.after("Companions attack what you hit, or what hits you, and stay near you. Train them at your kingdom's Barracks for more health and power.");
        d.after("If one is knocked out it goes back to town; call it again after a minute.");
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
