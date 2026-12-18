package com.dominiontrademarketing.kingdomcore.kingdom;

import java.util.LinkedHashMap;
import java.util.Map;

import com.dominiontrademarketing.kingdomcore.data.Clan;
import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.rules.ProductionSettings;

import net.minecraft.server.MinecraftServer;

/**
 * Production: Farms, Lumber Yards, Mine Shafts, Crystal Pylons and Beast Roosts put goods into the clan stock
 * every real hour, offline too (up to max_hours after the server was down). Each Crystal Pylon adds a share.
 * The best Storehouse raises how much of each item the stock holds. Numbers: kingdom_settings/production.json.
 */
public final class Production {
    /** Runs once a minute. */
    private static final int INTERVAL_TICKS = 20 * 60;

    private Production() {}

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % INTERVAL_TICKS != 0) return;
        runAll(server, System.currentTimeMillis());
    }

    /** Runs production for every clan up to {@code now} (ms). Returns how many items were made in total. */
    public static int runAll(MinecraftServer server, long now) {
        KingdomData data = KingdomData.get(server);
        int total = 0;
        for (Clan clan : data.clans().values()) {
            total += run(clan, now);
            if (clan.producedCoins >= 100) {
                Kingdoms.tell(server, clan, net.minecraft.network.chat.Component.literal("Your Steward sold the kingdom's goods for "
                        + clan.producedCoins + " clan coins.").withStyle(net.minecraft.ChatFormatting.GOLD));
                clan.producedCoins = 0;
            }
        }
        if (!data.clans().isEmpty()) data.setDirty();
        return total;
    }

    /** Runs one clan's production up to {@code now}. Returns how many items were made. */
    public static int run(Clan clan, long now) {
        return run(clan, now, true);
    }

    /** Like {@link #run(Clan, long)}; {@code sell} false keeps everything in the stock (boot test). */
    static int run(Clan clan, long now, boolean sell) {
        ProductionSettings p = Definitions.production();
        double bonus = p.bonus(pylons(clan));
        int cap = p.cap(clan.levelOf("storehouse"));
        int total = 0;
        for (Clan.PlacedModule m : clan.modules) {
            Map<String, Double> rates = p.rates(m.module, m.level);
            if (rates.isEmpty()) continue;
            if (m.lastProduced <= 0 || m.lastProduced > now) {
                m.lastProduced = now;
                continue;
            }
            double hours = Math.min(p.maxHours(), (now - m.lastProduced) / 3_600_000.0);
            m.lastProduced = now;
            // a working Farmer, Forester, Miner or Beastkeeper doubles their building's output
            double b = (1 + bonus) * ClanNpcs.boost(clan, m.module) - 1;
            for (int n : ProductionSettings.produce(rates, hours, b, m.carry, clan.stock, cap).values()) total += n;
        }
        // goods no recipe needs go to market: the Steward sells them into the clan bank
        // (never what members put in by hand: storage/ClanStorage)
        long coins = sell ? com.dominiontrademarketing.kingdomcore.storage.ClanStorage.sellProduced(p.sell(), clan,
                net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer()) : 0;
        if (coins > 0) {
            clan.bank += coins;
            clan.producedCoins += coins;
        }
        return total;
    }

    static int pylons(Clan clan) {
        int n = 0;
        for (Clan.PlacedModule m : clan.modules) if (m.module.equals("crystal_pylon")) n++;
        return n;
    }

    /** What a module makes per hour right now (with the pylon bonus), for the Blueprint book. */
    public static Map<String, Double> perHour(Clan clan, Clan.PlacedModule m) {
        Map<String, Double> out = new LinkedHashMap<>();
        double mult = (1 + Definitions.production().bonus(pylons(clan))) * ClanNpcs.boost(clan, m.module);
        Definitions.production().rates(m.module, m.level).forEach((k, v) -> out.put(k, v * mult));
        return out;
    }

    /** "16 Wheat, 8 Carrot an hour", or empty when the module makes nothing. */
    public static String describe(Clan clan, Clan.PlacedModule m) {
        Map<String, Double> rates = perHour(clan, m);
        if (rates.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        rates.forEach((k, v) -> {
            if (sb.length() > 0) sb.append(", ");
            sb.append(v >= 10 || v == Math.floor(v) ? String.valueOf(Math.round(v)) : String.format(java.util.Locale.ROOT, "%.1f", v));
            sb.append(' ').append(ModuleBlocks.itemName(k));
        });
        sb.append(" an hour");
        long coins = Math.round(Definitions.production().coinsPerHour(rates));
        if (coins > 0) sb.append(" (the Steward sells it for about ").append(coins).append(" clan coins an hour)");
        return sb.toString();
    }
}
