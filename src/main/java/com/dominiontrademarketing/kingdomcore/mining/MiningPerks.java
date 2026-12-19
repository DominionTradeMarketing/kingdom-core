package com.dominiontrademarketing.kingdomcore.mining;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.dominiontrademarketing.kingdomcore.data.Definitions;
import com.dominiontrademarketing.kingdomcore.data.KingdomData;
import com.dominiontrademarketing.kingdomcore.data.PlayerRecord;
import com.dominiontrademarketing.kingdomcore.economy.Coins;
import com.dominiontrademarketing.kingdomcore.network.ClientSync;
import com.dominiontrademarketing.kingdomcore.network.KingdomPayloads;
import com.dominiontrademarketing.kingdomcore.rules.MiningSettings;
import com.dominiontrademarketing.kingdomcore.util.Chat;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * The feel of mining (part 2, after Hypixel's mining perks and RuneScape's rockertunities):
 * <ul>
 * <li>Ore Sense: right-click with a pickaxe at the air, nearby ores glow through walls for a few seconds.</li>
 * <li>Miner's Frenzy (from Prospector): sneak and right-click with a pickaxe at the air for a burst of Haste.</li>
 * <li>Vein mining: sneak while breaking an ore and the whole vein comes out (up to vein_max blocks).</li>
 * <li>Rich ore: 1 in 20 ore blocks sparkles (client/OreSenseClient) and drops double.</li>
 * <li>Geodes: some ores drop a geode, more from rich ones. The Jeweler cracks them.</li>
 * <li>Mining ranks: ores mined raise your rank, which pays coins once and adds perks (Ore Sense range, more geodes,
 * Frenzy, auto-smelt). Silk touch counts for nothing, so placing an ore back can't farm anything.</li>
 * </ul>
 * Numbers: kingdom_settings/mining.json "perks" (Draft).
 */
public final class MiningPerks {
    private MiningPerks() {}

    /** Set while a vein is being broken, so the blocks it breaks don't start veins of their own. */
    private static boolean inVein = false;
    /** When each player's Frenzy and Ore Sense are ready again (server game time, ticks). */
    private static final Map<UUID, Long> FRENZY_READY = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> SENSE_READY = new ConcurrentHashMap<>();

    static MiningSettings.Perks perks() {
        return Definitions.mining().perks();
    }

    static PlayerRecord record(ServerPlayer p) {
        return KingdomData.get(p.server).player(p.getUUID());
    }

    public static MiningSettings.Rank rank(ServerPlayer p) {
        return perks().rank(record(p).oresMined);
    }

    static boolean isOre(BlockState state) {
        return state.is(Tags.Blocks.ORES);
    }

    static boolean isPickaxe(ItemStack stack) {
        return stack.is(ItemTags.PICKAXES);
    }

