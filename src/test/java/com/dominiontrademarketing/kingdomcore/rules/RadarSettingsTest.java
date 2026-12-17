package com.dominiontrademarketing.kingdomcore.rules;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/** The radar settings inside the mod (client/map/RadarTidy) must stay the same as the Prism pack's. */
class RadarSettingsTest {
    @Test
    void modCopyMatchesPack() throws Exception {
        byte[] pack = Files.readAllBytes(Path.of("tools/clientpack/files/config/xaero/minimap/default_radar_categories_client.json"));
        byte[] mod = Files.readAllBytes(Path.of("src/main/resources/kingdom_core/xaero_radar_categories.json"));
        assertArrayEquals(pack, mod, "copy tools/clientpack/files/config/xaero/minimap/default_radar_categories_client.json to src/main/resources/kingdom_core/xaero_radar_categories.json");
    }
}
