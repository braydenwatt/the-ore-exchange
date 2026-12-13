package com.pranklabs.paywall;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;

import net.fabricmc.loader.api.FabricLoader;

/** Lives at {@code <server>/config/premiumcraft.json}. */
public class PaywallConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("premiumcraft.json");

	/**
	 * Difficulty preset, applied over the individual settings on load.
	 *
	 * <p>Most people want one dial, not six. Set this to {@code easy}, {@code moderate} or
	 * {@code difficult} and forget the rest; set it to {@code custom} to hand-tune everything
	 * below and have the mod leave your numbers alone.
	 *
	 * <p>These are difficulty labels, not player counts. Nothing in the mod reads how many people
	 * are online, so prices never move when someone joins or leaves. A lone player will usually
	 * want {@code easy}, since the base numbers assume a few people sharing the grind.
	 */
	public String preset = "moderate";

	/** Master switch. False means the mod loads but never blocks anything. */
	public boolean enabled = true;

	public boolean hotbarPaywalled = false;
	public boolean bundleArmor = true;

	/** Operators bypass the paywall entirely, so you can still administrate. */
	public boolean exemptOperators = true;

	/**
	 * Scales every price at once. This is the difficulty dial.
	 *
	 * <p>1.0 suits a group of three or more sharing the grind. Solo, the same total lands on one
	 * pair of hands — drop this to about 0.4. Two players, roughly 0.7.
	 */
	public double priceMultiplier = 1.0;

	/**
	 * Discount applied to the Buy Out Remaining option.
	 *
	 * <p>This is charged on what a player does <em>not</em> yet own, not on the whole catalogue —
	 * a flat "buy everything" price is dead weight, because nobody can afford it until they have
	 * already bought most of it. Priced on the remainder, it stays a live decision all game.
	 */
	public double buyoutDiscount = 0.6;

	/** Credits handed to a player the first time they join. */
	public int startingCredits = 0;

	/**
	 * Escalating price for each hotbar slot past the free ones, cheapest first.
	 *
	 * <p>The list length decides how many slots are for sale; the rest are free. Five entries
	 * means slots 5-9 are purchasable and 1-4 come with the free tier.
	 */
	public List<Integer> hotbarSlotCosts = new ArrayList<>(List.of(10, 15, 20, 25, 30));

	/** Which features are locked. Anything missing from the map is treated as locked. */
	public Map<String, Boolean> lockedFeatures = defaultLocks();

	/** Base credit cost per feature, before {@link #priceMultiplier}. */
	public Map<String, Integer> costs = defaultCosts();

	/**
	 * Free uses per feature before the lock bites.
	 *
	 * <p>Mining's number is the one that matters: a player has to bootstrap tools and mine enough
	 * ore to afford Mining Rights before it runs out, or the run is unwinnable.
	 */
	public Map<String, Integer> freeTrialUses = defaultTrials();

	/**
	 * Wipe a player's trial usage on every login. Off by default — trials persist.
	 *
	 * <p>Turning this on makes the mining allowance refresh, which is an unlimited supply of free
	 * ore. Only enable it if you are running this as a short gag rather than a playable economy.
	 */
	public boolean resetTrialsOnLogin = false;

	/**
	 * Seconds between upsell broadcasts. Zero disables them, which is the default.
	 *
	 * <p>Left on, this is the fastest way to make someone uninstall: a marketing message to every
	 * player every couple of minutes, forever. Turn it on for a short gag, not a long game.
	 */
	public int upsellIntervalSeconds = 0;

	/** Play a sound when an action gets blocked. */
	public boolean blockedSound = true;

	private static Map<String, Boolean> defaultLocks() {
		Map<String, Boolean> locks = new LinkedHashMap<>();

		for (Feature feature : Feature.values()) {
			locks.put(feature.id, true);
		}

		locks.put(Feature.VITALITY.id, false);
		return locks;
	}

	private static Map<String, Integer> defaultCosts() {
		Map<String, Integer> defaults = new LinkedHashMap<>();

		for (Feature feature : Feature.values()) {
			defaults.put(feature.id, feature.defaultCost);
		}

		return defaults;
	}

	/**
	 * The survival budget, sized against a real critical path: about 6 breaks to get from bare
	 * hands to a stone pickaxe, then 7 iron ore (42 credits) to clear Mining Rights at 40 — well
	 * inside 64, with room to waste on gravel and disappointment.
	 */
	private static Map<String, Integer> defaultTrials() {
		Map<String, Integer> trials = new LinkedHashMap<>();

		for (Feature feature : Feature.values()) {
			trials.put(feature.id, 0);
		}

		trials.put(Feature.MINING.id, 64);
		trials.put(Feature.BUILDING.id, 16);
		trials.put(Feature.CRAFTING.id, 8);
		trials.put(Feature.CONTAINERS.id, 8);
		// Without these two a player starves or gets killed before earning anything.
		trials.put(Feature.EATING.id, 12);
		trials.put(Feature.COMBAT.id, 16);
		trials.put(Feature.JUMPING.id, 20);
		return trials;
	}

	public boolean isLocked(Feature feature) {
		return Boolean.TRUE.equals(lockedFeatures.getOrDefault(feature.id, feature != Feature.VITALITY));
	}

	public int trialUses(Feature feature) {
		return freeTrialUses.getOrDefault(feature.id, feature == Feature.JUMPING ? 20 : 0);
	}

	public int baseCostOf(Feature feature) {
		return costs.getOrDefault(feature.id, feature.defaultCost);
	}

	/** Hotbar slots available before buying any upgrades. */
	public int freeHotbarSlots() {
		return 9 - hotbarUpgradesAvailable();
	}

	/**
	 * Price of the next hotbar slot for a player who has bought {@code owned} already, scaled by
	 * the difficulty multiplier. Returns 0 when there is nothing left to buy.
	 */
	public int hotbarSlotCost(int owned) {
		if (owned < 0 || owned >= hotbarUpgradesAvailable()) {
			return 0;
		}

		return Math.max(1, (int) Math.round(hotbarSlotCosts.get(owned) * priceMultiplier));
	}

	public int hotbarUpgradesAvailable() {
		return enabled && hotbarPaywalled ? hotbarSlotCosts.size() : 0;
	}

	public static PaywallConfig load() {
		if (!Files.exists(PATH)) {
			PaywallConfig fresh = new PaywallConfig();
			fresh.save();
			return fresh;
		}

		try {
			return read();
		} catch (IOException | JsonSyntaxException e) {
			PaywallMod.LOGGER.warn("Could not read premiumcraft.json, falling back to defaults", e);
			return new PaywallConfig();
		}
	}

	static PaywallConfig read() throws IOException {
		try (Reader reader = Files.newBufferedReader(PATH)) {
			PaywallConfig loaded = GSON.fromJson(reader, PaywallConfig.class);

			if (loaded == null) {
				throw new JsonSyntaxException("Expected a config object");
			}

			// Hand-edited or older files may be missing whole sections.
			if (loaded.lockedFeatures == null) loaded.lockedFeatures = defaultLocks();
			if (loaded.freeTrialUses == null) loaded.freeTrialUses = defaultTrials();
			if (loaded.costs == null) loaded.costs = defaultCosts();
			if (loaded.priceMultiplier <= 0) loaded.priceMultiplier = 1.0;

			if (loaded.hotbarSlotCosts == null || loaded.hotbarSlotCosts.isEmpty()
					|| loaded.hotbarSlotCosts.size() > 8) {
				loaded.hotbarSlotCosts = new ArrayList<>(List.of(10, 15, 20, 25, 30));
			}

			loaded.applyPreset();
			return loaded;
		}
	}

	PaywallConfig copy() {
		return GSON.fromJson(GSON.toJsonTree(this), PaywallConfig.class);
	}

	public void save() {
		try {
			write();
		} catch (IOException e) {
			PaywallMod.LOGGER.warn("Could not write premiumcraft.json", e);
		}
	}

	void write() throws IOException {
		Files.createDirectories(PATH.getParent());
		Path temporary = Files.createTempFile(PATH.getParent(), "premiumcraft-", ".tmp");
		try {
			try (Writer writer = Files.newBufferedWriter(temporary)) {
				GSON.toJson(this, writer);
			}
			try {
				Files.move(temporary, PATH, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
						java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			} catch (java.nio.file.AtomicMoveNotSupportedException e) {
				Files.move(temporary, PATH, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			Files.deleteIfExists(temporary);
		}
	}

	/**
	 * Overlays the chosen preset onto the tunable fields. {@code custom} is a no-op, so anyone
	 * who wants to hand-balance can do so without the preset stamping over their work.
	 */
	private void applyPreset() {
		if (preset == null) {
			preset = "moderate";
		}

		switch (preset.toLowerCase()) {
			case "easy" -> {
				priceMultiplier = 0.4;
				upsellIntervalSeconds = 0;
			}
			case "moderate" -> {
				// The base costs are authored at this multiplier, so the numbers you see in
				// this file are the moderate numbers.
				priceMultiplier = 1.0;
				upsellIntervalSeconds = 0;
			}
			case "difficult" -> {
				priceMultiplier = 1.75;
				upsellIntervalSeconds = 90;
				startingCredits = 0;
			}
			default -> {
				// "custom" or anything unrecognised: leave the hand-tuned values alone.
			}
		}
	}

	public void setPriceMultiplier(double multiplier) {
		this.preset = "custom";
		this.priceMultiplier = Math.max(0.05, multiplier);
		save();
	}
}
