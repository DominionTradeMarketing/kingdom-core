package com.dominiontrademarketing.kingdomcore;

import org.slf4j.Logger;

import com.dominiontrademarketing.kingdomcore.classes.ClassManager;
import com.dominiontrademarketing.kingdomcore.classes.WarriorAbilities;
import com.dominiontrademarketing.kingdomcore.client.KingdomClient;
import com.dominiontrademarketing.kingdomcore.command.KingdomCommand;
import com.dominiontrademarketing.kingdomcore.companion.CompanionManager;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.dungeon.DungeonManager;
import com.dominiontrademarketing.kingdomcore.network.KingdomActionPayload;
import com.dominiontrademarketing.kingdomcore.npc.NpcManager;
import com.dominiontrademarketing.kingdomcore.quest.QuestManager;
import com.dominiontrademarketing.kingdomcore.registry.ModEntities;
import com.dominiontrademarketing.kingdomcore.town.TownBuilder;
import com.mojang.logging.LogUtils;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Kingdom Core: the one custom mod for the Kingdom Core server.
 * Step 2 (first playable loop): Warrior class, Naga dungeon, Cleric companion quest, Tavern Keeper NPC.
 */
@Mod(KingdomCore.MODID)
public class KingdomCore {
    public static final String MODID = "kingdom_core";
    public static final Logger LOGGER = LogUtils.getLogger();

    public KingdomCore(IEventBus modEventBus, ModContainer modContainer) {
        LOGGER.info("Kingdom Core loading");

        ModEntities.register(modEventBus);
        modEventBus.addListener(KingdomActionPayload::register);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            KingdomClient.init(modEventBus);
        }

        IEventBus bus = NeoForge.EVENT_BUS;
        bus.addListener(Definitions::onAddReloadListeners);
        bus.addListener(KingdomCommand::register);
        bus.addListener(NpcManager::onInteract);
        bus.addListener(NpcManager::onLightning);
        bus.addListener(NpcManager::onEntityJoin);
        bus.addListener(QuestManager::onLivingDeath);
        // Lowest priority so the inventory is only kept if nothing else cancelled the death (like a totem).
        bus.addListener(EventPriority.LOWEST, DungeonManager::onLivingDeath);
        bus.addListener(DungeonManager::onExperienceDrop);
        bus.addListener(DungeonManager::onClone);
        bus.addListener(DungeonManager::onRespawn);
        bus.addListener(DungeonManager::onLogin);
        bus.addListener(DungeonManager::onIncomingDamage);
        bus.addListener(DungeonManager::onEntityJoin);
        bus.addListener(KingdomCore::onLogout);
        bus.addListener(KingdomCore::onServerTick);
        bus.addListener(KingdomCore::onServerStopped);

        if (SmokeTest.isEnabled()) {
            bus.register(SmokeTest.class);
        }
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        NpcManager.tick(event.getServer());
        WarriorAbilities.tick(event.getServer());
        DungeonManager.tick(event.getServer());
        CompanionManager.tick(event.getServer());
        TownBuilder.tick(event.getServer());
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        DungeonManager.onLogout(event);
        if (event.getEntity() instanceof ServerPlayer player) {
            CompanionManager.onLogout(player);
            ClassManager.forget(player.getUUID());
        }
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        DungeonManager.reset();
        TownBuilder.reset();
    }
}
