package com.pranklabs.paywall.store;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.pranklabs.paywall.Accounts;
import com.pranklabs.paywall.Currency;
import com.pranklabs.paywall.Feature;
import com.pranklabs.paywall.Gate;
import com.pranklabs.paywall.Locks;
import com.pranklabs.paywall.Nag;
import com.pranklabs.paywall.PaywallMod;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/**
 * The exchange, rendered as a six-row chest so unmodified clients display it for free.
 *
 * <p>Deposit ore, receive credits, spend credits on features. Nothing here touches real money.
 */
public class StoreMenu extends ChestMenu {
	private static final Set<StoreMenu> ACTIVE = new HashSet<>();

	private static final int SIZE = 54;
	/** Products fill the top three rows; row four is the rate shelf, row six the footer. */
	private static final int PRODUCT_SLOTS = 27;
	private static final int RATE_ROW = 28;
	private static final int SLOT_DEPOSIT = 45;
	private static final int SLOT_HOTBAR = 47;
	private static final int SLOT_BUNDLE = 48;
	private static final int SLOT_WALLET = 49;
	private static final int SLOT_CLOSE = 53;

	private final ServerPlayer player;
	private final SimpleContainer contents;
	private final Map<Integer, Feature> productSlots = new HashMap<>();

	/** Deposit needs two clicks: the first shows the bill, the second pays it. */
	private boolean depositArmed = false;

	private StoreMenu(int syncId, Inventory inventory, ServerPlayer player) {
		super(MenuType.GENERIC_9x6, syncId, inventory, new SimpleContainer(SIZE), 6);
		this.player = player;
		this.contents = (SimpleContainer) this.getContainer();

		this.refresh();
		ACTIVE.add(this);
	}

	public static void open(ServerPlayer player) {
		player.openMenu(new SimpleMenuProvider(
				(syncId, inventory, opener) -> new StoreMenu(syncId, inventory, player),
				Component.literal("The Ore Exchange")));
	}

	public static void refreshAll() {
		for (StoreMenu menu : List.copyOf(ACTIVE)) {
			menu.refresh();
		}
	}

	// --- layout -------------------------------------------------------------------------

	private void refresh() {
		ItemStack filler = icon(Items.STAINED_GLASS_PANE.gray(), Component.empty(), List.of(), false);

		for (int slot = 0; slot < SIZE; slot++) {
			contents.setItem(slot, filler.copy());
		}

		productSlots.clear();

		// One tier per row, in order, so the catalogue reads as a route rather than a price list.
		int row = 0;

		for (Feature.Tier tier : Feature.Tier.values()) {
			int column = 0;
			boolean open = Gate.tierOpen(player, tier);

			for (Feature feature : Feature.values()) {
				if (feature.tier != tier || !Gate.offered(feature) || column > 8) {
					continue;
				}

				int slot = row * 9 + column;

				if (open) {
					productSlots.put(slot, feature);
					contents.setItem(slot, productIcon(feature));
				} else {
					contents.setItem(slot, lockedTierIcon(feature, tier));
				}

				column++;
			}

			row++;
		}

		Currency[] showcase = Currency.showcase();

		for (int i = 0; i < showcase.length; i++) {
			Currency currency = showcase[i];

			contents.setItem(RATE_ROW + i, icon(currency.item,
					label(currency.credits + " cr each", ChatFormatting.YELLOW),
					List.of(grey("Accepted currency"), Component.empty(),
							grey("A full stack is worth"),
							Component.literal((currency.credits * 64) + " cr")
									.setStyle(plain(ChatFormatting.GOLD))), false));
		}

		contents.setItem(SLOT_DEPOSIT, depositIcon());

		contents.setItem(SLOT_HOTBAR, hotbarIcon());
		contents.setItem(SLOT_BUNDLE, bundleIcon());
		contents.setItem(SLOT_WALLET, walletIcon());

		contents.setItem(SLOT_CLOSE, icon(Items.BARRIER,
				label("Close", ChatFormatting.RED),
				List.of(grey("Continue with the free tier.")), false));

		this.broadcastChanges();
	}

