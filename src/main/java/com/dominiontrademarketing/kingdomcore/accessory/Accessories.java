package com.dominiontrademarketing.kingdomcore.accessory;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.rules.AccessorySettings;
import com.dominiontrademarketing.kingdomcore.rules.Cooldowns;
import com.dominiontrademarketing.kingdomcore.rules.MiningSettings;
import com.dominiontrademarketing.kingdomcore.skills.Abilities;
import com.dominiontrademarketing.kingdomcore.skills.Skills;
import com.google.gson.JsonParser;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import top.theillusivec4.curios.api.CuriosApi;

/**
 * Accessories, like other RPGs (Diablo 4 amulet + 2 rings, Wynncraft rings/necklace, Terraria utility accessories),
 * kept lean: four Curios slots (2 rings, 1 amulet, 1 charm).
 * <ul>
 * <li><b>Class ring</b> (Jeweler, Lv 15): bends two or three of your class's skills. Only one counts.</li>
 * <li><b>Gem rings</b> (Jeweler): silver band + a cut gem; the gem's armor-socket stat x1.5. Upgraded in place.</li>
 * <li><b>Valor Amulet</b> (Blacksmith): grows one gear-ladder tier at a time (+health, +damage).</li>
 * <li><b>Charms</b> (one per town NPC): quality of life for one activity, swapped freely.</li>
 * </ul>
 * Numbers in kingdom_settings/accessories.json (Draft). No mana or stamina bars: skills keep cooldowns.
 * Stats are applied as transient player modifiers each second, so nothing depends on Curios item hooks.
 */
public final class Accessories {
    private Accessories() {}

    private static AccessorySettings settings;

