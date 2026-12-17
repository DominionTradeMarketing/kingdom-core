package com.dominiontrademarketing.kingdomcore.combat;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Damage numbers and hit feedback, drawn by the client (client/CombatFxClient). Plain numbers go to the player who
 * hit; combo and stagger call-outs go to everyone nearby, so a party sees the Shatter. Heavy hits, combos and
 * staggers also give the hitter a small camera kick. Each player can turn numbers off with /kingdom combat numbers off.
 */
public final class CombatFx {
    public static final int NORMAL = 0, CRIT = 1, SKILL = 2, HEAVY = 3, COMBO = 4, STAGGER = 5, DODGE = 6;
    /** Added to the kind when the packet is about the receiver's own hit (camera kick). */
    public static final int MINE = 16;
    private static final String NUMBERS_OFF = "kingdom_core_numbers_off";
    private static final double CALLOUT_RANGE = 24;

    private CombatFx() {}

    static void hit(ServerPlayer p, LivingEntity victim, float amount, int kind, @Nullable String label) {
        if ("STAGGER!".equals(label) && (kind == NORMAL || kind == CRIT || kind == SKILL)) kind = STAGGER;
        double x = victim.getX(), y = victim.getY() + victim.getBbHeight() + 0.2, z = victim.getZ();
        boolean showNumbers = Combat.settings().damageNumbers() && numbersOn(p);
        // the hitter: their number (or just the kick and call-out if numbers are off)
        send(p, x, y, z, showNumbers ? amount : -1, kind | MINE, label == null ? "" : label);
        if (label == null) return;
        for (ServerPlayer other : p.serverLevel().players()) {
            if (other != p && other.distanceToSqr(victim) < CALLOUT_RANGE * CALLOUT_RANGE) send(other, x, y, z, -1, kind, label);
        }
    }

    /** A call-out over the player's own head, such as DODGED! */
    static void self(ServerPlayer p, String label, int kind) {
        send(p, p.getX(), p.getY() + p.getBbHeight() + 0.3, p.getZ(), -1, kind | MINE, label);
    }

    private static void send(ServerPlayer to, double x, double y, double z, float amount, int kind, String label) {
        KingdomPayloads.send(to, new KingdomPayloads.CombatFx(x, y, z, amount, kind, label));
    }

    // ------------------------------------------------------------ numbers on/off

    public static boolean numbersOn(ServerPlayer p) {
        return !p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getBoolean(NUMBERS_OFF);
    }

    public static Component setNumbers(ServerPlayer p, boolean on) {
        CompoundTag tag = p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        if (on) tag.remove(NUMBERS_OFF);
        else tag.putBoolean(NUMBERS_OFF, true);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG, tag);
        return Component.literal(on ? "Damage numbers on." : "Damage numbers off. Combo call-outs still show.").withStyle(ChatFormatting.GREEN);
    }

    static void onCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("kingdom").then(Commands.literal("combat")
                .executes(CombatFx::help)
                .then(Commands.literal("numbers")
                        .then(Commands.literal("on").executes(c -> toggle(c, true)))
                        .then(Commands.literal("off").executes(c -> toggle(c, false))))));
    }

    private static int toggle(CommandContext<CommandSourceStack> c, boolean on) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        c.getSource().sendSuccess(() -> setNumbers(p, on), false);
        return 1;
    }

    private static int help(CommandContext<CommandSourceStack> c) {
        c.getSource().sendSuccess(() -> Component.literal("""
                §6Combat§r
                §eTap Left Alt§r: dodge the way you're moving. Dodging a hit makes your next hit a strong Counter.
                §eSneak + full swing§r: heavy attack. Swords lunge, hammers and axes slam, daggers cut twice more.
                §eStagger§r: keep hitting an enemy to fill its bar. When it breaks it's stunned and takes extra damage.
                §eCombos§r: shatter frozen enemies with heavy hits, burst burning ones with burst skills.
                §7/kingdom combat numbers on|off§r"""), false);
        return 1;
    }
}