	private ItemStack productIcon(Feature feature) {
		boolean owned = Gate.unlocked(player, feature);
		int trial = Gate.trialRemaining(player, feature);
		int balance = Accounts.balance(player.getUUID());
		int cost = feature.cost();

		List<Component> lore = new ArrayList<>();
		lore.add(grey(feature.pitch));
		lore.add(Component.empty());

		if (owned) {
			lore.add(Component.literal("✔ Owned").setStyle(plain(ChatFormatting.GREEN)));
		} else {
			lore.add(Component.literal(cost + " credits").setStyle(plain(ChatFormatting.GOLD)));

			if (trial > 0) {
				lore.add(Component.literal("Free trial: " + trial + " left")
						.setStyle(plain(ChatFormatting.YELLOW)));
			}

			lore.add(Component.empty());
			lore.add(balance >= cost
					? Component.literal("▶ Click to purchase").setStyle(plain(ChatFormatting.GREEN))
					: Component.literal("Need " + (cost - balance) + " more credits")
							.setStyle(plain(ChatFormatting.RED)));
		}

		return icon(feature.icon,
				label(feature.displayName, owned ? ChatFormatting.GREEN : ChatFormatting.WHITE),
				lore, owned);
	}

	private ItemStack bundleIcon() {
		if (Gate.ownsEverything(player)) {
			return icon(Items.NETHER_STAR, label("Nothing Left To Sell You", ChatFormatting.GREEN),
					List.of(grey("You own the entire catalogue."),
							grey("Thank you for your continued custom.")), true);
		}

		int cost = Gate.buyoutCost(player);
		int balance = Accounts.balance(player.getUUID());
		int remaining = 0;

		for (Feature feature : Feature.values()) {
			if (Gate.offered(feature) && !Gate.unlocked(player, feature)) {
				remaining++;
			}
		}

		return icon(Items.NETHER_STAR, label("Buy Out Remaining", ChatFormatting.LIGHT_PURPLE),
				List.of(grey("Everything you don't own yet:"),
						grey(remaining + " features + "
								+ Math.max(0, PaywallMod.config().hotbarUpgradesAvailable()
										- Accounts.hotbarUnlocks(player.getUUID()))
								+ " hotbar slots"),
						Component.empty(),
						Component.literal(cost + " credits").setStyle(plain(ChatFormatting.GOLD)),
						Component.literal(Math.round(PaywallMod.config().buyoutDiscount * 100)
								+ "% of list price").setStyle(plain(ChatFormatting.DARK_GRAY)),
						Component.empty(),
						balance >= cost
								? Component.literal("▶ Click to purchase")
										.setStyle(plain(ChatFormatting.GREEN))
								: Component.literal("Need " + (cost - balance) + " more credits")
										.setStyle(plain(ChatFormatting.RED))),
				true);
	}

	/** A product in a tier the player has not opened yet: visible, priced, but not for sale. */
	private ItemStack lockedTierIcon(Feature feature, Feature.Tier tier) {
		int shortfall = Gate.tierShortfall(player, tier);
		Feature.Tier previous = tier.previous();

		return icon(Items.DYE.gray(),
				label(feature.displayName, ChatFormatting.DARK_GRAY),
				List.of(grey(feature.pitch),
						Component.empty(),
						Component.literal("🔒 " + tier.displayName + " tier")
								.setStyle(plain(tier.color)),
						Component.literal("Buy " + shortfall + " more "
								+ (previous == null ? "" : previous.displayName)
								+ " upgrade" + (shortfall == 1 ? "" : "s") + " to unlock")
								.setStyle(plain(ChatFormatting.RED))),
				false);
	}

	private ItemStack hotbarIcon() {
		int owned = Accounts.hotbarUnlocks(player.getUUID());
		int available = PaywallMod.config().hotbarUpgradesAvailable();
		int free = PaywallMod.config().freeHotbarSlots();

		if (owned >= available) {
			return icon(Items.BUNDLE, label("Extended Loadout: Complete", ChatFormatting.GREEN),
					List.of(grey("All 9 hotbar slots unlocked.")), true);
		}

		int cost = PaywallMod.config().hotbarSlotCost(owned);
		int balance = Accounts.balance(player.getUUID());
		int nextSlot = free + owned + 1;

		return icon(Items.BUNDLE, label("Extended Loadout", ChatFormatting.AQUA),
				List.of(grey("Hotbar slots are sold one at a time,"),
						grey("at an escalating price."),
						Component.empty(),
						Component.literal("Unlock slot " + nextSlot + ": " + cost + " cr")
								.setStyle(plain(ChatFormatting.GOLD)),
						grey("You have " + (free + owned) + " of 9"),
						Component.empty(),
						balance >= cost
								? Component.literal("▶ Click to purchase")
										.setStyle(plain(ChatFormatting.GREEN))
								: Component.literal("Need " + (cost - balance) + " more credits")
										.setStyle(plain(ChatFormatting.RED))),
				false);
	}

