package com.pranklabs.paywall;

import java.util.List;
import java.util.random.RandomGenerator;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * Everything the mod says out loud.
 *
 * <p>The onboarding is deliberately withheld. A new player gets a warm, meaningless welcome and
 * nothing else — the rules are explained at the exact moment they first run into one, because
 * being told "you cannot mine" before you have tried to mine is a manual, and discovering it
 * mid-swing is a game.
 */
public final class Nag {
	private static final RandomGenerator RANDOM = RandomGenerator.getDefault();

	private static final List<String> UPSELLS = List.of(
			"Diamonds are worth 60 credits. Coal is worth one. Choose wisely.",
			"Your ores are just credits that haven't been deposited yet.",
			"Premium members report 40% more fun. Source: us.",
			"Bring netherite and stop reading these messages forever.",
			"Gravity remains free during the promotional period."
	);

	private static int upsellTimer = 0;

	private Nag() {
	}

	// --- onboarding ---------------------------------------------------------------------

	/** Deliberately says nothing useful. The joke only works if they walk in unaware. */
	public static void welcome(ServerPlayer player) {
		title(player,
				Component.literal("THE ORE EXCHANGE").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
				Component.literal("Your free trial has begun").withStyle(ChatFormatting.GRAY));

		player.sendSystemMessage(Component.literal("Welcome to ").withStyle(ChatFormatting.GRAY)
				.append(Component.literal("The Ore Exchange")
						.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
				.append(Component.literal("! Enjoy your stay.").withStyle(ChatFormatting.GRAY)));
	}

	/**
	 * The reveal. Fires once, the very first time any rule refuses a player, and is the only
	 * place the economy is ever spelled out.
	 */
	private static void explainTheRules(ServerPlayer player, Feature feature) {
		title(player,
				Component.literal("PREMIUM REQUIRED").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
				Component.literal(feature.displayName).withStyle(ChatFormatting.GRAY));

		player.sendSystemMessage(Component.empty());
		player.sendSystemMessage(Component.literal("  That one is part of ")
				.withStyle(ChatFormatting.GRAY)
				.append(Component.literal("The Ore Exchange").withStyle(ChatFormatting.GOLD))
				.append(Component.literal(".").withStyle(ChatFormatting.GRAY)));
		player.sendSystemMessage(Component.literal("  Most of what you'd call \"the game\" is a "
				+ "paid feature now.").withStyle(ChatFormatting.GRAY));
		player.sendSystemMessage(Component.empty());
		player.sendSystemMessage(Component.literal("  The good news: we accept ")
				.withStyle(ChatFormatting.GRAY)
				.append(Component.literal("ore").withStyle(ChatFormatting.WHITE))
				.append(Component.literal(", not money.").withStyle(ChatFormatting.GRAY)));
		player.sendSystemMessage(Component.literal("  Mine it, deposit it, spend the credits. ")
				.withStyle(ChatFormatting.GRAY).append(storeLink()));
		player.sendSystemMessage(Component.empty());

		sound(player, SoundEvents.VILLAGER_NO);
	}

	/** Second beat: they have credits but have not spent any yet. */
	public static void explainSpending(ServerPlayer player, int balance) {
		player.sendSystemMessage(Component.literal("  You're holding ").withStyle(ChatFormatting.GRAY)
				.append(Component.literal(balance + " credits").withStyle(ChatFormatting.GOLD))
				.append(Component.literal(". Spend them in the store. Start with ")
						.withStyle(ChatFormatting.GRAY))
				.append(Component.literal("Mining Rights").withStyle(ChatFormatting.WHITE))
				.append(Component.literal(", it pays for itself. ").withStyle(ChatFormatting.GRAY))
				.append(storeLink()));
	}

	// --- refusals -----------------------------------------------------------------------

	/** Told them no. First refusal ever gets the full explanation; after that, one line. */
	public static void blocked(ServerPlayer player, Feature feature) {
		if (Accounts.firstTime(player.getUUID(), "rules")) {
			explainTheRules(player, feature);
			return;
		}

		int balance = Accounts.balance(player.getUUID());
		int cost = feature.cost();

		actionBar(player, Component.literal("✖ " + feature.displayName + ": " + cost + " cr")
				.withStyle(ChatFormatting.RED)
				.append(Component.literal("  (you have " + balance + ")")
						.withStyle(ChatFormatting.DARK_GRAY)));

		// The chat line only repeats the first time each individual feature bites.
		if (Accounts.firstTime(player.getUUID(), "blocked_" + feature.id)) {
			player.sendSystemMessage(Component.literal("[Premium] ").withStyle(ChatFormatting.GOLD)
					.append(Component.literal(feature.pitch + " ").withStyle(ChatFormatting.GRAY))
					.append(storeLink()));
		}

		if (PaywallMod.config().blockedSound) {
			sound(player, SoundEvents.VILLAGER_NO);
		}
	}

	/** Hotbar slots are bought individually, so they get their own refusal. */
	public static void hotbarLocked(ServerPlayer player, int slotNumber, int cost) {
		actionBar(player, Component.literal("✖ Hotbar slot " + slotNumber + ": " + cost + " cr")
				.withStyle(ChatFormatting.RED));

		// Never let the hotbar be the thing that introduces the mod. Players scroll within
		// seconds of spawning, so this would otherwise jump ahead of the reveal and explain
		// slot pricing before they know what Premiumcraft is. The barriers say it visually.
		if (!Accounts.hasSeen(player.getUUID(), "rules")) {
			return;
		}

		if (Accounts.firstTime(player.getUUID(), "hotbar")) {
			player.sendSystemMessage(Component.literal("[Premium] ").withStyle(ChatFormatting.GOLD)
					.append(Component.literal("The free tier includes "
							+ PaywallMod.config().freeHotbarSlots()
							+ " hotbar slots. The rest are sold individually. ")
							.withStyle(ChatFormatting.GRAY))
					.append(storeLink()));
		}

		if (PaywallMod.config().blockedSound) {
			sound(player, SoundEvents.VILLAGER_NO);
		}
	}

	public static void trialWarning(ServerPlayer player, Feature feature, int remaining) {
		String trialName = switch (feature) {
			case JUMPING -> "Vertical Mobility";
			case MINING -> "Mining Rights";
			default -> feature.displayName;
		};
		if (remaining == 0) {
			title(player,
					Component.literal("TRIAL EXPIRED").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
					Component.literal(feature.displayName + ": " + feature.costLabel())
							.withStyle(ChatFormatting.GRAY));

			player.sendSystemMessage(Component.literal(trialName + " trial: 0 uses left. ").withStyle(ChatFormatting.RED).append(storeLink()));

			sound(player, SoundEvents.VILLAGER_NO);
			return;
		}

		if (feature == Feature.JUMPING || remaining <= 3 || remaining % 10 == 0) {
			actionBar(player, Component.literal(trialName + " trial: " + remaining
					+ (remaining == 1 ? " use left" : " uses left"))
					.withStyle(ChatFormatting.YELLOW));
		}
	}

	public static void purchased(ServerPlayer player, String product, int spent) {
		title(player, Component.literal("PURCHASED").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD),
				Component.literal(product).withStyle(ChatFormatting.GRAY));

		sound(player, SoundEvents.PLAYER_LEVELUP);
	}

