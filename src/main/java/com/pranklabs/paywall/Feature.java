package com.pranklabs.paywall;

import net.minecraft.ChatFormatting;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * Every capability the paywall holds hostage, priced in credits earned from resources.
 *
 * <p>Grouped into three tiers that also form the store's three product rows. Tiers unlock in
 * order, so the catalogue reads as a route rather than a price list — you are working towards
 * Comfort, not staring at twenty-five things you cannot afford.
 *
 * <p>Mining is deliberately the cheapest thing here and always must be. It is the bootstrap: a
 * player cannot earn credits without it, so anything priced below it would let someone spend
 * their way into a dead end.
 */
public enum Feature {
	// --- Survival: the things that stop you dying or making progress at all ---
	MINING("mining", "Mining Rights™", 40, Tier.SURVIVAL, Items.DIAMOND_PICKAXE,
			"Block removal is a premium interaction."),
	ARMOR("armor", "Armor Licence", 140, Tier.SURVIVAL, Items.IRON_CHESTPLATE,
			"Unlocks all four armor slots."),
	BOOTS("boots", "Footwear Subscription", 50, Tier.SURVIVAL, Items.IRON_BOOTS,
			"Shoes are a lifestyle upgrade, not a right."),
	DOORS("doors", "Threshold Access Pass", 55, Tier.SURVIVAL, Items.OAK_DOOR,
			"Doors are a managed entry solution."),
	HELMET("helmet", "Cranial Coverage Plan", 55, Tier.SURVIVAL, Items.IRON_HELMET,
			"Head protection is an optional add-on."),
	BUILDING("building", "Creative Placement Pass", 80, Tier.SURVIVAL, Items.BRICKS,
			"Placing blocks requires an active builder licence."),
	CONTAINERS("containers", "Cloud Storage Add-On", 105, Tier.SURVIVAL, Items.CHEST,
			"Your chests have been migrated to the cloud."),
	CRAFTING("crafting", "Artisan Tier", 140, Tier.SURVIVAL, Items.CRAFTING_TABLE,
			"Crafting is now an enterprise feature."),
	EATING("eating", "Nutrition Plan", 165, Tier.SURVIVAL, Items.BREAD,
			"Unlicensed calories are subject to a metabolic surcharge."),
	COMBAT("combat", "Combat Season Pass", 175, Tier.SURVIVAL, Items.IRON_SWORD,
			"Hitting things is a competitive advantage."),

	// --- Comfort: quality of life, once you are no longer dying ---
	BUCKETS("buckets", "Fluid Handling Certification", 85, Tier.COMFORT, Items.BUCKET,
			"Unlicensed liquid transport is a compliance risk."),
	OFFHAND("offhand", "Ambidexterity Licence", 65, Tier.COMFORT, Items.SHIELD,
			"Your second hand is billed separately from your first."),
	SPRINTING("sprinting", "Turbo Boost™", 60, Tier.COMFORT, Items.SUGAR,
			"Walking is free. Speed is not."),
	JUMPING("jumping", "Vertical Mobility DLC", 70, Tier.COMFORT, Items.RABBIT_FOOT,
			"The Y axis is sold separately."),
	LEGGINGS("leggings", "Lower Body Licence", 75, Tier.COMFORT, Items.IRON_LEGGINGS,
			"Trousers remain a paid tier in this region."),
	CHESTPLATE("chestplate", "Torso Protection Tier", 95, Tier.COMFORT, Items.IRON_CHESTPLATE,
			"Your vital organs are behind this paywall."),
	SLEEPING("sleeping", "Circadian Rhythm Subscription", 110, Tier.COMFORT, Items.PHANTOM_MEMBRANE,
			"Rest is a premium wellness feature."),
	FARMING("farming", "Agricultural Licence", 130, Tier.COMFORT, Items.WHEAT,
			"Soil is intellectual property."),
	VITALITY("vitality", "Extended Vitality Plan", 140, Tier.COMFORT, Items.GOLDEN_APPLE,
			"The free tier ships with six hearts."),

	// --- Luxury: the things you want once you have everything you need ---
	CHAT("chat", "Social Connectivity Plan", 45, Tier.LUXURY, Items.WRITABLE_BOOK,
			"Talking to your friends is a value-added service."),
	FISHING("fishing", "Angler's Permit", 80, Tier.LUXURY, Items.FISHING_ROD,
			"Recreational water use requires licensing."),
	REDSTONE("redstone", "Automation Licence", 115, Tier.LUXURY, Items.REDSTONE_TORCH,
			"Industrial control systems are enterprise-tier."),
	RIDING("riding", "Transit Pass", 120, Tier.LUXURY, Items.SADDLE,
			"Being carried is a convenience surcharge."),
	TRADING("trading", "Commerce Licence", 145, Tier.LUXURY, Items.EMERALD,
			"Villagers are contractors and we take a cut."),
	ENCHANTING("enchanting", "Arcane Services Agreement", 160, Tier.LUXURY, Items.ENCHANTING_TABLE,
			"Magic is licensed per seat, per table."),
	DAYLIGHT("daylight", "Nocturnal Operations Licence", 190, Tier.LUXURY, Items.TORCH,
			"Working after dark carries a night surcharge."),
	ENDER_STORAGE("ender_storage", "Cloud Storage Plus", 350, Tier.LUXURY, Items.ENDER_CHEST,
			"Cross-dimensional storage is billed at the enterprise rate."),
	ELYTRA("elytra", "Aviation Licence", 600, Tier.LUXURY, Items.ELYTRA,
			"Airspace access is negotiated per airframe.");

	/** The three product rows of the store, unlocked in order. */
	public boolean isArmorPiece() {
		return this == BOOTS || this == HELMET || this == LEGGINGS || this == CHESTPLATE;
	}

	public enum Tier {
		SURVIVAL("Survival", ChatFormatting.RED, 0),
		COMFORT("Comfort", ChatFormatting.YELLOW, 5),
		LUXURY("Luxury", ChatFormatting.AQUA, 5);

		public final String displayName;
		public final ChatFormatting color;
		/** How many of the previous tier must be owned before this one opens. */
		public final int requiredFromPrevious;

		Tier(String displayName, ChatFormatting color, int requiredFromPrevious) {
			this.displayName = displayName;
			this.color = color;
			this.requiredFromPrevious = requiredFromPrevious;
		}

		public Tier previous() {
			return this == SURVIVAL ? null : values()[ordinal() - 1];
		}
	}

	/** Stable key used in the config, in save files, and as a command argument. */
	public final String id;
	public final String displayName;
	/** Base cost in credits, before the server's price multiplier. */
	public final int defaultCost;
	public final Tier tier;
	public final Item icon;
	public final String pitch;

	Feature(String id, String displayName, int defaultCost, Tier tier, Item icon, String pitch) {
		this.id = id;
		this.displayName = displayName;
		this.defaultCost = defaultCost;
		this.tier = tier;
		this.icon = icon;
		this.pitch = pitch;
	}

	/** Config cost scaled by the server's difficulty multiplier, never below 1. */
	public int cost() {
		PaywallConfig config = PaywallMod.config();
		return Math.max(1, (int) Math.round(config.baseCostOf(this) * config.priceMultiplier));
	}

	public String costLabel() {
		return cost() + " cr";
	}

	/** Full price of everything, undiscounted. */
	public static int totalCost() {
		int total = 0;

		for (Feature feature : values()) {
			total += feature.cost();
		}

		return total;
	}

	public static Feature byId(String id) {
		for (Feature feature : values()) {
			if (feature.id.equalsIgnoreCase(id)) {
				return feature;
			}
		}

		return null;
	}
}
