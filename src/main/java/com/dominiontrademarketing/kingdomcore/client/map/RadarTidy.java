package com.dominiontrademarketing.kingdomcore.client.map;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import com.dominiontrademarketing.kingdomcore.KingdomCore;

import net.neoforged.fml.loading.FMLPaths;

/**
 * Client only: turns the minimap's yellow dots off. Xaero's radar shows every friendly mob as a yellow dot, and the
 * town has dozens of villagers, golems and animals, so the minimap was covered in them (play test 2026-12-17). The
 * friends' Prism pack already ships tidy radar settings (tools/clientpack/files/config/xaero/minimap); this puts the
 * same file in place once on any other install (the vanilla launcher one too). Players stay white; animals,
 * villagers and dropped items are hidden. Version 2 (2026-12-18) also hides Xaero's red enemy dots: our own markers
 * (EnemyMinimapRenderer) show enemies instead, only those near your height. A new version is put in place once more.
 * The player's old file is kept beside it, and after this one time
 * their own changes in Xaero's radar settings are left alone. Xaero's may have read its settings already when this
 * runs, so the first time it can take one restart to show.
 */
final class RadarTidy {
    static final String RESOURCE = "/kingdom_core/xaero_radar_categories.json";

    private RadarTidy() {}

    static void apply() {
        try {
            Path config = FMLPaths.CONFIGDIR.get();
            Path marker = config.resolve("kingdom_core").resolve("xaero-radar-tidied-v2.txt");
            if (Files.exists(marker)) return;
            Path radar = config.resolve("xaero").resolve("minimap").resolve("default_radar_categories_client.json");
            try (InputStream in = RadarTidy.class.getResourceAsStream(RESOURCE)) {
                if (in == null) return;
                byte[] tidy = in.readAllBytes();
                Files.createDirectories(radar.getParent());
                if (Files.exists(radar) && !java.util.Arrays.equals(Files.readAllBytes(radar), tidy)) {
                    Files.copy(radar, radar.resolveSibling("default_radar_categories_client.before-kingdom-core.json"),
                            StandardCopyOption.REPLACE_EXISTING);
                }
                Path tmp = radar.resolveSibling(radar.getFileName() + ".tmp");
                Files.write(tmp, tidy);
                Files.move(tmp, radar, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, "Kingdom Core set Xaero's radar (version 2: friendly mobs and its own enemy dots hidden) once. Delete this file to do it again.\n");
            KingdomCore.LOGGER.info("Kingdom Core: Xaero's radar set to hide friendly mobs (once)");
        } catch (IOException | RuntimeException e) {
            KingdomCore.LOGGER.warn("Kingdom Core: couldn't tidy Xaero's radar settings", e);
        }
    }
}