    /** "ruby_ore" and "deepslate_ruby_ore" are one family, so a vein crossing into deepslate keeps going. */
    static String family(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).getPath().replace("deepslate_", "");
    }

    public static void forget(UUID id) {
        Gemforged.forget(id);
        FRENZY_READY.remove(id);
        SENSE_READY.remove(id);
    }

    public static void reset() {
        Gemforged.reset();
        FRENZY_READY.clear();
        SENSE_READY.clear();
        inVein = false;
    }

    // ------------------------------------------------------------ drops: count, rich, geodes, auto-smelt

    /** What auto-smelt turns raw metal into. */
    private static final Map<Item, Item> SMELT = Map.of(
            Items.RAW_IRON, Items.IRON_INGOT,
            Items.RAW_GOLD, Items.GOLD_INGOT,
            Items.RAW_COPPER, Items.COPPER_INGOT);

    private static Item smelted(Item raw) {
        if (raw == MiningContent.RAW_SILVER.get()) return MiningContent.SILVER_INGOT.get();
        if (raw == MiningContent.RAW_DEEPSTEEL.get()) return MiningContent.DEEPSTEEL_INGOT.get();
        return SMELT.get(raw);
    }

    public static void onBlockDrops(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof ServerPlayer p) || p.isCreative() || p.isSpectator()) return;
        BlockState state = event.getState();
        if (!isOre(state) || !isPickaxe(event.getTool())) return;
        List<ItemEntity> drops = event.getDrops();
        Item self = state.getBlock().asItem();
        // silk touch (or an ore that drops itself) earns nothing: otherwise placing it back would farm rich drops and ranks
        for (ItemEntity e : drops) if (e.getItem().is(self)) return;
        if (drops.isEmpty()) return;
        ServerLevel level = event.getLevel();
        BlockPos pos = event.getPos();
        MiningSettings.Perks perks = perks();
        PlayerRecord r = record(p);
        MiningSettings.Rank rank = perks.rank(r.oresMined);

        if (rank.autoSmelt()) {
            for (ItemEntity e : drops) {
                Item to = smelted(e.getItem().getItem());
                if (to != null) e.setItem(new ItemStack(to, e.getItem().getCount()));
            }
        }
        boolean rich = MiningSettings.rich(pos.getX(), pos.getY(), pos.getZ());
        if (rich) {
            List<ItemEntity> extra = new ArrayList<>();
            for (ItemEntity e : drops) extra.add(new ItemEntity(level, e.getX(), e.getY(), e.getZ(), e.getItem().copy()));
            drops.addAll(extra);
            level.sendParticles(ParticleTypes.WAX_ON, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 12, 0.35, 0.35, 0.35, 0.05);
            level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0f, 1.3f);
        }
        int oneIn = rich ? perks.richGeodeOneIn() : rank.geodeOneIn();
        if (Gemforged.fullSet(p)) oneIn = Math.max(1, oneIn / 2);
        if (p.getRandom().nextInt(Math.max(1, oneIn)) == 0) {
            drops.add(new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, new ItemStack(MiningContent.GEODE.get())));
            level.playSound(null, pos, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.BLOCKS, 1.0f, 0.9f);
            p.displayClientMessage(Component.literal("A geode! The Jeweler can crack it open.").withStyle(ChatFormatting.LIGHT_PURPLE), true);
        }
        // Mining also levels you a little (no banner: it would spam), so miners grow too (person 2026-12-18, fix #5).
        com.dominiontrademarketing.kingdomcore.level.Levels.addXp(p,
                Math.round(Definitions.levels().xp("ore", 4) * (rich ? 2 : 1)), null);
        countOre(p, 1);
    }

    /** Adds mined ores and pays any rank reached (once each). */
    static void countOre(ServerPlayer p, int n) {
        PlayerRecord r = record(p);
        long was = r.oresMined;
        r.oresMined += n;
        Gemforged.onOre(p, n);
        if (was == 0) {
            p.sendSystemMessage(Chat.info("Mining tip: right-click the air with a pickaxe to make nearby ores glow (Ore Sense). "
                    + "Sneak while breaking an ore to dig out the whole vein. More in /kingdom mining."));
        }
        MiningSettings.Perks perks = perks();
        int now = perks.rankIndex(r.oresMined);
        while (r.miningRank < now) {
            r.miningRank++;
            MiningSettings.Rank reached = perks.ranks().get(r.miningRank);
            p.sendSystemMessage(Component.literal("Mining rank up: " + reached.name() + "!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            p.sendSystemMessage(Chat.info(perkLine(reached, perks.ranks().get(r.miningRank - 1))));
            Coins.give(p, reached.coins(), "mining rank " + reached.name());
            com.dominiontrademarketing.kingdomcore.level.Levels.addXp(p,
                    (int) Math.round(Definitions.levels().xp("mining_rank", 150)), "Mining rank " + reached.name());
            p.level().playSound(null, p.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.8f, 1.2f);
        }
        KingdomData.get(p.server).setDirty();
    }

    /** What a new rank adds over the one before it, in one line. */
    static String perkLine(MiningSettings.Rank now, MiningSettings.Rank before) {
        List<String> parts = new ArrayList<>();
        if (now.senseRadius() > before.senseRadius()) parts.add("Ore Sense reaches " + now.senseRadius() + " blocks");
        if (now.geodeOneIn() < before.geodeOneIn()) parts.add("geodes 1 in " + now.geodeOneIn() + " ores");
        if (now.frenzy() && !before.frenzy()) parts.add("Miner's Frenzy unlocked (sneak + right-click with a pickaxe)");
        if (now.autoSmelt() && !before.autoSmelt()) parts.add("raw metal comes out smelted");
        return parts.isEmpty() ? "Keep digging!" : String.join(", ", parts) + ".";
    }

    // ------------------------------------------------------------ vein mining

    public static void onBreak(BlockEvent.BreakEvent event) {
        if (inVein || event.isCanceled() || !(event.getPlayer() instanceof ServerPlayer p) || p.isCreative() || !p.isShiftKeyDown()) return;
        BlockState state = event.getState();
        if (!isOre(state) || !isPickaxe(p.getMainHandItem()) || !p.hasCorrectToolForDrops(state)) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        List<BlockPos> vein = vein(level, event.getPos(), family(state.getBlock()), perks().veinMax() - 1);
        if (vein.isEmpty()) return;
        inVein = true;
        try {
            for (BlockPos pos : vein) p.gameMode.destroyBlock(pos);
        } finally {
            inVein = false;
        }
    }

    /** The other blocks of the vein touching {@code start} (corners count), nearest first, at most {@code max}. */
    static List<BlockPos> vein(ServerLevel level, BlockPos start, String family, int max) {
        List<BlockPos> out = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        seen.add(start);
        queue.add(start);
        while (!queue.isEmpty() && out.size() < max) {
            BlockPos at = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos n = at.offset(dx, dy, dz);
                        if (!seen.add(n) || !level.isLoaded(n)) continue;
                        BlockState s = level.getBlockState(n);
                        if (!isOre(s) || !family(s.getBlock()).equals(family)) continue;
                        out.add(n);
                        queue.add(n);
                        if (out.size() >= max) return out;
                    }
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------ Ore Sense and Miner's Frenzy

    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !isPickaxe(event.getItemStack()) || p.isSpectator()) return;
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) return;
        // only at the air, so a torch in the off hand still goes on walls
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getLookAngle().scale(p.blockInteractionRange()));
        if (p.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p)).getType() != HitResult.Type.MISS) return;
        Component msg = p.isShiftKeyDown() ? frenzy(p) : sense(p);
        if (msg != null) p.displayClientMessage(msg, true);
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
    }

    /** Lights up the ores around the player. Returns the action bar line. */
    public static Component sense(ServerPlayer p) {
        MiningSettings.Perks perks = perks();
        long now = p.serverLevel().getGameTime();
        long ready = SENSE_READY.getOrDefault(p.getUUID(), 0L);
        if (now < ready) return Chat.error("Ore Sense is ready in " + ((ready - now + 19) / 20) + "s.");
        int radius = senseRadius(p);
        List<int[]> ores = scan(p.serverLevel(), p.blockPosition(), radius, perks.senseMax());
        JsonObject json = new JsonObject();
        json.addProperty("seconds", perks.senseSeconds());
        JsonArray list = new JsonArray();
        for (int[] o : ores) {
            JsonArray a = new JsonArray();
            for (int v : o) a.add(v);
            list.add(a);
        }
        json.add("ores", list);
        KingdomPayloads.send(p, new KingdomPayloads.OreSense(json.toString()));
        SENSE_READY.put(p.getUUID(), now + perks.senseCooldown() * 20L);
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.9f, 1.0f);
        long rich = ores.stream().filter(o -> o[4] == 1).count();
        if (ores.isEmpty()) return Chat.info("Ore Sense: no ores within " + radius + " blocks.");
        return Component.literal("Ore Sense: " + ores.size() + " ore" + (ores.size() == 1 ? "" : "s") + (rich > 0 ? ", " + rich + " rich" : "")
                + " within " + radius + " blocks").withStyle(ChatFormatting.AQUA);
    }

    /** Ore Sense reach: the rank's, plus the Gemforged set bonus. */
    static int senseRadius(ServerPlayer p) {
        return rank(p).senseRadius() + (Gemforged.fullSet(p) ? Gemforged.SENSE_BONUS : 0)
                + (int) com.dominiontrademarketing.kingdomcore.accessory.Accessories.charmValue(p, "prospectors_charm", "prospector_sense", 0);
    }

    /** Ores within {@code radius} (a sphere), nearest first: {x, y, z, rgb, rich ? 1 : 0}. */
    static List<int[]> scan(ServerLevel level, BlockPos at, int radius, int max) {
        List<int[]> out = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dy * dy + dz * dz > radius * radius) continue;
                    m.set(at.getX() + dx, at.getY() + dy, at.getZ() + dz);
                    if (!level.isLoaded(m)) continue;
                    BlockState s = level.getBlockState(m);
                    if (!isOre(s)) continue;
                    out.add(new int[] {m.getX(), m.getY(), m.getZ(), color(s.getBlock()), MiningSettings.rich(m.getX(), m.getY(), m.getZ()) ? 1 : 0});
                }
            }
        }
        out.sort(java.util.Comparator.comparingInt(o -> (o[0] - at.getX()) * (o[0] - at.getX()) + (o[1] - at.getY()) * (o[1] - at.getY())
                + (o[2] - at.getZ()) * (o[2] - at.getZ())));
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    /** Outline colour for an ore, by its family. */
    static int color(Block block) {
        String f = family(block);
        if (f.contains("ruby")) return 0xFF3050;
        if (f.contains("sapphire")) return 0x4A7AFF;
        if (f.contains("topaz")) return 0xFFB020;
        if (f.contains("jade")) return 0x30D080;
        if (f.contains("onyx")) return 0xB090F0;
        if (f.contains("moonstone")) return 0xE0F0FF;
        if (f.contains("silver")) return 0xD8DCE4;
        if (f.contains("deepsteel")) return 0x7ADCFF;
        if (f.contains("diamond")) return 0x4AEDD9;
        if (f.contains("emerald")) return 0x17DD62;
        if (f.contains("gold")) return 0xFCEE4B;
        if (f.contains("iron")) return 0xD8AF93;
        if (f.contains("copper")) return 0xE77C56;
        if (f.contains("lapis")) return 0x345EC3;
        if (f.contains("redstone")) return 0xFF2020;
        if (f.contains("coal")) return 0x808080;
        return 0xFFFFFF;
    }

    /** Miner's Frenzy: a burst of Haste. Returns the action bar line. */
    public static Component frenzy(ServerPlayer p) {
        MiningSettings.Perks perks = perks();
        if (!rank(p).frenzy()) {
            MiningSettings.Rank first = perks.ranks().stream().filter(MiningSettings.Rank::frenzy).findFirst().orElse(null);
            return Chat.error(first == null ? "Miner's Frenzy is off." : "Miner's Frenzy unlocks at mining rank " + first.name() + " ("
                    + first.ores() + " ores).");
        }
        long now = p.serverLevel().getGameTime();
        long ready = FRENZY_READY.getOrDefault(p.getUUID(), 0L);
        if (now < ready) return Chat.error("Miner's Frenzy is ready in " + ((ready - now + 19) / 20) + "s.");
        p.addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, perks.frenzySeconds() * 20, perks.frenzyLevel() - 1, false, true, true));
        FRENZY_READY.put(p.getUUID(), now + perks.frenzyCooldown() * 20L);
        p.level().playSound(null, p.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 0.5f, 1.6f);
        return Component.literal("Miner's Frenzy! " + perks.frenzySeconds() + " seconds of fast digging.").withStyle(ChatFormatting.GOLD);
    }

    // ------------------------------------------------------------ the mining page

    /** The player's mining rank, progress and how-tos. */
    public static Component open(ServerPlayer p) {
        MiningSettings.Perks perks = perks();
        PlayerRecord r = record(p);
        MiningSettings.Rank rank = perks.rank(r.oresMined);
        MiningSettings.Rank next = perks.next(r.oresMined);
        ClientSync.Dialog d = new ClientSync.Dialog("Mining", "minecraft:iron_pickaxe");
        d.subtitle("Rank " + rank.name());
        d.chip(r.oresMined + " ores mined", "info");
        if (r.geodesCracked > 0) d.chip(r.geodesCracked + " geodes cracked", "info");
        d.line(next == null ? "Top rank. Nothing left to unlock: well dug!"
                : (next.ores() - r.oresMined) + " more ores to " + next.name() + ": " + perkLine(next, rank));
        d.line(Jeweler.whereToDig(p));
        d.section("How to");
        d.line("Ore Sense: right-click with a pickaxe at the air. Ores within " + rank.senseRadius() + " blocks glow through walls ("
                + perks.senseCooldown() + "s cooldown).");
        d.line("Vein mining: sneak while breaking an ore to dig out the whole vein.");
        d.line("Rich ore sparkles gold and drops double. Geodes drop 1 in " + rank.geodeOneIn() + " ores; the Jeweler cracks them.");
        d.line(rank.frenzy() ? "Miner's Frenzy: sneak + right-click with a pickaxe at the air for fast digging."
                : "Miner's Frenzy unlocks at a later rank.");
        if (rank.autoSmelt()) d.line("Raw metal comes out smelted.");
        d.close("Done");
        ClientSync.openDialog(p, d);
        return Component.empty();
    }

    // ------------------------------------------------------------ self test

    /**
     * Breaks real ore blocks with {@code hero} in the air near {@code center}: vein mining, rich ore doubling,
     * silk touch earning nothing, rank-ups paying once, auto-smelt, Ore Sense scan and cooldown, Frenzy gating.
     * Returns problems, empty when fine.
     */
    public static List<String> selfTest(ServerLevel level, ServerPlayer hero, BlockPos center) {
        List<String> bad = new ArrayList<>();
        KingdomData data = KingdomData.get(hero.server);
        PlayerRecord r = record(hero);
        long oresWas = r.oresMined;
        long contractDay = r.contractDay;
        int[] contractProgress = r.contractProgress.clone();
        int contractPaid = r.contractPaid;
        boolean contractChest = r.contractChest;
        int rankWas = r.miningRank;
        BlockPos base = center.offset(-10, 4, -10);
        List<BlockPos> placed = new ArrayList<>();
        BlockState ruby = MiningContent.ORES.get("ruby_ore").get().defaultBlockState();
        BlockState silver = MiningContent.ORES.get("silver_ore").get().defaultBlockState();
        Block rubyBlock = ruby.getBlock();
        java.util.function.BiConsumer<BlockPos, BlockState> place = (pos, st) -> {
            level.setBlock(pos, st, 3);
            placed.add(pos);
        };
        com.dominiontrademarketing.kingdomcore.land.Land.testEditor = hero.getUUID();
        try {
            for (BlockPos pos : BlockPos.betweenClosed(base, base.offset(8, 6, 8))) {
                if (!level.getBlockState(pos).isAir()) {
                    bad.add("mining test space at " + base.toShortString() + " isn't empty");
                    return bad;
                }
            }
            hero.getInventory().clearContent();
            hero.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
            r.oresMined = 0;
            r.miningRank = 0;
            String roughRuby = MiningSettings.gemId("ruby", "rough");

            // vein mining: sneak and break one of five, all five come out and all count
            hero.setShiftKeyDown(true);
            BlockPos v = base.offset(1, 1, 1);
            for (int i = 0; i < 5; i++) place.accept(v.offset(i, 0, i % 2), ruby);
            hero.gameMode.destroyBlock(v);
            int left = 0;
            for (int i = 0; i < 5; i++) if (level.getBlockState(v.offset(i, 0, i % 2)).is(rubyBlock)) left++;
            if (left != 0) bad.add("vein mining left " + left + " of 5 ores");
            if (r.oresMined != 5) bad.add("vein mining counted " + r.oresMined + " ores, expected 5");
            if (pick(level, v, 6, roughRuby) < 5) bad.add("vein mining dropped fewer than 5 rough rubies");
            // today's contracts are set up now: mark them all done, so a "mine gem ores" contract can't pay during the coin checks
            java.util.Arrays.fill(r.contractProgress, 1_000_000);

            // without sneaking only the one block breaks
            hero.setShiftKeyDown(false);
            BlockPos a = base.offset(1, 3, 1);
            place.accept(a, ruby);
            place.accept(a.east(), ruby);
            hero.gameMode.destroyBlock(a);
            if (!level.getBlockState(a.east()).is(rubyBlock)) bad.add("breaking an ore without sneaking broke its neighbour");
            level.setBlock(a.east(), Blocks.AIR.defaultBlockState(), 3);
            pick(level, a, 3, roughRuby);

            // rich ore drops double; plain ore drops one
            BlockPos rich = null;
            BlockPos plain = null;
            for (BlockPos pos : BlockPos.betweenClosed(base.offset(0, 5, 0), base.offset(8, 6, 8))) {
                boolean isRich = MiningSettings.rich(pos.getX(), pos.getY(), pos.getZ());
                if (isRich && rich == null) rich = pos.immutable();
                if (!isRich && plain == null) plain = pos.immutable();
            }
            if (rich == null || plain == null) {
                bad.add("no rich or no plain spot among 162 blocks (rich ore is 1 in " + MiningSettings.RICH_ONE_IN + ")");
            } else {
                place.accept(plain, ruby);
                hero.gameMode.destroyBlock(plain);
                long one = pick(level, plain, 2, roughRuby);
                place.accept(rich, ruby);
                hero.gameMode.destroyBlock(rich);
                long two = pick(level, rich, 2, roughRuby);
                if (one != 1 || two != 2) bad.add("plain ore dropped " + one + " and rich ore " + two + " rough rubies, expected 1 and 2");
            }

            // silk touch: the ore drops itself and earns nothing
            long before = r.oresMined;
            ItemStack silk = new ItemStack(Items.DIAMOND_PICKAXE);
            silk.enchant(level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                    .getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH), 1);
            hero.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, silk);
            BlockPos s = base.offset(4, 3, 4);
            place.accept(s, ruby);
            hero.gameMode.destroyBlock(s);
            if (r.oresMined != before) bad.add("silk touch counted an ore");
            if (pick(level, s, 2, BuiltInRegistries.ITEM.getKey(rubyBlock.asItem()).toString()) != 1) bad.add("silk touch didn't drop the ore block");
            hero.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));

            // rank up pays once
            MiningSettings.Perks perks = perks();
            MiningSettings.Rank second = perks.ranks().get(1);
            r.oresMined = second.ores() - 1;
            r.miningRank = 0;
            long coins = r.coins;
            BlockPos k = base.offset(6, 3, 6);
            place.accept(k, ruby);
            hero.gameMode.destroyBlock(k);
            if (r.miningRank != 1 || r.coins - coins != second.coins()) bad.add("reaching " + second.name() + " gave rank " + r.miningRank
                    + " and " + (r.coins - coins) + " coins, expected 1 and " + second.coins());
            coins = r.coins;
            place.accept(k, ruby);
            hero.gameMode.destroyBlock(k);
            if (r.coins != coins) bad.add("a second ore at the same rank paid " + (r.coins - coins) + " coins again");
            pick(level, k, 3, roughRuby);

            // auto-smelt from the first rank that has it
            MiningSettings.Rank smelter = perks.ranks().stream().filter(MiningSettings.Rank::autoSmelt).findFirst().orElse(null);
            if (smelter != null) {
                r.oresMined = smelter.ores();
                r.miningRank = perks.rankIndex(r.oresMined);
                BlockPos m = base.offset(2, 3, 6);
                place.accept(m, silver);
                hero.gameMode.destroyBlock(m);
                if (pick(level, m, 2, "kingdom_core:silver_ingot") < 1) bad.add(smelter.name() + " silver ore didn't come out as an ingot");
                pick(level, m, 2, "kingdom_core:raw_silver");
            }

            // Ore Sense finds placed ores, nearest first, with their colour; then cools down
            BlockPos o1 = base.offset(3, 2, 3);
            BlockPos o2 = base.offset(7, 2, 7);
            place.accept(o1, ruby);
            place.accept(o2, silver);
            List<int[]> found = scan(level, o1, 8, perks.senseMax());
            if (found.size() < 2 || found.get(0)[0] != o1.getX() || found.get(0)[1] != o1.getY() || found.get(0)[2] != o1.getZ()
                    || found.get(0)[3] != 0xFF3050) bad.add("Ore Sense scan didn't list the ruby first in red (" + found.size() + " found)");
            SENSE_READY.remove(hero.getUUID());
            String first = sense(hero).getString();
            String again = sense(hero).getString();
            if (first.contains("ready in") || !again.contains("ready in")) bad.add("Ore Sense cooldown wrong: '" + first + "' then '" + again + "'");

            // Frenzy: locked at the first rank, Haste once unlocked, then a cooldown
            hero.removeAllEffects();
            FRENZY_READY.remove(hero.getUUID());
            r.oresMined = 0;
            frenzy(hero);
            if (hero.hasEffect(MobEffects.DIG_SPEED)) bad.add("Miner's Frenzy worked at the first rank");
            r.oresMined = second.ores();
            frenzy(hero);
            if (!hero.hasEffect(MobEffects.DIG_SPEED)) bad.add("Miner's Frenzy gave no Haste at " + second.name());
            if (!frenzy(hero).getString().contains("ready in")) bad.add("Miner's Frenzy has no cooldown");

            // Gemforged set: ores store Crystal Charges, Ore Sense reaches further, low health turns charges into a shell
            int plainRadius = senseRadius(hero);
            hero.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Gemforged.HELMET.get()));
            hero.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(Gemforged.CHESTPLATE.get()));
            hero.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS, new ItemStack(Gemforged.LEGGINGS.get()));
            hero.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, new ItemStack(Gemforged.BOOTS.get()));
            Gemforged.forget(hero.getUUID());
            if (!Gemforged.fullSet(hero)) bad.add("wearing all 4 Gemforged pieces isn't a full set");
            countOre(hero, 3);
            if (Gemforged.charges(hero) != 3) bad.add("3 ores gave " + Gemforged.charges(hero) + " Crystal Charges, expected 3");
            countOre(hero, 40);
            if (Gemforged.charges(hero) != Gemforged.MAX_CHARGES) bad.add("charges went past the cap: " + Gemforged.charges(hero));
            if (senseRadius(hero) != plainRadius + Gemforged.SENSE_BONUS) bad.add("Gemforged set didn't widen Ore Sense");
            hero.setAbsorptionAmount(0);
            hero.setHealth(hero.getMaxHealth());
            if (Gemforged.shell(hero) != 0) bad.add("Crystal Shell fired at full health");
            hero.setHealth(2f);
            int shell = Gemforged.shell(hero);
            if (shell != Gemforged.MAX_CHARGES || hero.getAbsorptionAmount() < shell || Gemforged.charges(hero) != 0) bad.add("Crystal Shell gave "
                    + shell + " and left " + Gemforged.charges(hero) + " charges");
            countOre(hero, 2);
            if (Gemforged.shell(hero) != 0) bad.add("Crystal Shell has no cooldown");
            hero.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, ItemStack.EMPTY);
            countOre(hero, 1);
            if (Gemforged.fullSet(hero) || Gemforged.charges(hero) != 2) bad.add("charges grew without the full set");
            hero.removeEffect(MobEffects.ABSORPTION);
            hero.setHealth(hero.getMaxHealth());
            hero.setAbsorptionAmount(0);
            open(hero);
        } finally {
            com.dominiontrademarketing.kingdomcore.land.Land.testEditor = null;
            hero.setShiftKeyDown(false);
            for (BlockPos pos : placed) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(base).inflate(12))) e.discard();
            level.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class, new net.minecraft.world.phys.AABB(base).inflate(12))
                    .forEach(net.minecraft.world.entity.Entity::discard);
            hero.removeAllEffects();
            hero.getInventory().clearContent();
            Gemforged.forget(hero.getUUID());
            FRENZY_READY.remove(hero.getUUID());
            SENSE_READY.remove(hero.getUUID());
            r.oresMined = oresWas;
            r.miningRank = rankWas;
            r.contractDay = contractDay;
            r.contractProgress = contractProgress;
            r.contractPaid = contractPaid;
            r.contractChest = contractChest;
            data.setDirty();
        }
        return bad;
    }

    /** Counts and removes dropped items of one kind within {@code radius} of {@code at}. */
    private static long pick(ServerLevel level, BlockPos at, int radius, String id) {
        long n = 0;
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(radius))) {
            if (!BuiltInRegistries.ITEM.getKey(e.getItem().getItem()).toString().equals(id)) continue;
            n += e.getItem().getCount();
            e.discard();
        }
        return n;
    }
}
