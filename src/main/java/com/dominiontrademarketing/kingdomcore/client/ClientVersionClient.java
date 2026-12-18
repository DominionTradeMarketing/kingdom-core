package com.dominiontrademarketing.kingdomcore.client;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.update.ClientVersion;

import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/** Sends the server a hash of this client's Kingdom Core jar on join (see {@link ClientVersion}). */
public final class ClientVersionClient {
    private ClientVersionClient() {}

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ClientVersionClient::onLogin);
    }

    private static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        try {
            if (!event.getPlayer().connection.hasChannel(ClientVersion.Report.TYPE)) return; // an older server
            PacketDistributor.sendToServer(new ClientVersion.Report(ClientVersion.jarHash()));
        } catch (Exception e) {
            KingdomCore.LOGGER.debug("Couldn't send the Kingdom Core version", e);
        }
    }
}
