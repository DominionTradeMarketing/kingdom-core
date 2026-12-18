package com.dominiontrademarketing.kingdomcore.look;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.dominiontrademarketing.kingdomcore.KingdomCore;
import com.dominiontrademarketing.kingdomcore.gear.Gear;
import com.dominiontrademarketing.kingdomcore.gear.GearDefinition;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Weapons you can see when they are put away. The weapon a player carries on the hotbar but isn't holding shows on
 * their back (swords point down, hammers and staffs head up, bows) or across the lower back (daggers), the way action RPGs and the
 * "weapons on back" mods do it, so a player looks armed while mining, riding or talking in town.
 *
 * <p>A client only knows what another player holds and wears, not what is in their bag, so the server works out the
 * put-away weapon twice a second and tells the player and everyone who can see them when it changes
 * ({@link SheathedWeaponClient} draws it). Looks only: nothing here changes a number.
 */
public final class SheathedWeapons {
    /** Where a put-away weapon sits. */
    public enum Spot { BACK_BLADE, BACK_BOW, BACK_STAFF, LOWER_BACK }

    /** What each player was last told about: their entity id (it changes on respawn) and the weapon. */
    private record Sent(int entityId, ItemStack weapon) {}

    private static final Map<UUID, Sent> SENT = new HashMap<>();

    private SheathedWeapons() {}

