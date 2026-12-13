package com.pranklabs.paywall;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * A paywall that takes ore instead of money.
 *
 * <p>Server-side only: install it on the server and every vanilla client is paywalled with no mod
 * of their own. No real currency is involved anywhere — players earn credits by depositing
 * resources and spend them on ordinary game verbs.
 */
public class PaywallMod implements ModInitializer {
	public static final String MOD_ID = "premiumcraft";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static PaywallConfig config;

	@Override
	public void onInitialize() {
		config = PaywallConfig.load();
		Accounts.load();

		Locks.register();
		PaywallCommand.register();

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			Accounts.touch(handler.player);

			if (config.resetTrialsOnLogin) {
				Accounts.resetTrials(handler.player.getUUID());
			}

			Accounts.grantStartingCredits(handler.player.getUUID(), config.startingCredits);
			Nag.welcome(handler.player);
		});

		// Flush on the way out so a crash cannot cost a player their progress.
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
				Accounts.noteDisconnect(handler.player));

		ServerTickEvents.END_SERVER_TICK.register(PaywallMod::onServerTick);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> Accounts.save());

		LOGGER.info("Premium Exchange open. {} features, {} accepted currencies, "
						+ "everything costs {} cr at {}x.",
				Feature.values().length, Currency.values().length,
				Feature.totalCost(), config.priceMultiplier);
	}

	private static void onServerTick(MinecraftServer server) {
		Accounts.tickAutosave();

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			Locks.tick(player);
		}

		if (config.enabled) Nag.tickUpsell(server.getPlayerList().getPlayers());
	}

	public static PaywallConfig config() {
		return config;
	}

	static void replaceConfig(PaywallConfig replacement) {
		config = replacement;
		com.pranklabs.paywall.store.StoreMenu.refreshAll();
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