    /** Accessory numbers (read from the mod jar, so tooltips on the client see the same text). */
    public static AccessorySettings settings() {
        if (settings == null) {
            String path = "/data/" + KingdomCore.MODID + "/kingdom_settings/accessories.json";
            try (InputStream in = Accessories.class.getResourceAsStream(path)) {
                if (in == null) throw new IllegalStateException("Missing " + path);
                settings = AccessorySettings.fromJson(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (IOException e) {
                throw new IllegalStateException("Can't read " + path, e);
            }
        }
        return settings;
    }

    public static final String QUALITY_TAG = "kc_ring_quality";
    public static final String TIER_TAG = "kc_amulet_tier";
    static final int JADE_TICKS = 100;

    public static void register(IEventBus modBus) {
        AccessoryItems.register(modBus);
        NeoForge.EVENT_BUS.addListener(Accessories::onIncomingDamage);
        NeoForge.EVENT_BUS.addListener(Accessories::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(Accessories::onLogout);
        NeoForge.EVENT_BUS.addListener(AccessoryShop::onCommands);
    }

    // ------------------------------------------------------------ what's worn

    /** Boot check only: accessories treated as worn without a Curios slot, by player. */
    static final Map<UUID, List<ItemStack>> TEST_WORN = new HashMap<>();

    /** Our accessories this player wears (Curios slots), at most one class ring counted. */
    public static List<ItemStack> worn(ServerPlayer p) {
        List<ItemStack> test = TEST_WORN.get(p.getUUID());
        if (test != null) return test;
        List<ItemStack> out = new ArrayList<>();
        CuriosApi.getCuriosInventory(p).ifPresent(h -> h.findCurios(s -> s.getItem() instanceof AccessoryItems.AccessoryItem)
                .forEach(r -> out.add(r.stack())));
        return out;
    }

    static String id(ItemStack s) {
        return BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    static String path(ItemStack s) {
        return BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
    }

    /** True if this player wears the charm with this id ("misers_charm"). */
    public static boolean charm(ServerPlayer p, String charmId) {
        for (ItemStack s : worn(p)) if (path(s).equals(charmId)) return true;
        return false;
    }

    /** A charm's number from accessories.json, or {@code none} when the player doesn't wear it. */
    public static double charmValue(ServerPlayer p, String charmId, String key, double none) {
        return charm(p, charmId) ? settings().charm(key, none) : none;
    }

    /**
     * The class ring worn that works for this player's class, or null: the ring of their own class, or (for a spin-off
     * class with no ring of its own yet) a parent-class ring whose skills the spin-off kept with the same ids.
     */
    @Nullable
    public static AccessorySettings.ClassRing classRing(ServerPlayer p) {
        var cls = Skills.classOf(p);
        if (cls == null) return null;
        AccessorySettings.ClassRing own = settings().classRings().get(cls.id());
        for (ItemStack s : worn(p)) {
            AccessorySettings.ClassRing r = settings().classRingByItem(id(s));
            if (r == null) continue;
            if (r == own) return r;
            if (own == null && fits(cls, r)) return r;
        }
        return null;
    }

    /** True if this class has every skill the ring uses (spin-offs keep their parent's skill ids). */
    static boolean fits(com.dominiontrademarketing.kingdomcore.rules.ClassDefinition cls, AccessorySettings.ClassRing r) {
        if (cls.skill(r.trigger()) == null) return false;
        for (String b : r.boosted()) if (cls.skill(b) == null) return false;
        return r.cutSkill().isEmpty() || "*".equals(r.cutSkill()) || cls.skill(r.cutSkill()) != null;
    }

    public static int quality(ItemStack s) {
        CustomData cd = s.get(DataComponents.CUSTOM_DATA);
        return cd == null ? 0 : Math.max(0, Math.min(2, cd.copyTag().getInt(QUALITY_TAG)));
    }

    public static int tier(ItemStack s) {
        CustomData cd = s.get(DataComponents.CUSTOM_DATA);
        return cd == null ? 1 : Math.max(1, cd.copyTag().getInt(TIER_TAG));
    }

    @Nullable
    static String gemOf(ItemStack s) {
        String p = path(s);
        return p.endsWith("_ring") && MiningSettings.GEMS.contains(p.substring(0, p.length() - 5)) ? p.substring(0, p.length() - 5) : null;
    }

    /** A gem ring's stat value: the gem's armor-socket value at the ring's quality, times stat_scale. */
    static double gemValue(String gem, int quality) {
        List<Double> vals = Definitions.mining().sockets().armor().get(gem);
        if (vals == null || vals.isEmpty()) return 0;
        // armor values are listed rough..royal; ring qualities start at polished
        double v = vals.get(Math.min(vals.size() - 1, quality + 1));
        return v * settings().gemRing().statScale();
    }

    static String gemStatText(String gem, double v) {
        String pts = (v == Math.floor(v)) ? String.valueOf((int) v) : String.format("%.1f", v);
        String pct = Math.round(v * 100) + "%";
        return switch (gem) {
            case "ruby" -> "+" + pts + " max health";
            case "sapphire" -> "+" + pts + " armor";
            case "topaz" -> "+" + pct + " move speed";
            case "jade" -> "heals " + pts + " health every " + (JADE_TICKS / 20) + "s";
            case "onyx" -> "+" + pts + " armor toughness";
            case "moonstone" -> "+" + pct + " mining speed";
            default -> "";
        };
    }

    /** Writes the stat line(s) of a gem ring or the amulet into its lore (the server knows the numbers). */
    public static void describe(ItemStack s) {
        List<Component> lines = new ArrayList<>();
        Style gold = Style.EMPTY.withColor(ChatFormatting.GOLD).withItalic(false);
        String gem = gemOf(s);
        if (gem != null) {
            int q = quality(s);
            String qn = AccessorySettings.RING_QUALITIES.get(q);
            lines.add(Component.literal(qn.substring(0, 1).toUpperCase() + qn.substring(1) + " " + gem + ": "
                    + gemStatText(gem, gemValue(gem, q))).withStyle(gold));
        } else if (id(s).equals(settings().amulet().item())) {
            int t = tier(s);
            AccessorySettings.Amulet a = settings().amulet();
            lines.add(Component.literal("Tier " + t + ": +" + fmt(a.healthPerTier() * t) + " max health, +"
                    + Math.round(a.damagePerTier() * t * 100) + "% damage").withStyle(gold));
        }
        if (!lines.isEmpty()) s.set(DataComponents.LORE, new ItemLore(lines));
    }

    static String fmt(double v) {
        return v == Math.floor(v) ? String.valueOf((int) v) : String.format("%.1f", v);
    }

    // ------------------------------------------------------------ stats (once a second)

    private static final ResourceLocation MOD_HEALTH = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "accessory_health");
    private static final ResourceLocation MOD_ARMOR = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "accessory_armor");
    private static final ResourceLocation MOD_TOUGH = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "accessory_toughness");
    private static final ResourceLocation MOD_SPEED = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "accessory_speed");
    private static final ResourceLocation MOD_MINING = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "accessory_mining");
    private static final ResourceLocation MOD_DAMAGE = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "accessory_damage");
    private static final ResourceLocation MOD_RIDER = ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "riders_charm");

    /** Stat totals from what's worn. */
    record Stats(double health, double armor, double toughness, double speed, double mining, double damage, double jade) {}

    static Stats stats(ServerPlayer p) {
        double health = 0, armor = 0, tough = 0, speed = 0, mining = 0, damage = 0, jade = 0;
        for (ItemStack s : worn(p)) {
            String gem = gemOf(s);
            if (gem != null) {
                double v = gemValue(gem, quality(s));
                switch (gem) {
                    case "ruby" -> health += v;
                    case "sapphire" -> armor += v;
                    case "topaz" -> speed += v;
                    case "jade" -> jade += v;
                    case "onyx" -> tough += v;
                    case "moonstone" -> mining += v;
                    default -> { }
                }
            } else if (id(s).equals(settings().amulet().item())) {
                int t = tier(s);
                health += settings().amulet().healthPerTier() * t;
                damage += settings().amulet().damagePerTier() * t;
            }
        }
        return new Stats(health, armor, tough, speed, mining, damage, jade);
    }

    private static void set(LivingEntity e, Holder<Attribute> attr, ResourceLocation id, double v, AttributeModifier.Operation op) {
        AttributeInstance inst = e.getAttribute(attr);
        if (inst == null) return;
        if (v == 0) inst.removeModifier(id);
        else inst.addOrUpdateTransientModifier(new AttributeModifier(id, v, op));
    }

    static void apply(ServerPlayer p) {
        Stats st = stats(p);
        set(p, Attributes.MAX_HEALTH, MOD_HEALTH, st.health(), AttributeModifier.Operation.ADD_VALUE);
        set(p, Attributes.ARMOR, MOD_ARMOR, st.armor(), AttributeModifier.Operation.ADD_VALUE);
        set(p, Attributes.ARMOR_TOUGHNESS, MOD_TOUGH, st.toughness(), AttributeModifier.Operation.ADD_VALUE);
        set(p, Attributes.MOVEMENT_SPEED, MOD_SPEED, st.speed(), AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        set(p, Attributes.BLOCK_BREAK_SPEED, MOD_MINING, st.mining(), AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        set(p, Attributes.ATTACK_DAMAGE, MOD_DAMAGE, st.damage(), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        if (p.getHealth() > p.getMaxHealth()) p.setHealth(p.getMaxHealth());
        if (st.jade() > 0 && p.tickCount % JADE_TICKS == 0 && p.getHealth() < p.getMaxHealth()) p.heal((float) st.jade());
        if (p.getVehicle() instanceof LivingEntity mount) {
            set(mount, Attributes.MOVEMENT_SPEED, MOD_RIDER, charmValue(p, "riders_charm", "rider_speed", 0),
                    AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        }
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % 20 != 7 || p.isSpectator()) return;
        apply(p);
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity().getVehicle() instanceof LivingEntity mount) {
            AttributeInstance inst = mount.getAttribute(Attributes.MOVEMENT_SPEED);
            if (inst != null) inst.removeModifier(MOD_RIDER);
        }
    }

    // ------------------------------------------------------------ class rings

    /** Called by Skills.use right after a skill fired and its cooldown started. */
    public static void afterUse(ServerPlayer p, String classId, String skillId) {
        AccessorySettings.ClassRing r = classRing(p);
        if (r == null || !r.trigger().equals(skillId)) return;
        Cooldowns cd = Skills.cooldowns(p.getUUID());
        if (r.cutSeconds() != 0 && cd != null) {
            if ("*".equals(r.cutSkill())) {
                var def = Skills.classOf(p);
                if (def != null) for (var s : def.skills()) if (!s.id().equals(skillId)) cd.shorten(s.id(), r.cutSeconds() * 20L);
            } else if (r.cutSeconds() < 0) {
                cd.reset(r.cutSkill());
            } else {
                cd.shorten(r.cutSkill(), r.cutSeconds() * 20L);
            }
        }
        if (r.effect() != null) {
            var key = ResourceLocation.tryParse(r.effect());
            var holder = key == null ? null : BuiltInRegistries.MOB_EFFECT.getHolder(key).orElse(null);
            if (holder != null) p.addEffect(new MobEffectInstance(holder, r.effectSeconds() * 20, r.effectAmplifier(), false, true));
        }
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.7f, 1.4f);
    }

    /** Damage multiplier for a skill hit by {@code p}: boosted skills of the worn class ring. */
    public static float skillMultiplier(ServerPlayer p, @Nullable String skillId) {
        if (skillId == null) return 1f;
        AccessorySettings.ClassRing r = classRing(p);
        return r != null && r.boosted().contains(skillId) ? (float) (1 + settings().classRing().boost()) : 1f;
    }

    private static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide() || !(event.getSource().getEntity() instanceof ServerPlayer p) || p == victim) return;
        float m = skillMultiplier(p, Abilities.currentSkill());
        if (m > 1f) event.setAmount(event.getAmount() * m);
    }

    static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    /** An item by id, or null. */
    @Nullable
    static Item item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null && BuiltInRegistries.ITEM.containsKey(rl) ? BuiltInRegistries.ITEM.get(rl) : null;
    }

    /** A fresh accessory stack with its stat lore. */
    static ItemStack make(Item item, int quality, int tier) {
        ItemStack s = new ItemStack(item);
        if (quality > 0) CustomData.update(DataComponents.CUSTOM_DATA, s, t -> t.putInt(QUALITY_TAG, quality));
        if (tier > 1) CustomData.update(DataComponents.CUSTOM_DATA, s, t -> t.putInt(TIER_TAG, tier));
        describe(s);
        return s;
    }
}
