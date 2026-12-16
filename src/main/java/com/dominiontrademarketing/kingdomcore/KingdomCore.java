package com.dominiontrademarketing.kingdomcore;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Kingdom Core: the one custom mod for the Kingdom Core server.
 * Step 1 is an empty mod that loads alongside Twilight Forest.
 */
@Mod(KingdomCore.MODID)
public class KingdomCore {
    public static final String MODID = "kingdom_core";
    public static final Logger LOGGER = LogUtils.getLogger();

    public KingdomCore(IEventBus modEventBus, ModContainer modContainer) {
        LOGGER.info("Kingdom Core loading");

        if (SmokeTest.isEnabled()) {
            NeoForge.EVENT_BUS.register(SmokeTest.class);
        }
    }
}
