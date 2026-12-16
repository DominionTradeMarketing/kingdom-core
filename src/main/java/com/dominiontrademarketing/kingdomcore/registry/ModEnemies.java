package com.dominiontrademarketing.kingdomcore.registry;

import java.util.List;
import java.util.function.Supplier;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.enemy.Bloodthrall;
import com.dominiontrademarketing.kingdomcore.enemy.Duskblade;
import com.dominiontrademarketing.kingdomcore.enemy.EnemySpawns;
import com.dominiontrademarketing.kingdomcore.enemy.GreenwoodArcher;
import com.dominiontrademarketing.kingdomcore.enemy.GreenwoodWarden;
import com.dominiontrademarketing.kingdomcore.enemy.KingdomSlime;
import com.dominiontrademarketing.kingdomcore.enemy.MossbackTroll;
import com.dominiontrademarketing.kingdomcore.enemy.VampireNoble;
import com.dominiontrademarketing.kingdomcore.enemy.Werewolf;
import com.dominiontrademarketing.kingdomcore.enemy.Wilds;
import com.dominiontrademarketing.kingdomcore.enemy.Trolls;
import com.dominiontrademarketing.kingdomcore.enemy.Creatures;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Monster;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * World enemies (Draft roster in the enemies doc). Where they spawn: biome modifiers in
 * data/kingdom_core/neoforge/biome_modifier; how far from town: {@link EnemySpawns}.
 */