	private void buyHotbarSlot() {
		int owned = Accounts.hotbarUnlocks(player.getUUID());

		if (owned >= PaywallMod.config().hotbarUpgradesAvailable()) {
			return;
		}

		int cost = PaywallMod.config().hotbarSlotCost(owned);

		if (!Accounts.charge(player.getUUID(), cost)) {
			Nag.sound(player, SoundEvents.VILLAGER_NO);
			Nag.actionBar(player, Component.literal("✖ Need "
					+ (cost - Accounts.balance(player.getUUID())) + " more credits")
					.withStyle(ChatFormatting.RED));
			return;
		}

		Accounts.addHotbarUnlock(player.getUUID());
		Locks.clearLockedSlotOverlay(player);
		Nag.sound(player, SoundEvents.PLAYER_LEVELUP);

		player.sendSystemMessage(Component.literal("✔ ").withStyle(ChatFormatting.GREEN)
				.append(Component.literal("Hotbar slot "
						+ (PaywallMod.config().freeHotbarSlots() + owned + 1))
						.withStyle(ChatFormatting.WHITE))
				.append(Component.literal(" unlocked for " + cost + " cr. Balance: "
						+ Accounts.balance(player.getUUID()) + " cr.")
						.withStyle(ChatFormatting.GRAY)));

		refresh();
	}

	private ItemStack walletIcon() {
		return icon(Items.PAPER, label("Your Wallet", ChatFormatting.AQUA),
				List.of(Component.literal(Accounts.balance(player.getUUID()) + " credits")
								.setStyle(plain(ChatFormatting.GOLD)),
						grey(Accounts.ownedCount(player.getUUID()) + " of "
								+ Feature.values().length + " features owned")), false);
	}

	// --- interaction --------------------------------------------------------------------

	@Override
	public void clicked(int slotId, int button, ContainerInput input, Player clicker) {
		// Display-only: nothing in this menu is ever picked up or moved.
		if (slotId < 0 || slotId >= SIZE) {
			return;
		}

		if (slotId == SLOT_CLOSE) {
			player.closeContainer();
			return;
		}

		if (slotId == SLOT_DEPOSIT) {
			if (depositArmed) {
				depositArmed = false;
				depositEverything();
			} else if (previewDeposit()[0] > 0) {
				depositArmed = true;
				Nag.sound(player, SoundEvents.UI_BUTTON_CLICK.value());
				refresh();
			}

			return;
		}

		// Any other click cancels a pending deposit, so it can never fire by accident.
		if (depositArmed) {
			depositArmed = false;
			refresh();
		}

		if (slotId == SLOT_HOTBAR) {
			buyHotbarSlot();
			return;
		}

		if (slotId == SLOT_BUNDLE) {
			if (!Gate.ownsEverything(player)) {
				buy(null, Gate.buyoutCost(player), "Buy Out Remaining");
			}

			return;
		}

		Feature feature = productSlots.get(slotId);

		if (feature != null && !Gate.unlocked(player, feature)) {
			buy(feature, feature.cost(), feature.displayName);
		}
	}

	/**
	 * Shows what a deposit would be worth before taking anything. Depositing used to swallow the
	 * diamonds someone was saving for a pickaxe, with no warning and no undo.
	 */
	private ItemStack depositIcon() {
		int[] preview = previewDeposit();

		if (preview[0] == 0) {
			return icon(Items.HOPPER, label("Deposit", ChatFormatting.DARK_GRAY),
					List.of(grey("Nothing in your inventory"), grey("is accepted here."),
							Component.empty(),
							grey("Coal, raw iron, gold, emeralds,"),
							grey("diamonds, netherite.")), false);
		}

		if (depositArmed) {
			return icon(Items.HOPPER, label("CONFIRM DEPOSIT", ChatFormatting.RED),
					List.of(Component.literal("This will take " + preview[1] + " items")
									.setStyle(plain(ChatFormatting.WHITE)),
							Component.literal("from your inventory.")
									.setStyle(plain(ChatFormatting.WHITE)),
							Component.empty(),
							Component.literal("You receive " + preview[0] + " credits")
									.setStyle(plain(ChatFormatting.GOLD)),
							Component.empty(),
							Component.literal("▶ Click again to confirm")
									.setStyle(plain(ChatFormatting.RED)),
							grey("Click anything else to cancel")), true);
		}

		return icon(Items.HOPPER, label("Deposit Resources", ChatFormatting.GREEN),
				List.of(grey("Trade accepted resources for credits."),
						Component.empty(),
						Component.literal(preview[1] + " items → " + preview[0] + " cr")
								.setStyle(plain(ChatFormatting.GOLD)),
						Component.empty(),
						Component.literal("▶ Click to review").setStyle(plain(ChatFormatting.GREEN))),
				true);
	}