	/**
	 * Periodic marketing. Off by default, and never sent to anyone who has bought everything —
	 * there is nothing left to sell them and the joke has run its course.
	 */
	public static void tickUpsell(Iterable<ServerPlayer> players) {
		int interval = PaywallMod.config().upsellIntervalSeconds;

		if (!PaywallMod.config().enabled || interval <= 0) {
			return;
		}

		if (++upsellTimer < interval * 20) {
			return;
		}

		upsellTimer = 0;
		String pitch = UPSELLS.get(RANDOM.nextInt(UPSELLS.size()));

		for (ServerPlayer player : players) {
			if (Gate.ownsEverything(player)) {
				continue;
			}

			player.sendSystemMessage(Component.literal("[Premium] ").withStyle(ChatFormatting.GOLD)
					.append(Component.literal(pitch + " ").withStyle(ChatFormatting.GRAY))
					.append(storeLink()));
		}
	}

	private static Component storeLink() {
		return Component.literal("[STORE]")
				.withStyle(style -> style
						.withColor(ChatFormatting.AQUA)
						.withBold(true)
						.withClickEvent(new ClickEvent.RunCommand("/premium store"))
						.withHoverEvent(new HoverEvent.ShowText(
								Component.literal("Open the exchange"))));
	}

	/** 26.2 dropped Entity#playNotifySound, so sounds go through the level instead. */
	public static void sound(ServerPlayer player, SoundEvent event) {
		player.level().playSound(null, player.blockPosition(), event, SoundSource.MASTER, 1.0F, 1.0F);
	}

	public static void actionBar(ServerPlayer player, Component message) {
		player.connection.send(new ClientboundSetActionBarTextPacket(message));
	}

	public static void title(ServerPlayer player, Component title, Component subtitle) {
		player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
		player.connection.send(new ClientboundSetTitleTextPacket(title));
	}
}


