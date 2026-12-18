package com.dominiontrademarketing.kingdomcore.mining;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.rules.Cooldowns;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;
import com.dominiontrademarketing.kingdomcore.skills.Skills;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import top.theillusivec4.curios.api.CuriosApi;

/**
 * Class rings, made by the Jeweler from a flawless gem and silver, worn in the one Curios ring slot.
 * Each ring changes how two or three of its class's skills play (like a Diablo legendary aspect): one skill feeds
 * another, and a pair of skills hit harder. Gem stats stay in sockets; rings are about playstyle.
 * No mana or stamina bars (decided 2026-12-18): skills keep their cooldowns, rings bend them.
 * A ring only works for its own class (like set bonuses); anyone can wear one.
 * Rings never touch skill code: they hook in after a skill is used ({@link #afterUse}) and on skill hits.
 * Numbers are Draft.
 */
public final class Rings {
    private Rings() {}

    /** Player level needed to have a ring made (same as gear tier 4). */
    public static final int LEVEL = 15;
    public static final int SILVER = 2;
    public static final int COINS = 120;
    /** Extra damage for the ring's boosted skills. */
    public static final float BOOST = 0.25f;

    /**
     * One ring: its class, gem, item id, the trigger skill and what it does, and the skills it boosts.
     * {@code cutTicks} &gt; 0 shortens {@code cutSkill} ({@code "*"} = every other skill); -1 resets it.
     */
    public record Ring(String classId, String gem, String id, String name, String trigger, String cutSkill, int cutTicks,
            Set<String> boosted, String text) {}

    public static final Map<String, Ring> BY_CLASS = new LinkedHashMap<>();

    static {
        add(new Ring("warrior", "ruby", "warlords_band", "Warlord's Band", "charge", "cleave", -1, Set.of("cleave", "whirlwind"),
                "Charge makes Cleave ready at once. Cleave and Whirlwind hit 25% harder."));
        add(new Ring("assassin", "onyx", "nightglass_loop", "Nightglass Loop", "shadow_step", "", 0, Set.of("backstab", "execute"),
                "Shadow Step hides you for 2s. Backstab and Execute hit 25% harder."));
        add(new Ring("archer", "jade", "galeseeker_ring", "Galeseeker Ring", "roll", "*", 40, Set.of("piercing_shot", "arrow_rain"),
                "Roll takes 2s off your other skills. Piercing Shot and Arrow Rain hit 25% harder."));
        add(new Ring("mage", "sapphire", "stormcore_ring", "Stormcore Ring", "blink", "frost_nova", 60, Set.of("frost_nova", "blizzard"),
                "Blink takes 3s off Frost Nova. Frost Nova and Blizzard hit 25% harder."));
        add(new Ring("bastion", "topaz", "wardens_seal", "Warden's Seal", "taunt", "", 0, Set.of("shield_bash"),
                "Taunt gives you 4 absorption hearts for 8s. Shield Bash hits 25% harder."));
    }

    private static void add(Ring r) {
        BY_CLASS.put(r.classId(), r);
    }

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(KingdomCore.MODID);
    public static final Map<String, DeferredItem<Item>> ITEM = new LinkedHashMap<>();

    static {
        for (Ring r : BY_CLASS.values()) {
            ITEM.put(r.classId(), ITEMS.register(r.id(), () -> new RingItem(r)));
        }
    }

    /** A ring: one stack, rare, with what it does in its tooltip. */
    static final class RingItem extends Item {
        private final Ring ring;

        RingItem(Ring ring) {
            super(new Item.Properties().stacksTo(1).rarity(Rarity.RARE));
            this.ring = ring;
        }

