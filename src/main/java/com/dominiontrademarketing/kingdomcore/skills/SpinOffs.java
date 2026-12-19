package com.dominiontrademarketing.kingdomcore.skills;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.rules.ClassDefinition;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * Spin-off classes (person 2026-12-17/18): full classes that keep a base class's core skills with a twist, picked at
 * the Class Master once unlocked (by level and a trial, a curse, a rare boss...). Every one is shown, locked, with
 * how to unlock it, so nothing is hidden. Unlocks last forever. The class files say what each one needs
 * ({@link ClassDefinition.Unlock}); this checks it, counts trials and keeps shared skills in step.
 */
public final class SpinOffs {
    private SpinOffs() {}

    /** One line of "how to unlock": text, done, and for counted parts how far along (have/need, need 0 if not counted). */
    public record Requirement(String text, boolean done, int have, int need) {}

    private static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    /** True if the player may pick {@code def}: base classes always, spin-offs once unlocked. */
    public static boolean unlocked(PlayerRecord r, ClassDefinition def) {
        return !def.spinOff() || r.classUnlocks.contains(def.id());
    }

    /** True if the player's current class is {@code classId}. */
    public static boolean is(ServerPlayer p, String classId) {
        return classId.equals(record(p).classId);
    }

    /** Has the player slain (or helped slay) this creature? Rare boss helpers count; so does the kill statistic. */
    public static boolean hasSlain(ServerPlayer p, PlayerRecord r, String entityId) {
        if (r.rareKills.contains(entityId)) return true;
        ResourceLocation rl = ResourceLocation.tryParse(entityId);
        var type = rl == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
        return type != null && p.getStats().getValue(Stats.ENTITY_KILLED.get(type)) > 0;
    }

    /** What {@code def} needs, part by part, for the Class Master screen and the unlock check. */
    public static List<Requirement> requirements(ServerPlayer p, ClassDefinition def) {
        PlayerRecord r = record(p);
        ClassDefinition.Unlock u = def.unlock();
        List<Requirement> out = new ArrayList<>();
        if (!def.spinOff()) return out;
        if (u.level() > 0) out.add(new Requirement("Reach level " + u.level(), r.level >= u.level(), Math.min(r.level, u.level()), u.level()));
        if (u.trialKills() > 0) {
            int have = Math.min(u.trialKills(), r.trialKills.getOrDefault(def.id(), 0));
            out.add(new Requirement(u.trialText().isEmpty() ? "Finish the trial" : u.trialText(), have >= u.trialKills(), have, u.trialKills()));
        }
        if (!u.curse().isEmpty()) {
            String name = com.dominiontrademarketing.kingdomcore.curse.Curses.title(u.curse()).toLowerCase(java.util.Locale.ROOT);
            out.add(new Requirement("Carry the " + name + " curse", u.curse().equals(r.curse), 0, 0));
        }
        if (!u.boss().isEmpty()) {
            out.add(new Requirement("Slay the " + (u.bossName().isEmpty() ? u.boss() : u.bossName()), hasSlain(p, r, u.boss()), 0, 0));
        }
        return out;
    }

    /** Unlocks every spin-off whose needs are all met, with a fanfare. Cheap; runs every few seconds. */
    public static void checkUnlocks(ServerPlayer p) {
        PlayerRecord r = record(p);
        for (ClassDefinition def : Definitions.classes().values()) {
            if (!def.spinOff() || r.classUnlocks.contains(def.id())) continue;
            List<Requirement> reqs = requirements(p, def);
            if (reqs.isEmpty() || !reqs.stream().allMatch(Requirement::done)) continue;
            unlock(p, r, def);
        }
    }