    public static void register(IEventBus modBus) {
        modBus.addListener(SheathedWeapons::registerPayload);
        IEventBus bus = NeoForge.EVENT_BUS;
        bus.addListener(SheathedWeapons::onPlayerTick);
        bus.addListener(SheathedWeapons::onStartTracking);
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> SENT.remove(e.getEntity().getUUID()));
        if (FMLEnvironment.dist.isClient()) SheathedWeaponClient.init(modBus);
    }

    /** True for anything a player fights with: class weapons, and vanilla swords, bows, crossbows, tridents and maces. */
    public static boolean isWeapon(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return Gear.weapon(stack) != null || stack.getItem() instanceof SwordItem || stack.getItem() instanceof BowItem
                || stack.getItem() instanceof CrossbowItem || stack.getItem() instanceof TridentItem
                || stack.getItem() instanceof MaceItem;
    }

    /** Where this weapon is worn when put away. */
    public static Spot spot(ItemStack stack) {
        GearDefinition.Weapon weapon = Gear.weapon(stack);
        if (weapon != null) {
            return switch (weapon.type()) {
                case BOW -> Spot.BACK_BOW;
                case STAFF, HAMMER -> Spot.BACK_STAFF; // heavy end up
                case DAGGER -> Spot.LOWER_BACK;
                default -> Spot.BACK_BLADE;
            };
        }
        if (stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem) return Spot.BACK_BOW;
        if (stack.getItem() instanceof TridentItem || stack.getItem() instanceof MaceItem) return Spot.BACK_STAFF;
        return Spot.BACK_BLADE;
    }

    /**
     * The weapon this player has put away: the first weapon on the hotbar that isn't in a hand. Empty when they carry
     * none (or only the one they hold), or while they are a spectator.
     */
    public static ItemStack sheathed(Player player) {
        if (player.isSpectator()) return ItemStack.EMPTY;
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (slot == inventory.selected || !isWeapon(stack)) continue;
            // The same kind of weapon as the one in the hand would only show a twin on the back.
            if (ItemStack.isSameItem(stack, player.getMainHandItem())) continue;
            return stack;
        }
        return ItemStack.EMPTY;
    }

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer || p.tickCount % 10 != 7) return;
        ItemStack now = sheathed(p);
        Sent sent = SENT.get(p.getUUID());
        if (sent != null && sent.entityId() == p.getId() && same(sent.weapon(), now)) return;
        if (sent == null && now.isEmpty()) return;
        ItemStack copy = now.copyWithCount(Math.min(1, now.getCount()));
        SENT.put(p.getUUID(), new Sent(p.getId(), copy));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p, new Payload(p.getId(), copy));
    }

    /** A player who starts seeing another one is told what that one carries. */
    private static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer watcher) || !(event.getTarget() instanceof ServerPlayer seen)) return;
        Sent sent = SENT.get(seen.getUUID());
        if (sent != null && sent.entityId() == seen.getId() && !sent.weapon().isEmpty()) {
            PacketDistributor.sendToPlayer(watcher, new Payload(seen.getId(), sent.weapon()));
        }
    }

    private static boolean same(ItemStack a, ItemStack b) {
        return a.isEmpty() ? b.isEmpty() : ItemStack.isSameItemSameComponents(a, b);
    }

    /** The player with {@code entityId} now carries {@code weapon} put away (empty: nothing). */
    public record Payload(int entityId, ItemStack weapon) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, "sheathed_weapon"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Payload::entityId,
                ItemStack.OPTIONAL_STREAM_CODEC, Payload::weapon,
                Payload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void registerPayload(RegisterPayloadHandlersEvent event) {
        // The client class is only touched when a packet arrives, which only happens on a client.
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) SheathedWeaponClient.receive(payload.entityId(), payload.weapon());
        }));
    }

    /**
     * Boot check: which weapon counts as put away (none in the bag, the held one, a second one, a twin, a tool in the
     * hand), and that every class weapon has a spot of the right kind. Returns "OK ..." or "FAIL ...".
     */
    public static String selfTest(MinecraftServer server) {
        List<String> bad = new ArrayList<>();
        FakePlayer p = FakePlayerFactory.getMinecraft(server.overworld());
        Inventory inventory = p.getInventory();
        ItemStack[] kept = new ItemStack[Inventory.getSelectionSize()];
        int selected = inventory.selected;
        for (int i = 0; i < kept.length; i++) kept[i] = inventory.getItem(i).copy();
        try {
            ItemStack sword = null;
            ItemStack bow = null;
            int spots = 0;
            for (GearDefinition def : Gear.definitions()) {
                ItemStack weapon = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(KingdomCore.MODID, def.weapon().id())));
                if (!isWeapon(weapon)) {
                    bad.add(def.weapon().id() + " isn't seen as a weapon");
                    continue;
                }
                Spot want = switch (def.weapon().type()) {
                    case BOW -> Spot.BACK_BOW;
                    case STAFF, HAMMER -> Spot.BACK_STAFF; // heavy end up
                    case DAGGER -> Spot.LOWER_BACK;
                    default -> Spot.BACK_BLADE;
                };
                if (spot(weapon) != want) bad.add(def.weapon().id() + " sits at " + spot(weapon) + ", not " + want);
                else spots++;
                if (sword == null && want == Spot.BACK_BLADE) sword = weapon;
                if (bow == null && want == Spot.BACK_BOW) bow = weapon;
            }
            if (sword == null || bow == null) return "FAIL no class sword or bow to test with " + bad;
            for (int i = 0; i < kept.length; i++) inventory.setItem(i, ItemStack.EMPTY);
            inventory.selected = 0;
            if (!sheathed(p).isEmpty()) bad.add("an empty hotbar shows " + sheathed(p));
            inventory.setItem(0, sword.copy());
            if (!sheathed(p).isEmpty()) bad.add("the weapon in the hand also shows on the back");
            inventory.setItem(3, bow.copy());
            if (!ItemStack.isSameItem(sheathed(p), bow)) bad.add("sword in hand, bow on the hotbar: shows " + sheathed(p));
            inventory.selected = 3;
            if (!ItemStack.isSameItem(sheathed(p), sword)) bad.add("bow in hand, sword on the hotbar: shows " + sheathed(p));
            inventory.setItem(3, sword.copy());
            if (!sheathed(p).isEmpty()) bad.add("two of the same sword show a twin on the back");
            inventory.setItem(3, new ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE));
            if (!ItemStack.isSameItem(sheathed(p), sword)) bad.add("pickaxe in hand, sword on the hotbar: shows " + sheathed(p));
            if (isWeapon(new ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE)) || isWeapon(new ItemStack(net.minecraft.world.item.Items.BREAD))) {
                bad.add("a pickaxe or bread counts as a weapon");
            }
            return bad.isEmpty() ? "OK " + spots + " class weapons have a put-away spot; held, twin and tool cases right" : "FAIL " + bad;
        } finally {
            for (int i = 0; i < kept.length; i++) inventory.setItem(i, kept[i]);
            inventory.selected = selected;
        }
    }
}