	/** Returns {credits, itemCount} that a deposit would yield, without taking anything. */
	private int[] previewDeposit() {
		Inventory inventory = player.getInventory();
		int size = Math.min(36, inventory.getContainerSize());
		int credits = 0;
		int items = 0;

		for (int slot = 0; slot < size; slot++) {
			ItemStack stack = inventory.getItem(slot);
			int rate = stack.isEmpty() ? 0 : Currency.rateOf(stack.getItem());

			if (rate > 0) {
				credits += rate * stack.getCount();
				items += stack.getCount();
			}
		}

		return new int[] { credits, items };
	}

	/** Sweeps accepted resources out of the player's inventory and credits the account. */
	private void depositEverything() {
		Inventory inventory = player.getInventory();
		int size = Math.min(36, inventory.getContainerSize());
		int gained = 0;
		int items = 0;

		for (int slot = 0; slot < size; slot++) {
			ItemStack stack = inventory.getItem(slot);

			if (stack.isEmpty()) {
				continue;
			}

			int rate = Currency.rateOf(stack.getItem());

			if (rate <= 0) {
				continue;
			}

			gained += rate * stack.getCount();
			items += stack.getCount();
			inventory.setItem(slot, ItemStack.EMPTY);
		}

		if (gained == 0) {
			Nag.sound(player, SoundEvents.VILLAGER_NO);
			player.sendSystemMessage(Component.literal("Nothing in your inventory is accepted here. "
					+ "Try coal, raw iron, gold, emeralds, diamonds or netherite.")
					.withStyle(ChatFormatting.RED));
			return;
		}

		Accounts.deposit(player.getUUID(), gained);
		Nag.sound(player, SoundEvents.PLAYER_LEVELUP);

		player.sendSystemMessage(Component.literal("Deposited " + items + " items for ")
				.withStyle(ChatFormatting.GRAY)
				.append(Component.literal(gained + " credits").withStyle(ChatFormatting.GOLD))
				.append(Component.literal(". Balance: " + Accounts.balance(player.getUUID()) + " cr.")
						.withStyle(ChatFormatting.GRAY)));

		refresh();
	}

	/** A null feature means the whole bundle. */
	private void buy(Feature feature, int cost, String productName) {
		if (!Accounts.charge(player.getUUID(), cost)) {
			Nag.sound(player, SoundEvents.VILLAGER_NO);
			Nag.actionBar(player, Component.literal("✖ Need "
					+ (cost - Accounts.balance(player.getUUID())) + " more credits")
					.withStyle(ChatFormatting.RED));
			return;
		}

		if (feature == null) {
			Accounts.grantAll(player.getUUID());
			Accounts.setHotbarUnlocks(player.getUUID(), Math.max(Accounts.hotbarUnlocks(player.getUUID()),
					PaywallMod.config().hotbarUpgradesAvailable()));
		} else {
			Accounts.grant(player.getUUID(), feature);
		}

		Nag.sound(player, SoundEvents.PLAYER_LEVELUP);
		Nag.title(player,
				Component.literal("PURCHASED").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD),
				Component.literal(productName).withStyle(ChatFormatting.GRAY));

		player.sendSystemMessage(Component.literal("✔ ").withStyle(ChatFormatting.GREEN)
				.append(Component.literal(productName).withStyle(ChatFormatting.WHITE))
				.append(Component.literal(" unlocked for " + cost + " cr. Balance: "
						+ Accounts.balance(player.getUUID()) + " cr.")
						.withStyle(ChatFormatting.GRAY)));

		refresh();
	}

	@Override
	public ItemStack quickMoveStack(Player clicker, int slotId) {
		return ItemStack.EMPTY;
	}

	@Override
	public void removed(Player clicker) {
		ACTIVE.remove(this);
		super.removed(clicker);
	}

	// --- item helpers -------------------------------------------------------------------

	private static ItemStack icon(Item item, Component name, List<Component> lore, boolean glint) {
		ItemStack stack = new ItemStack(item);
		stack.set(DataComponents.CUSTOM_NAME, name);

		if (!lore.isEmpty()) {
			stack.set(DataComponents.LORE, new ItemLore(lore));
		}

		if (glint) {
			stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, Boolean.TRUE);
		}

		return stack;
	}

	private static Component label(String text, ChatFormatting color) {
		return Component.literal(text).setStyle(plain(color).withBold(true));
	}

	private static Component grey(String text) {
		return Component.literal(text).setStyle(plain(ChatFormatting.GRAY));
	}

	/** Item names and lore render italic by default, which looks wrong for a storefront. */
	private static Style plain(ChatFormatting color) {
		return Style.EMPTY.withItalic(false).withColor(color);
	}
}

