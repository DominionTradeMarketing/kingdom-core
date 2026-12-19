package com.dominiontrademarketing.kingdomcore.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps other mods' keys off the Kingdom Core keys. NeoForge fires every binding on a key, so Curios'
 * "open accessories" (G by default) also fired on the companion key. A key another mod still has on its
 * default is unbound when it lands on one of ours; the player finds it under Controls and can bind it to
 * anything, including the same key again: each key is only ever freed once (the list is kept in a file).
 */
public final class OtherModKeys {
    private static final Logger LOG = LoggerFactory.getLogger("kingdom_core/keys");
    private static final String OURS = "key.kingdom_core.";
    private static final Set<String> VANILLA_CATEGORIES = Set.of(
            "key.categories.movement", "key.categories.misc", "key.categories.multiplayer",
            "key.categories.gameplay", "key.categories.inventory", "key.categories.ui",
            "key.categories.creative");
    private static boolean done;

    private OtherModKeys() {}

    /** Runs once, on the first client tick (the saved options are loaded by then). */
    static void freeOnce() {
        if (done) return;
        done = true;
        Minecraft mc = Minecraft.getInstance();
        Path file = FMLPaths.CONFIGDIR.get().resolve("kingdom_core-freed-keys.txt");
        Set<String> freed = new TreeSet<>();
        try {
            if (Files.exists(file)) freed.addAll(Files.readAllLines(file));
        } catch (IOException e) {
            LOG.warn("could not read {}", file, e);
        }
        List<KeyMapping> now = new ArrayList<>();
        for (KeyMapping other : clashing(mc.options.keyMappings)) {
            if (!other.isDefault() || !freed.add(other.getName())) continue; // the player's own choice
            now.add(other);
        }
        if (now.isEmpty()) return;
        for (KeyMapping k : now) {
            LOG.info("KEY_FREED {} was on {}, a Kingdom Core key", k.getName(), k.getTranslatedKeyMessage().getString());
            k.setKey(InputConstants.UNKNOWN);
        }
        KeyMapping.resetMapping();
        mc.options.save();
        try {
            Files.write(file, freed);
        } catch (IOException e) {
            LOG.warn("could not write {}", file, e);
        }
    }

    /** Other mods' bindings that fire together with a Kingdom Core binding right now. */
    public static List<KeyMapping> clashing(KeyMapping[] all) {
        List<KeyMapping> out = new ArrayList<>();
        for (KeyMapping other : all) {
            if (other.isUnbound() || other.getName().startsWith(OURS) || VANILLA_CATEGORIES.contains(other.getCategory())) continue;
            for (KeyMapping ours : all) {
                if (ours.getName().startsWith(OURS) && !ours.isUnbound() && together(ours, other)) {
                    out.add(other);
                    break;
                }
            }
        }
        return out;
    }

    /**
     * Same key, same modifier, and both live in the same place. Stricter than KeyMapping.same, which also calls
     * M and Alt+M a clash: those don't fire together, and Xaero's map must keep M beside our Alt+M.
     */
    private static boolean together(KeyMapping a, KeyMapping b) {
        return a.getKey().equals(b.getKey()) && a.getKeyModifier() == b.getKeyModifier()
                && (a.getKeyConflictContext().conflicts(b.getKeyConflictContext())
                        || b.getKeyConflictContext().conflicts(a.getKeyConflictContext()));
    }
}
