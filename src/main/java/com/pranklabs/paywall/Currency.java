package com.pranklabs.paywall;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * What the exchange accepts, and what each unit is worth in credits.
 *
 * <p>Raw ores are accepted alongside ingots on purpose: smelting needs a furnace, a furnace is a
 * container, and containers are locked — so requiring ingots would make the opening unwinnable.
 *
 * <p>Rates are deliberately steep at the top. Coal will get you moving, but the difference
 * between grinding and progressing is whether you go deep, and that is the decision the whole
 * economy is built around.
 */
public enum Currency {
	COAL(Items.COAL, 1),
	RAW_COPPER(Items.RAW_COPPER, 2),
	COPPER(Items.COPPER_INGOT, 3),
	REDSTONE(Items.REDSTONE, 3),
	LAPIS(Items.LAPIS_LAZULI, 4),
	QUARTZ(Items.QUARTZ, 6),
	RAW_IRON(Items.RAW_IRON, 6),
	AMETHYST(Items.AMETHYST_SHARD, 8),
	IRON(Items.IRON_INGOT, 8),
	RAW_GOLD(Items.RAW_GOLD, 12),
	GOLD(Items.GOLD_INGOT, 15),
	EMERALD(Items.EMERALD, 30),
	DIAMOND(Items.DIAMOND, 60),
	ANCIENT_DEBRIS(Items.ANCIENT_DEBRIS, 120),
	NETHERITE(Items.NETHERITE_INGOT, 500),
	NETHER_STAR(Items.NETHER_STAR, 1500);

	public final Item item;
	public final int credits;

	Currency(Item item, int credits) {
		this.item = item;
		this.credits = credits;
	}

	/** Credits per unit, or 0 if the exchange does not accept this item. */
	public static int rateOf(Item item) {
		for (Currency currency : values()) {
			if (currency.item == item) {
				return currency.credits;
			}
		}

		return 0;
	}

	/** The handful shown on the exchange-rate shelf in the store. */
	public static Currency[] showcase() {
		return new Currency[] { COAL, RAW_IRON, GOLD, EMERALD, DIAMOND, ANCIENT_DEBRIS, NETHERITE };
	}
}