        @Override
        public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
            String cls = ring.classId().substring(0, 1).toUpperCase() + ring.classId().substring(1);
            lines.add(Component.literal(cls + " ring · wear it in the ring slot").withStyle(ChatFormatting.GRAY));
            lines.add(Component.literal(ring.text()).withStyle(ChatFormatting.GOLD));
        }
    }

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        NeoForge.EVENT_BUS.addListener(Rings::onIncomingDamage);
    }

    // ------------------------------------------------------------ worn ring

    /** The ring this player wears that works for their class, or null. */
    @Nullable
    public static Ring worn(ServerPlayer p) {
        var cls = Skills.classOf(p);
        if (cls == null) return null;
        Ring r = BY_CLASS.get(cls.id());
        if (r == null) return null;
        Item item = ITEM.get(r.classId()).get();
        boolean on = CuriosApi.getCuriosInventory(p).map(h -> h.isEquipped(item)).orElse(false);
        return on || TEST_WEARING.contains(p.getUUID()) ? r : null;
    }

    /** Boot check only: players treated as wearing their class ring without a Curios slot. */
    static final Set<java.util.UUID> TEST_WEARING = new java.util.HashSet<>();

    /** Called by Skills.use right after a skill fired and its cooldown started. */
    public static void afterUse(ServerPlayer p, String classId, String skillId) {
        Ring r = worn(p);
        if (r == null || !r.classId().equals(classId) || !r.trigger().equals(skillId)) return;
        Cooldowns cd = Skills.cooldowns(p.getUUID());
        if (r.cutTicks() != 0 && cd != null) {
            if ("*".equals(r.cutSkill())) {
                var def = Skills.classOf(p);
                if (def != null) for (var s : def.skills()) if (!s.id().equals(skillId)) cd.shorten(s.id(), r.cutTicks());
            } else if (r.cutTicks() < 0) {
                cd.reset(r.cutSkill());
            } else {
                cd.shorten(r.cutSkill(), r.cutTicks());
            }
        }
        switch (r.classId()) {
            case "assassin" -> p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 40, 0, false, false));
            case "bastion" -> p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 160, 1, false, true));
            default -> { }
        }
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.7f, 1.4f);
    }

    /** Damage multiplier for a skill hit by {@code p}: 1 + BOOST for the ring's boosted skills. */
    public static float multiplier(ServerPlayer p, @Nullable String skillId) {
        if (skillId == null) return 1f;
        Ring r = worn(p);
        return r != null && r.boosted().contains(skillId) ? 1f + BOOST : 1f;
    }

    private static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide() || !(event.getSource().getEntity() instanceof ServerPlayer p) || p == victim) return;
        float m = multiplier(p, Abilities.currentSkill());
        if (m > 1f) event.setAmount(event.getAmount() * m);
    }

    // ------------------------------------------------------------ Jeweler

    private static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    static String gemId(Ring r) {
        return "kingdom_core:flawless_" + r.gem();
    }

    static final String SILVER_ID = "kingdom_core:silver_ingot";

    /** The Jeweler's ring row for the player's class. */
    static void jewelerRow(ServerPlayer p, ClientSync.Dialog d) {
        var cls = Skills.classOf(p);
        Ring r = cls == null ? null : BY_CLASS.get(cls.id());
        if (r == null) return;
        d.section("Class ring");
        String need = "1 " + Jeweler.name(gemId(r)) + " (have " + Jeweler.count(p, gemId(r)) + ") · " + SILVER + " Silver Ingots (have "
                + Jeweler.count(p, SILVER_ID) + ") · " + COINS + " coins";
        if (record(p).level < LEVEL) need = "From Lv " + LEVEL + " · " + need;
        d.action("kingdom_core:" + r.id(), "Make a " + r.name(), r.text() + "\n" + need, "kingdom jeweler ring");
    }

    /** Makes the player's class ring at the Jeweler. */
    public static Component make(ServerPlayer p) {
        if (!NpcManager.isNear(p, NpcManager.Role.JEWELER)) return Chat.error("Stand next to the " + NpcManager.Role.JEWELER.title() + ".");
        var cls = Skills.classOf(p);
        Ring r = cls == null ? null : BY_CLASS.get(cls.id());
        if (r == null) return Chat.error("Pick a class at the Class Master first.");
        PlayerRecord rec = record(p);
        if (rec.level < LEVEL) return Chat.error("Class rings are made from Lv " + LEVEL + ". You are Lv " + rec.level + ".");
        if (Jeweler.count(p, gemId(r)) < 1) {
            return Chat.error("A " + r.name() + " needs a " + Jeweler.name(gemId(r)) + ". Cut 3 polished ones into a flawless one here.");
        }
        if (Jeweler.count(p, SILVER_ID) < SILVER) return Chat.error("A " + r.name() + " needs " + SILVER + " Silver Ingots. Smelt silver ore.");
        if (rec.coins < COINS) return Chat.error("A " + r.name() + " costs " + COINS + " coins. You have " + rec.coins + ".");
        if (!Coins.spend(p, COINS)) return Chat.error("A " + r.name() + " costs " + COINS + " coins.");
        Jeweler.take(p, gemId(r), 1);
        Jeweler.take(p, SILVER_ID, SILVER);
        p.getInventory().placeItemBackInInventory(new ItemStack(ITEM.get(r.classId()).get()));
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1f, 1.2f);
        return Component.literal("Made a " + r.name() + ". Put it in the ring slot (inventory, Curios tab): " + r.text())
                .withStyle(ChatFormatting.GREEN);
    }

    // ------------------------------------------------------------ self test

    /** Boot check: every class has a ring, effects fire only when worn, the Jeweler takes the right price. */
    public static List<String> selfTest(ServerPlayer hero) {
        List<String> bad = new ArrayList<>();
        for (String c : List.of("warrior", "assassin", "archer", "mage", "bastion")) {
            if (!BY_CLASS.containsKey(c)) bad.add("no ring for " + c);
        }
        PlayerRecord rec = record(hero);
        String savedClass = rec.classId;
        if (Skills.classOf(hero) == null) rec.classId = "warrior";
        try {
            testWorn(hero, bad);
        } finally {
            rec.classId = savedClass;
        }
        return bad;
    }

    private static void testWorn(ServerPlayer hero, List<String> bad) {
        Ring r = BY_CLASS.get(Skills.classOf(hero).id());
        for (Ring ring : BY_CLASS.values()) {
            var cd = com.dominiontrademarketing.kingdomcore.data.Definitions.classes().get(ring.classId());
            if (cd == null) continue;
            if (cd.skill(ring.trigger()) == null) bad.add(ring.id() + ": no skill " + ring.trigger());
            for (String b : ring.boosted()) if (cd.skill(b) == null) bad.add(ring.id() + ": no skill " + b);
            if (!ring.cutSkill().isEmpty() && !"*".equals(ring.cutSkill()) && cd.skill(ring.cutSkill()) == null) {
                bad.add(ring.id() + ": no skill " + ring.cutSkill());
            }
        }
        String boosted = r.boosted().iterator().next();
        if (multiplier(hero, boosted) != 1f) bad.add("ring boost without a ring");
        TEST_WEARING.add(hero.getUUID());
        try {
            if (Math.abs(multiplier(hero, boosted) - (1f + BOOST)) > 1e-4) bad.add("ring boost wrong for " + boosted);
            if (multiplier(hero, null) != 1f) bad.add("ring boosted a plain hit");
        } finally {
            TEST_WEARING.remove(hero.getUUID());
        }
        PlayerRecord rec = record(hero);
        int savedLevel = rec.level;
        long savedCoins = rec.coins;
        try {
            hero.getInventory().clearContent();
            rec.level = LEVEL;
            rec.coins = COINS;
            Item gem = MiningContent.GEMS.get("flawless_" + r.gem()).get();
            hero.getInventory().add(new ItemStack(gem, 1));
            hero.getInventory().add(new ItemStack(MiningContent.SILVER_INGOT.get(), SILVER - 1));
            make(hero);
            if (hero.getInventory().countItem(ITEM.get(r.classId()).get()) != 0) bad.add("ring made without enough silver");
            hero.getInventory().add(new ItemStack(MiningContent.SILVER_INGOT.get(), 1));
            make(hero);
            if (hero.getInventory().countItem(ITEM.get(r.classId()).get()) != 1) bad.add("ring not made with gem, silver and coins");
            if (rec.coins != 0) bad.add("ring cost " + (COINS - rec.coins) + " coins, not " + COINS);
            if (hero.getInventory().countItem(gem) != 0 || hero.getInventory().countItem(MiningContent.SILVER_INGOT.get()) != 0) {
                bad.add("ring didn't use up the gem and silver");
            }
        } finally {
            rec.level = savedLevel;
            rec.coins = savedCoins;
            hero.getInventory().clearContent();
        }
    }
}