    static void unlock(ServerPlayer p, PlayerRecord r, ClassDefinition def) {
        if (!r.classUnlocks.add(def.id())) return;
        KingdomData.get(p.server).setDirty();
        com.dominiontrademarketing.kingdomcore.network.Toasts.show(p, "quest", "New class unlocked", def.name(),
                "Pick it at the Class Master", List.of());
        p.playNotifySound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.8f, 1.0f);
        p.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.TOTEM_OF_UNDYING,
                p.getX(), p.getY() + 1.0, p.getZ(), 60, 0.6, 0.9, 0.6, 0.35);
        p.sendSystemMessage(Component.literal("New class unlocked: " + def.name() + "! ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal(def.traitName().isEmpty() ? "" : def.traitName() + ": " + def.traitDescription() + " ")
                        .withStyle(ChatFormatting.GRAY))
                .append(Component.literal("Pick it at the Class Master. Skills you know as a "
                        + Definitions.classes().get(def.family()).name() + " carry over.").withStyle(ChatFormatting.YELLOW)));
        p.server.getPlayerList().broadcastSystemMessage(Component.literal(p.getGameProfile().getName() + " unlocked the "
                + def.name() + " class!").withStyle(ChatFormatting.GOLD), false);
    }

    /** Admin: unlock (with the fanfare) or lock a spin-off class for {@code p}. */
    public static Component adminSet(ServerPlayer p, String classId, boolean open) {
        ClassDefinition def = Definitions.classes().get(classId);
        if (def == null || !def.spinOff()) return com.dominiontrademarketing.kingdomcore.util.Chat.error(classId + " isn't a spin-off class.");
        PlayerRecord r = record(p);
        if (open) {
            if (r.classUnlocks.contains(classId)) return com.dominiontrademarketing.kingdomcore.util.Chat.info(def.name() + " is already unlocked.");
            unlock(p, r, def);
            return com.dominiontrademarketing.kingdomcore.util.Chat.info(def.name() + " unlocked.");
        }
        r.classUnlocks.remove(classId);
        KingdomData.get(p.server).setDirty();
        return com.dominiontrademarketing.kingdomcore.util.Chat.info(def.name() + " locked again.");
    }

    /** Every 5 seconds: unlock checks (level, curse and kill statistics change in many places). */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 100 != 37) return;
        AssassinSpinOffSkills.prune(server.getTickCount());
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            checkUnlocks(p);
            hintOnce(p);
        }
    }

    static final int HINT_LEVEL = 10;

    /**
     * One chat line, once per player, at level {@value #HINT_LEVEL}: your class has spin-off classes and the Class Master
     * shows how to earn them. Everything else (steps, progress) is on the locked class at the Class Master.
     */
    static void hintOnce(ServerPlayer p) {
        PlayerRecord r = record(p);
        if (r.spinOffHint || r.level < HINT_LEVEL || r.classId == null || r.classId.isEmpty()) return;
        String family = Definitions.family(r.classId);
        List<String> names = new ArrayList<>();
        for (ClassDefinition def : Definitions.classes().values()) {
            if (def.spinOff() && def.family().equals(family) && !r.classUnlocks.contains(def.id())) names.add(def.name());
        }
        r.spinOffHint = true;
        KingdomData.get(p.server).setDirty();
        if (names.isEmpty()) return;
        ClassDefinition base = Definitions.classes().get(family);
        p.sendSystemMessage(Component.literal("New paths: ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal("the " + (base == null ? "class" : base.name()) + " has spin-off classes you can earn: "
                        + String.join(" and ", names) + ". ").withStyle(ChatFormatting.YELLOW))
                .append(Component.literal("The Class Master (/classmaster) shows what each one needs.").withStyle(ChatFormatting.GRAY)));
    }

    /** A rare world boss died: everyone who helped remembers it (helpers get no kill statistic). */
    public static void onRareBossKilled(ServerPlayer p, String entityId) {
        if (record(p).rareKills.add(entityId)) KingdomData.get(p.server).setDirty();
        checkUnlocks(p);
    }

    /** Trials: an enemy finished by a skill of the trial's base class, once the level is reached, counts. */
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer p) || !Abilities.isSkillHit()) return;
        if (!Abilities.wasEnemy(event.getEntity())) return;
        PlayerRecord r = record(p);
        for (ClassDefinition def : Definitions.classes().values()) {
            ClassDefinition.Unlock u = def.unlock();
            if (!def.spinOff() || u.trialKills() <= 0 || r.classUnlocks.contains(def.id())) continue;
            if (!def.parent().equals(r.classId) || r.level < u.level()) continue;
            int have = r.trialKills.merge(def.id(), 1, Integer::sum);
            KingdomData.get(p.server).setDirty();
            if (have >= u.trialKills()) {
                checkUnlocks(p);
            } else if (have == 1) {
                p.sendSystemMessage(Component.literal(def.name() + " trial started: ").withStyle(ChatFormatting.GOLD)
                        .append(Component.literal((u.trialText().isEmpty() ? "finish the trial" : u.trialText()) + " (1/" + u.trialKills()
                                + "). The Class Master shows your progress.").withStyle(ChatFormatting.YELLOW)));
            } else if (have % 5 == 0) {
                p.displayClientMessage(Component.literal(def.name() + " trial: " + have + "/" + u.trialKills()).withStyle(ChatFormatting.GOLD), true);
            }
        }
    }

    /**
     * Keeps the skills a spin-off shares with its base class in step: bought in one, known in the other. So a Warrior
     * who becomes a Werewolf keeps Charge, and a Werewolf who learns Toughness has it as a Warrior too.
     */
    public static void syncFamily(PlayerRecord r, String classId) {
        String family = Definitions.family(classId);
        Set<String> base = r.skillsFor(family);
        // twice, so a skill bought in one spin-off reaches the base and then every other spin-off
        for (int pass = 0; pass < 2; pass++) for (ClassDefinition def : Definitions.classes().values()) {
            if (!def.spinOff() || !def.parent().equals(family)) continue;
            Set<String> own = r.skillsFor(def.id());
            for (ClassDefinition.Skill s : def.skills()) {
                if (s.from().isEmpty()) continue;
                if (base.contains(s.id())) own.add(s.id());
                else if (own.contains(s.id())) base.add(s.id());
            }
        }
    }

    /**
     * First time in a class with nothing on its keys: put the skills it already knows there, in the same keys the base
     * class had them on where possible, so a Warrior turned Werewolf isn't left with empty keys.
     */
    public static void fillEmptyKeys(PlayerRecord r, ClassDefinition def) {
        String[] slots = r.slotsFor(def.id());
        for (String s : slots) if (s != null && !s.isEmpty()) return;
        Set<String> owned = r.skillsFor(def.id());
        String[] base = r.slotsFor(def.family());
        for (int i = 0; i < slots.length && i < base.length; i++) {
            ClassDefinition.Skill s = base[i] == null ? null : def.skill(base[i]);
            if (s != null && s.active() && owned.contains(s.id())) slots[i] = s.id();
        }
        for (ClassDefinition.Skill s : def.skills()) {
            if (owned.contains(s.id())) com.dominiontrademarketing.kingdomcore.rules.SkillTree.autoEquip(slots, s);
        }
    }

    /** The base class's definition for {@code def} (itself for a base class). */
    @Nullable
    public static ClassDefinition familyDef(ClassDefinition def) {
        return Definitions.classes().get(def.family());
    }
}