public final class ModEnemies {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, KingdomCore.MODID);

    // Forests and groves
    public static final DeferredHolder<EntityType<?>, EntityType<GreenwoodArcher>> GREENWOOD_ARCHER =
            monster("greenwood_archer", GreenwoodArcher::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<GreenwoodWarden>> GREENWOOD_WARDEN =
            monster("greenwood_warden", GreenwoodWarden::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<MossbackTroll>> MOSSBACK_TROLL =
            monster("mossback_troll", MossbackTroll::new, 1.5f, 2.4f);
    // Swamps, caves, mountains: slimes
    public static final DeferredHolder<EntityType<?>, EntityType<KingdomSlime.Bog>> BOG_SLIME =
            slime("bog_slime", KingdomSlime.Bog::new);
    public static final DeferredHolder<EntityType<?>, EntityType<KingdomSlime.Gloom>> GLOOM_SLIME =
            slime("gloom_slime", KingdomSlime.Gloom::new);
    public static final DeferredHolder<EntityType<?>, EntityType<KingdomSlime.Shale>> SHALE_SLIME =
            slime("shale_slime", KingdomSlime.Shale::new);
    // Caves and the deep
    public static final DeferredHolder<EntityType<?>, EntityType<Duskblade>> DUSKBLADE =
            monster("duskblade", Duskblade::new, 0.6f, 1.95f);
    // Night anywhere
    public static final DeferredHolder<EntityType<?>, EntityType<VampireNoble>> VAMPIRE_NOBLE =
            monster("vampire_noble", VampireNoble::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<Bloodthrall>> BLOODTHRALL =
            monster("bloodthrall", Bloodthrall::new, 0.6f, 1.8f);
    public static final DeferredHolder<EntityType<?>, EntityType<Werewolf>> WEREWOLF =
            monster("werewolf", Werewolf::new, 0.6f, 1.95f);

    // Batch 2 (round 2 art)
    public static final DeferredHolder<EntityType<?>, EntityType<Wilds.RoadBandit>> ROAD_BANDIT =
            monster("road_bandit", Wilds.RoadBandit::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<Wilds.TunnelGoblin>> TUNNEL_GOBLIN =
            monster("tunnel_goblin", Wilds.TunnelGoblin::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<Wilds.CarrionGhoul>> CARRION_GHOUL =
            monster("carrion_ghoul", Wilds.CarrionGhoul::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<Wilds.BogCrone>> BOG_CRONE =
            monster("bog_crone", Wilds.BogCrone::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<Wilds.GraveKnight>> GRAVE_KNIGHT =
            monster("grave_knight", Wilds.GraveKnight::new, 0.6f, 1.99f);
    public static final DeferredHolder<EntityType<?>, EntityType<Wilds.BoneCaller>> BONE_CALLER =
            monster("bone_caller", Wilds.BoneCaller::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<Wilds.SunCursed>> SUN_CURSED =
            monster("sun_cursed", Wilds.SunCursed::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<Wilds.WailingBanshee>> WAILING_BANSHEE =
            monster("wailing_banshee", Wilds.WailingBanshee::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<Wilds.BlizzardWraith>> BLIZZARD_WRAITH =
            monster("blizzard_wraith", Wilds.BlizzardWraith::new, 0.6f, 1.95f);
    public static final DeferredHolder<EntityType<?>, EntityType<KingdomSlime.Sand>> SAND_SLIME =
            slime("sand_slime", KingdomSlime.Sand::new);
    public static final DeferredHolder<EntityType<?>, EntityType<Trolls.HillTroll>> HILL_TROLL =
            monster("hill_troll", Trolls.HillTroll::new, 1.6f, 2.6f);
    public static final DeferredHolder<EntityType<?>, EntityType<Trolls.FrostTroll>> FROST_TROLL =
            monster("frost_troll", Trolls.FrostTroll::new, 1.7f, 2.9f);
    // Batch 2b creatures (GeckoLib)
    public static final DeferredHolder<EntityType<?>, EntityType<Creatures.Thornling>> THORNLING =
            monster("thornling", Creatures.Thornling::new, 0.7f, 0.9f);
    public static final DeferredHolder<EntityType<?>, EntityType<Creatures.MossWolf>> MOSS_WOLF =
            monster("moss_wolf", Creatures.MossWolf::new, 0.9f, 1.1f);
    public static final DeferredHolder<EntityType<?>, EntityType<Creatures.ThornBoar>> THORN_BOAR =
            monster("thorn_boar", Creatures.ThornBoar::new, 1.1f, 1.2f);
    public static final DeferredHolder<EntityType<?>, EntityType<Creatures.MarshWisp>> MARSH_WISP =
            monster("marsh_wisp", Creatures.MarshWisp::new, 0.5f, 0.6f);
    public static final DeferredHolder<EntityType<?>, EntityType<Creatures.MireGrabber>> MIRE_GRABBER =
            monster("mire_grabber", Creatures.MireGrabber::new, 1.0f, 1.0f);
    public static final DeferredHolder<EntityType<?>, EntityType<Creatures.CliffHarpy>> CLIFF_HARPY =
            monster("cliff_harpy", Creatures.CliffHarpy::new, 0.7f, 1.9f);
    public static final DeferredHolder<EntityType<?>, EntityType<Creatures.CrystalGolem>> CRYSTAL_GOLEM =
            monster("crystal_golem", Creatures.CrystalGolem::new, 1.6f, 2.6f);
    public static final DeferredHolder<EntityType<?>, EntityType<Creatures.DuneScorpion>> DUNE_SCORPION =
            monster("dune_scorpion", Creatures.DuneScorpion::new, 1.3f, 0.7f);
    public static final DeferredHolder<EntityType<?>, EntityType<Creatures.DuneBurrower>> DUNE_BURROWER =
            monster("dune_burrower", Creatures.DuneBurrower::new, 1.0f, 2.6f);
    public static final DeferredHolder<EntityType<?>, EntityType<Creatures.NightBat>> NIGHT_BAT =
            monster("night_bat", Creatures.NightBat::new, 0.5f, 0.5f);
    /** The hill troll's thrown rock. */
    public static final DeferredHolder<EntityType<?>, EntityType<Trolls.Boulder>> BOULDER =
            TYPES.register("boulder", () -> EntityType.Builder.<Trolls.Boulder>of(Trolls.Boulder::new, MobCategory.MISC)
                    .sized(0.5f, 0.5f).clientTrackingRange(4).updateInterval(10).build("boulder"));

    /** Every enemy type, for spawn eggs and the boot check. */
    public static List<Supplier<? extends EntityType<? extends Mob>>> all() {
        return List.of(GREENWOOD_ARCHER, GREENWOOD_WARDEN, MOSSBACK_TROLL, BOG_SLIME, GLOOM_SLIME, SHALE_SLIME,
                DUSKBLADE, VAMPIRE_NOBLE, BLOODTHRALL, WEREWOLF,
                ROAD_BANDIT, TUNNEL_GOBLIN, CARRION_GHOUL, BOG_CRONE, GRAVE_KNIGHT, BONE_CALLER, SUN_CURSED,
                WAILING_BANSHEE, BLIZZARD_WRAITH, SAND_SLIME, HILL_TROLL, FROST_TROLL,
                THORNLING, MOSS_WOLF, THORN_BOAR, MARSH_WISP, MIRE_GRABBER, CLIFF_HARPY, CRYSTAL_GOLEM, DUNE_SCORPION, DUNE_BURROWER, NIGHT_BAT);
    }

    private ModEnemies() {}

    private static <T extends Monster> DeferredHolder<EntityType<?>, EntityType<T>> monster(String id, EntityType.EntityFactory<T> factory, float w, float h) {
        return TYPES.register(id, () -> EntityType.Builder.of(factory, MobCategory.MONSTER)
                .sized(w, h)
                .clientTrackingRange(8)
                .build(id));
    }

    private static <T extends KingdomSlime> DeferredHolder<EntityType<?>, EntityType<T>> slime(String id, EntityType.EntityFactory<T> factory) {
        return TYPES.register(id, () -> EntityType.Builder.of(factory, MobCategory.MONSTER)
                .sized(0.52f, 0.52f)
                .eyeHeight(0.325f)
                .spawnDimensionsScale(4.0f)
                .clientTrackingRange(10)
                .build(id));
    }

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
        modBus.addListener(ModEnemies::onAttributes);
        modBus.addListener(EnemySpawns::onRegisterPlacements);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(GREENWOOD_ARCHER.get(), GreenwoodArcher.createAttributes().build());
        event.put(GREENWOOD_WARDEN.get(), GreenwoodWarden.createAttributes().build());
        event.put(MOSSBACK_TROLL.get(), MossbackTroll.createAttributes().build());
        event.put(BOG_SLIME.get(), Monster.createMonsterAttributes().build());
        event.put(GLOOM_SLIME.get(), Monster.createMonsterAttributes().build());
        event.put(SHALE_SLIME.get(), Monster.createMonsterAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR, 6.0).build());
        event.put(DUSKBLADE.get(), Duskblade.createAttributes().build());
        event.put(VAMPIRE_NOBLE.get(), VampireNoble.createAttributes().build());
        event.put(BLOODTHRALL.get(), Bloodthrall.createAttributes().build());
        event.put(WEREWOLF.get(), Werewolf.createAttributes().build());
        event.put(ROAD_BANDIT.get(), Wilds.RoadBandit.createAttributes().build());
        event.put(TUNNEL_GOBLIN.get(), Wilds.TunnelGoblin.createAttributes().build());
        event.put(CARRION_GHOUL.get(), Wilds.CarrionGhoul.createAttributes().build());
        event.put(BOG_CRONE.get(), Wilds.BogCrone.createAttributes().build());
        event.put(GRAVE_KNIGHT.get(), Wilds.GraveKnight.createAttributes().build());
        event.put(BONE_CALLER.get(), Wilds.BoneCaller.createAttributes().build());
        event.put(SUN_CURSED.get(), Wilds.SunCursed.createAttributes().build());
        event.put(WAILING_BANSHEE.get(), Wilds.WailingBanshee.createAttributes().build());
        event.put(BLIZZARD_WRAITH.get(), Wilds.BlizzardWraith.createAttributes().build());
        event.put(SAND_SLIME.get(), Monster.createMonsterAttributes().build());
        event.put(HILL_TROLL.get(), Trolls.HillTroll.createAttributes().build());
        event.put(FROST_TROLL.get(), Trolls.FrostTroll.createAttributes().build());
        event.put(THORNLING.get(), Creatures.Thornling.createAttributes().build());
        event.put(MOSS_WOLF.get(), Creatures.MossWolf.createAttributes().build());
        event.put(THORN_BOAR.get(), Creatures.ThornBoar.createAttributes().build());
        event.put(MARSH_WISP.get(), Creatures.MarshWisp.createAttributes().build());
        event.put(MIRE_GRABBER.get(), Creatures.MireGrabber.createAttributes().build());
        event.put(CLIFF_HARPY.get(), Creatures.CliffHarpy.createAttributes().build());
        event.put(CRYSTAL_GOLEM.get(), Creatures.CrystalGolem.createAttributes().build());
        event.put(DUNE_SCORPION.get(), Creatures.DuneScorpion.createAttributes().build());
        event.put(DUNE_BURROWER.get(), Creatures.DuneBurrower.createAttributes().build());
        event.put(NIGHT_BAT.get(), Creatures.NightBat.createAttributes().build());
    }
}
