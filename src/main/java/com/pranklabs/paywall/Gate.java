package com.pranklabs.paywall;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

/** The single decision point: may this player do this, and what happens when they may not. */
public final class Gate {
	private Gate() {
	}

	/** True when this player bypasses the paywall entirely (staff). */
	public static boolean exempt(ServerPlayer player) {
		PaywallConfig config = PaywallMod.config();
		return config.exemptOperators
				&& player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
	}

	/** True if the feature is usable outright — disabled, unlocked, or already paid for. */
	public static boolean unlocked(ServerPlayer player, Feature feature) {
		PaywallConfig config = PaywallMod.config();

		if (!config.enabled || !config.isLocked(feature)) {
			return true;
		}

		// Let staff build in peace.
		if (exempt(player)) {
			return true;
		}

		if (config.bundleArmor && feature == Feature.ARMOR) {
			return Accounts.owns(player.getUUID(), feature)
					|| java.util.Arrays.stream(Feature.values()).filter(Feature::isArmorPiece)
							.allMatch(piece -> !config.isLocked(piece) || Accounts.owns(player.getUUID(), piece));
		}
		return Accounts.owns(player.getUUID(), feature);
	}

	public static boolean offered(Feature feature) {
		return PaywallMod.config().bundleArmor ? !feature.isArmorPiece() : feature != Feature.ARMOR;
	}

	/** How many features of a given tier this player owns. */
	public static int ownedInTier(ServerPlayer player, Feature.Tier tier) {
		int owned = 0;

		for (Feature feature : Feature.values()) {
			if (feature.tier == tier && unlocked(player, feature)) {
				owned++;
			}
		}

		return owned;
	}

	/** A tier is for sale once enough of the tier below it has been bought. */
	public static boolean tierOpen(ServerPlayer player, Feature.Tier tier) {
		Feature.Tier previous = tier.previous();

		if (previous == null) {
			return true;
		}

		return tierOpen(player, previous)
				&& ownedInTier(player, previous) >= tier.requiredFromPrevious;
	}

	/** How many more of the previous tier are needed before this one opens. */
	public static int tierShortfall(ServerPlayer player, Feature.Tier tier) {
		Feature.Tier previous = tier.previous();

		if (previous == null) {
			return 0;
		}

		return Math.max(0, tier.requiredFromPrevious - ownedInTier(player, previous));
	}

	/**
	 * What it costs to buy out everything this player does not already own — features plus any
	 * remaining hotbar slots — at the buyout discount.
	 *
	 * <p>Charged on the remainder rather than the whole catalogue, so it is worth considering at
	 * any point in a run instead of only after you have already bought almost everything.
	 */
	public static int buyoutCost(ServerPlayer player) {
		PaywallConfig config = PaywallMod.config();
		int total = 0;

		for (Feature feature : Feature.values()) {
			if (offered(feature) && !unlocked(player, feature)) {
				total += feature.cost();
			}
		}

		for (int owned = Accounts.hotbarUnlocks(player.getUUID());
				owned < config.hotbarUpgradesAvailable(); owned++) {
			total += config.hotbarSlotCost(owned);
		}

		return Math.max(1, (int) Math.round(total * config.buyoutDiscount));
	}

	/** True when there is nothing left for this player to buy. */
	public static boolean ownsEverything(ServerPlayer player) {
		for (Feature feature : Feature.values()) {
			if (offered(feature) && !unlocked(player, feature)) {
				return false;
			}
		}

		return Accounts.hotbarUnlocks(player.getUUID())
				>= PaywallMod.config().hotbarUpgradesAvailable();
	}

	public static int trialRemaining(ServerPlayer player, Feature feature) {
		return unlocked(player, feature) ? 0 : Accounts.trialRemaining(player.getUUID(), feature);
	}

	/** Checks without consuming a trial use or nagging. Used by per-tick enforcement. */
	public static boolean allowSilently(ServerPlayer player, Feature feature) {
		return unlocked(player, feature) || Accounts.trialRemaining(player.getUUID(), feature) > 0;
	}

	/**
	 * The one the event handlers call: consumes a trial use if one is left, otherwise refuses
	 * and nags.
	 *
	 * @return true if the action should be allowed to proceed
	 */
	public static boolean allowOrNag(ServerPlayer player, Feature feature) {
		if (unlocked(player, feature)) {
			return true;
		}

		int remaining = Accounts.trialRemaining(player.getUUID(), feature);

		if (remaining > 0) {
			Accounts.consumeTrial(player.getUUID(), feature);
			Nag.trialWarning(player, feature, remaining - 1);
			return true;
		}

		Nag.blocked(player, feature);
		return false;
	}
}
