package com.pranklabs.paywall;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Prediction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Wires every locked capability to a server-side hook.
 *
 * <p>Jumping, sprinting, flight and night vision cannot be cancelled with an event, because the
 * client drives them and only reports the result. Those are handled in {@link #tick}: jumping by
 * zeroing the JUMP_STRENGTH attribute (which {@code getJumpPower} multiplies by, and which syncs
 * to vanilla clients), sprinting and elytra by clearing their flags, and the night surcharge by applying
 * slowness and mining fatigue after dark.
 *
 * <p>Jump Boost with a negative amplifier looks like it should work and does not:
 * {@code MobEffectInstance} clamps the amplifier to 0-255.
 */
public final class Locks {
	private static final Identifier NO_JUMP_ID = PaywallMod.id("no_jump");

	private static final AttributeModifier NO_JUMP = new AttributeModifier(
			NO_JUMP_ID, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

	private static final Identifier FRAIL_ID = PaywallMod.id("frail");

	/** 20 max health down to 12, which reads as six hearts. */
	private static final AttributeModifier FRAIL = new AttributeModifier(
			FRAIL_ID, -8.0, AttributeModifier.Operation.ADD_VALUE);

	private static final int NAG_COOLDOWN = 60;
	private static final int SURCHARGE_REFRESH = 60;
	/** How long the metabolic surcharge claws back food value for. */
	private static final int HUNGER_TAX_TICKS = 300;

	/** Every equipment slot is billed independently, so each maps to its own feature. */
	private static final Map<EquipmentSlot, Feature> SLOT_FEATURES = new EnumMap<>(EquipmentSlot.class);

	static {
		SLOT_FEATURES.put(EquipmentSlot.HEAD, Feature.HELMET);
		SLOT_FEATURES.put(EquipmentSlot.CHEST, Feature.CHESTPLATE);
		SLOT_FEATURES.put(EquipmentSlot.LEGS, Feature.LEGGINGS);
		SLOT_FEATURES.put(EquipmentSlot.FEET, Feature.BOOTS);
		SLOT_FEATURES.put(EquipmentSlot.OFFHAND, Feature.OFFHAND);
	}

	/** Per-feature, per-player timestamps so each refusal throttles on its own clock. */
	private static final Map<Feature, Map<UUID, Integer>> nagTimers = new EnumMap<>(Feature.class);
	private static final Map<UUID, Integer> hotbarNag = new HashMap<>();
	private static final Map<UUID, Integer> lockedSlotRefresh = new HashMap<>();
	/** How often the barrier overlay is repainted, in ticks. */
	private static final int LOCKED_SLOT_REFRESH = 20;
	private static final Set<UUID> jumpHeld = new HashSet<>();

	private Locks() {
	}

	public static void register() {
		// Breaking blocks. Crops bill to the farming licence, everything else to mining.
		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
			if (!(player instanceof ServerPlayer server)) {
				return true;
			}

			return Gate.allowOrNag(server, isCrop(state) ? Feature.FARMING : Feature.MINING);
		});

		AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
			if (player instanceof ServerPlayer server
					&& !Gate.allowSilently(server, Feature.MINING)
					&& !Gate.allowSilently(server, Feature.FARMING)) {
				return InteractionResult.FAIL;
			}

			return InteractionResult.PASS;
		});

		AttackEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
			if (player instanceof ServerPlayer server && !Gate.allowOrNag(server, Feature.COMBAT)) {
				return InteractionResult.FAIL;
			}

			return InteractionResult.PASS;
		});

		// Right-clicking an entity means trading, boarding, or interacting — three separate bills.
		UseEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
			if (!(player instanceof ServerPlayer server)) {
				return InteractionResult.PASS;
			}

			return Gate.allowOrNag(server, entityFeature(entity))
					? InteractionResult.PASS : InteractionResult.FAIL;
		});

		// Right-clicking a block: crafting stations, containers, doors, tilling, and placement.
		UseBlockCallback.EVENT.register((player, level, hand, hitResult) -> {
			if (!(player instanceof ServerPlayer server)) {
				return InteractionResult.PASS;
			}

			BlockPos pos = hitResult.getBlockPos();
			BlockState state = level.getBlockState(pos);
			ItemStack held = player.getItemInHand(hand);

			// Enchanting bills separately from crafting — magic is its own line item.
			if (state.is(Blocks.ENCHANTING_TABLE) && !Gate.allowOrNag(server, Feature.ENCHANTING)) {
				return refuse(server, level, pos);
			}

			if (isRedstone(state) && !Gate.allowOrNag(server, Feature.REDSTONE)) {
				return refuse(server, level, pos);
			}

			// Checked before the generic container gate, since both of these carry a menu and
			// would otherwise bill to the cheaper Cloud Storage Add-On.
			if (isEnderStorage(state) && !Gate.allowOrNag(server, Feature.ENDER_STORAGE)) {
				return refuse(server, level, pos);
			}

			if (isCraftingStation(state) && !Gate.allowOrNag(server, Feature.CRAFTING)) {
				return refuse(server, level, pos);
			}

			if (isDoorLike(state) && !Gate.allowOrNag(server, Feature.DOORS)) {
				return refuse(server, level, pos);
			}

			BlockEntity blockEntity = level.getBlockEntity(pos);

			if (blockEntity instanceof MenuProvider && !Gate.allowOrNag(server, Feature.CONTAINERS)) {
				return refuse(server, level, pos);
			}

			// Tilling soil and applying bone meal are both agricultural activity.
			if ((held.is(ItemTags.HOES) || held.is(Items.BONE_MEAL))
					&& !Gate.allowOrNag(server, Feature.FARMING)) {
				return refuse(server, level, pos);
			}

			if (held.getItem() instanceof BlockItem && !Gate.allowOrNag(server, Feature.BUILDING)) {
				return refuse(server, level, pos.relative(hitResult.getDirection()));
			}

			return InteractionResult.PASS;
		});

		// Item uses: eating, fishing, and moving fluids around.
		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (!(player instanceof ServerPlayer server)) {
				return InteractionResult.PASS;
			}

			ItemStack held = player.getItemInHand(hand);

			// Food is taxed, not forbidden. Blocking it outright could strand a player in an
			// unrecoverable starvation loop with no way left to earn their way out, which is the
			// difference between a hard mod and an uninstalled one.
			if (held.has(DataComponents.FOOD)) {
				if (!Gate.allowOrNag(server, Feature.EATING)) {
					server.addEffect(new MobEffectInstance(MobEffects.HUNGER,
							HUNGER_TAX_TICKS, 0, true, false));
				}

				return InteractionResult.PASS;
			}

			Feature feature = itemFeature(held);

			if (feature != null && !Gate.allowOrNag(server, feature)) {
				return InteractionResult.FAIL;
			}

			return InteractionResult.PASS;
		});

		// Sleeping. Returning a problem stops the player getting into the bed at all.
		EntitySleepEvents.ALLOW_SLEEPING.register((player, pos) -> {
			if (player instanceof ServerPlayer server && !Gate.allowOrNag(server, Feature.SLEEPING)) {
				return Player.BedSleepingProblem.OTHER_PROBLEM;
			}

			return null;
		});

		ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) ->
				Gate.allowOrNag(sender, Feature.CHAT));
	}

	private static Feature entityFeature(Entity entity) {
		if (entity instanceof AbstractVillager) {
			return Feature.TRADING;
		}

		if (entity instanceof VehicleEntity || entity instanceof AbstractHorse) {
			return Feature.RIDING;
		}

		return Feature.COMBAT;
	}

	private static Feature itemFeature(ItemStack stack) {
		if (stack.is(Items.FISHING_ROD)) {
			return Feature.FISHING;
		}

		if (stack.getItem() instanceof BucketItem) {
			return Feature.BUCKETS;
		}

		return null;
	}

	/** Cancels and re-sends the block, so the client stops showing one it thinks it placed. */
	private static InteractionResult refuse(ServerPlayer player, Level level, BlockPos pos) {
		player.connection.send(new ClientboundBlockUpdatePacket(level, pos));
		player.containerMenu.broadcastChanges();
		return InteractionResult.FAIL;
	}

	private static boolean isCrop(BlockState state) {
		return state.getBlock() instanceof CropBlock
				|| state.is(Blocks.MELON)
				|| state.is(Blocks.PUMPKIN)
				|| state.is(Blocks.SUGAR_CANE)
				|| state.is(Blocks.BAMBOO)
				|| state.is(Blocks.NETHER_WART)
				|| state.is(Blocks.FARMLAND);
	}

	/**
	 * Interactive redstone components. Placing the parts is still Creative Placement — this is
	 * about flipping, pressing and tuning them, so an unpaid player can build a contraption and
	 * then be unable to switch it on.
	 */
	private static boolean isRedstone(BlockState state) {
		return state.getBlock() instanceof LeverBlock
				|| state.getBlock() instanceof ButtonBlock
				|| state.getBlock() instanceof DiodeBlock
				|| state.getBlock() instanceof DaylightDetectorBlock
				|| state.getBlock() instanceof NoteBlock;
	}

	/** Storage that follows you around or survives death, billed above ordinary chests. */
	private static boolean isEnderStorage(BlockState state) {
		return state.getBlock() instanceof EnderChestBlock
				|| state.getBlock() instanceof ShulkerBoxBlock;
	}

	private static boolean isDoorLike(BlockState state) {
		return state.getBlock() instanceof DoorBlock
				|| state.getBlock() instanceof FenceGateBlock
				|| state.getBlock() instanceof TrapDoorBlock;
	}

	private static boolean isCraftingStation(BlockState state) {
		return state.is(Blocks.CRAFTING_TABLE)
				|| state.is(Blocks.SMITHING_TABLE)
				|| state.is(Blocks.ANVIL)
				|| state.is(Blocks.CARTOGRAPHY_TABLE)
				|| state.is(Blocks.LOOM)
				|| state.is(Blocks.STONECUTTER)
				|| state.is(Blocks.GRINDSTONE);
	}

	public static void tick(ServerPlayer player) {
		enforceJumping(player);
		enforceSprinting(player);
		enforceElytra(player);
		enforceNightSurcharge(player);
		enforceEquipment(player);
		enforceHotbar(player);
		enforceVitality(player);
	}

	/**
	 * The free tier ships with six hearts.
	 *
	 * <p>Uses the same attribute pattern as the jump lock, so vanilla clients render the shorter
	 * health bar correctly. Current health is clamped down when the cap drops, and left alone
	 * when it rises, so buying the plan gives you the headroom rather than a free heal.
	 */
	private static void enforceVitality(ServerPlayer player) {
		AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);

		if (maxHealth == null) {
			return;
		}

		boolean allowed = Gate.allowSilently(player, Feature.VITALITY);
		boolean applied = maxHealth.hasModifier(FRAIL_ID);

		if (allowed && applied) {
			maxHealth.removeModifier(FRAIL_ID);
			return;
		}

		if (!allowed && !applied) {
			maxHealth.addTransientModifier(FRAIL);

			if (player.getHealth() > player.getMaxHealth()) {
				player.setHealth(player.getMaxHealth());
			}
		}
	}

	/**
	 * Confines the player to the hotbar slots they have paid for.
	 *
	 * <p>Slots are bought one at a time at an escalating price, so this is tracked per player
	 * rather than as a single feature flag. The client picks its own held slot, so this snaps the
	 * selection back and tells the client to agree. Items sitting in locked slots are left alone;
	 * they become reachable again the moment the slot is bought.
	 */
	private static void enforceHotbar(ServerPlayer player) {
		PaywallConfig config = PaywallMod.config();

		if (!config.enabled || Gate.exempt(player)) {
			return;
		}

		int allowed = config.freeHotbarSlots() + Accounts.hotbarUnlocks(player.getUUID());

		if (allowed >= 9) {
			return;
		}

		showLockedSlots(player, allowed);

		int selected = player.getInventory().getSelectedSlot();

		if (selected < allowed) {
			return;
		}

		player.getInventory().setSelectedSlot(allowed - 1);
		player.connection.send(new ClientboundSetHeldSlotPacket(allowed - 1));

		int cost = config.hotbarSlotCost(Accounts.hotbarUnlocks(player.getUUID()));
		int now = player.tickCount;
		Integer previous = hotbarNag.get(player.getUUID());

		if (previous == null || now < previous || now - previous >= NAG_COOLDOWN) {
			hotbarNag.put(player.getUUID(), now);
			Nag.hotbarLocked(player, selected + 1, cost);
		}
	}

	/**
	 * Strips items out of any equipment slot the player has not paid for.
	 *
	 * <p>Done as a per-tick sweep rather than by cancelling an equip event, because there are
	 * several ways to get a stack into those slots — dragging in the inventory screen,
	 * right-clicking to equip, the F swap key, dispensers — and this catches all of them without
	 * needing a hook for each. If the inventory is full the item drops rather than vanishing.
	 */
	private static void enforceEquipment(ServerPlayer player) {
		boolean changed = false;

		for (Map.Entry<EquipmentSlot, Feature> entry : SLOT_FEATURES.entrySet()) {
			Feature piece = entry.getValue();
			boolean bundled = PaywallMod.config().bundleArmor && piece.isArmorPiece();
			if (Gate.allowSilently(player, piece) || (bundled && Gate.unlocked(player, Feature.ARMOR))) {
				continue;
			}

			ItemStack worn = player.getItemBySlot(entry.getKey());

			if (worn.isEmpty()) {
				continue;
			}

			player.setItemSlot(entry.getKey(), ItemStack.EMPTY);
			player.getInventory().placeItemBackInInventory(worn, Prediction.SERVER_ONLY);
			nagThrottled(player, bundled ? Feature.ARMOR : piece);
			changed = true;
		}

		if (changed) {
			player.containerMenu.broadcastChanges();
		}
	}

	private static void enforceJumping(ServerPlayer player) {
		AttributeInstance jumpStrength = player.getAttribute(Attributes.JUMP_STRENGTH);

		if (jumpStrength == null) {
			return;
		}

		UUID id = player.getUUID();

		boolean pressing = player.getLastClientInput().jump();
		boolean newPress = pressing && jumpHeld.add(id);
		if (!pressing) jumpHeld.remove(id);
		if (Gate.allowSilently(player, Feature.JUMPING)) {
			if (jumpStrength.hasModifier(NO_JUMP_ID)) {
				jumpStrength.removeModifier(NO_JUMP_ID);
			}

			return;
		}

		if (!jumpStrength.hasModifier(NO_JUMP_ID)) {
			// Transient, so it never gets written into the player's save data.
			jumpStrength.addTransientModifier(NO_JUMP);
		}

		// The player never leaves the ground, so there is no movement to detect. Read the client's
		// reported key state instead and fire on the rising edge: one refusal per press.
		if (newPress) {
			Nag.blocked(player, Feature.JUMPING);
		}
	}

	private static void enforceSprinting(ServerPlayer player) {
		if (!player.isSprinting() || Gate.allowSilently(player, Feature.SPRINTING)) {
			return;
		}

		player.setSprinting(false);
		nagThrottled(player, Feature.SPRINTING);
	}

	private static void enforceElytra(ServerPlayer player) {
		if (!player.isFallFlying() || Gate.allowSilently(player, Feature.ELYTRA)) {
			return;
		}

		player.stopFallFlying();
		nagThrottled(player, Feature.ELYTRA);
	}

	/**
	 * The night surcharge.
	 *
	 * <p>This used to be blindness, which was not difficulty so much as an instruction to log
	 * off — no counterplay, nothing to do but wait. A slow-and-clumsy tax leaves the player able
	 * to see, fight and decide: push on at reduced efficiency, hole up, or go and buy the licence.
	 */
	private static void enforceNightSurcharge(ServerPlayer player) {
		if (!player.level().isDarkOutside() || Gate.allowSilently(player, Feature.DAYLIGHT)) {
			return;
		}

		MobEffectInstance current = player.getEffect(MobEffects.SLOWNESS);

		if (current == null || current.getDuration() < SURCHARGE_REFRESH) {
			player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS,
					SURCHARGE_REFRESH * 3, 0, true, false));
			player.addEffect(new MobEffectInstance(MobEffects.MINING_FATIGUE,
					SURCHARGE_REFRESH * 3, 0, true, false));

			if (current == null) {
				Nag.blocked(player, Feature.DAYLIGHT);
			}
		}
	}

	/**
	 * Paints a barrier over the hotbar slots the player has not bought.
	 *
	 * <p>This is a render-only lie told to the client. The real inventory is never touched, so
	 * nothing is displaced and the player is never handed an actual barrier block. Whatever is
	 * sitting in a locked slot is still there and reappears the moment the slot is bought.
	 *
	 * <p>Resent on a timer because anything that refreshes the inventory (picking an item up,
	 * closing a chest) overwrites the illusion with the truth.
	 */
	private static void showLockedSlots(ServerPlayer player, int allowed) {
		int now = player.tickCount;
		Integer last = lockedSlotRefresh.get(player.getUUID());

		if (last != null && now >= last && now - last < LOCKED_SLOT_REFRESH) {
			return;
		}

		lockedSlotRefresh.put(player.getUUID(), now);

		// Only meaningful while the player is looking at their own inventory; a chest menu
		// renumbers the hotbar and would ignore these anyway.
		if (player.containerMenu != player.inventoryMenu) {
			return;
		}

		int owned = Accounts.hotbarUnlocks(player.getUUID());

		for (int slot = allowed; slot < 9; slot++) {
			int cost = PaywallMod.config().hotbarSlotCost(owned + (slot - allowed));

			ItemStack marker = new ItemStack(Items.BARRIER);
			marker.set(DataComponents.CUSTOM_NAME, Component.literal("Locked Slot")
					.setStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.RED)));
			marker.set(DataComponents.LORE, new ItemLore(List.of(
					Component.literal(cost > 0 ? cost + " credits to unlock" : "Unavailable")
							.setStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.GOLD)),
					Component.literal("Anything stored here is safe")
							.setStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.DARK_GRAY)))));

			// Hotbar occupies slots 36-44 of the player's own inventory menu.
			player.connection.send(new ClientboundContainerSetSlotPacket(
					0, player.inventoryMenu.getStateId(), 36 + slot, marker));
		}
	}

	/** Puts the client's view back in sync, used the moment a slot is bought. */
	public static void clearLockedSlotOverlay(ServerPlayer player) {
		lockedSlotRefresh.remove(player.getUUID());
		player.inventoryMenu.broadcastFullState();
	}

	private static void nagThrottled(ServerPlayer player, Feature feature) {
		Map<UUID, Integer> last = nagTimers.computeIfAbsent(feature, key -> new HashMap<>());
		int now = player.tickCount;
		Integer previous = last.get(player.getUUID());

		if (previous == null || now < previous || now - previous >= NAG_COOLDOWN) {
			last.put(player.getUUID(), now);
			Nag.blocked(player, feature);
		}
	}
}
