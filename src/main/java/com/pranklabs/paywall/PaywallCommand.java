package com.pranklabs.paywall;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.pranklabs.paywall.store.StoreMenu;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

/** {@code /paywall}. Admin subcommands require permission level 2. */
public final class PaywallCommand {
	private PaywallCommand() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
				dispatcher.register(Commands.literal("premium")
						.executes(ctx -> openStore(ctx.getSource()))
						.then(Commands.literal("store")
								.executes(ctx -> openStore(ctx.getSource())))
						.then(ConfigCommand.build())
						.then(Commands.literal("balance")
								.executes(ctx -> balance(ctx.getSource())))
						.then(Commands.literal("status")
								.executes(ctx -> status(ctx.getSource())))
						.then(Commands.literal("rates")
								.executes(ctx -> rates(ctx.getSource())))
						.then(Commands.literal("difficulty")
								.requires(PaywallCommand::isAdmin)
								.executes(ctx -> showDifficulty(ctx.getSource()))
								.then(Commands.argument("multiplier", DoubleArgumentType.doubleArg(0.05, 10.0))
										.executes(ctx -> setDifficulty(ctx.getSource(),
												DoubleArgumentType.getDouble(ctx, "multiplier")))))
						.then(Commands.literal("credits")
								.requires(PaywallCommand::isAdmin)
								.then(Commands.argument("target", EntityArgument.player())
										.then(Commands.argument("amount", IntegerArgumentType.integer(0))
												.executes(ctx -> setCredits(ctx.getSource(),
														EntityArgument.getPlayer(ctx, "target"),
														IntegerArgumentType.getInteger(ctx, "amount"))))))
						.then(Commands.literal("refund")
								.requires(PaywallCommand::isAdmin)
								.executes(ctx -> refund(ctx.getSource(), ctx.getSource().getPlayerOrException()))
								.then(Commands.argument("target", EntityArgument.player())
										.executes(ctx -> refund(ctx.getSource(),
												EntityArgument.getPlayer(ctx, "target")))))
						.then(Commands.literal("relock")
								.requires(PaywallCommand::isAdmin)
								.executes(ctx -> relock(ctx.getSource(), ctx.getSource().getPlayerOrException()))
								.then(Commands.argument("target", EntityArgument.player())
										.executes(ctx -> relock(ctx.getSource(),
												EntityArgument.getPlayer(ctx, "target")))))));
	}

	static boolean isAdmin(CommandSourceStack source) {
		return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
	}

	private static int openStore(CommandSourceStack source) throws CommandSyntaxException {
		StoreMenu.open(source.getPlayerOrException());
		return Command.SINGLE_SUCCESS;
	}

	private static int balance(CommandSourceStack source) throws CommandSyntaxException {
		ServerPlayer player = source.getPlayerOrException();

		source.sendSuccess(() -> Component.literal("Balance: ").withStyle(ChatFormatting.GRAY)
				.append(Component.literal(Accounts.balance(player.getUUID()) + " credits")
						.withStyle(ChatFormatting.GOLD)), false);

		return Command.SINGLE_SUCCESS;
	}

	private static int rates(CommandSourceStack source) {
		source.sendSuccess(() -> Component.literal("── Accepted currency ──")
				.withStyle(ChatFormatting.GOLD), false);

		for (Currency currency : Currency.values()) {
			String name = new net.minecraft.world.item.ItemStack(currency.item)
					.getHoverName().getString();

			source.sendSuccess(() -> Component.literal(" " + name + ": ")
					.withStyle(ChatFormatting.GRAY)
					.append(Component.literal(currency.credits + " cr each")
							.withStyle(ChatFormatting.YELLOW)), false);
		}

		return Command.SINGLE_SUCCESS;
	}

	private static int status(CommandSourceStack source) throws CommandSyntaxException {
		ServerPlayer player = source.getPlayerOrException();

		source.sendSuccess(() -> Component.literal("── Your plan ── ")
				.withStyle(ChatFormatting.GOLD)
				.append(Component.literal(Accounts.balance(player.getUUID()) + " cr")
						.withStyle(ChatFormatting.YELLOW)), false);

		for (Feature feature : Feature.values()) {
			if (!Gate.offered(feature)) continue;
			boolean unlocked = Gate.unlocked(player, feature);
			int trial = Gate.trialRemaining(player, feature);

			Component state;

			if (unlocked) {
				state = Component.literal(!PaywallMod.config().enabled || !PaywallMod.config().isLocked(feature)
						? "free" : Gate.exempt(player) ? "operator bypass" : "unlocked").withStyle(ChatFormatting.GREEN);
			} else if (trial > 0) {
				state = Component.literal("trial, " + trial + " left").withStyle(ChatFormatting.YELLOW);
			} else {
				state = Component.literal("locked, " + feature.costLabel())
						.withStyle(ChatFormatting.RED);
			}

			source.sendSuccess(() -> Component.literal(" " + feature.displayName + ": ")
					.withStyle(ChatFormatting.GRAY).append(state), false);
		}

		return Command.SINGLE_SUCCESS;
	}

	private static int showDifficulty(CommandSourceStack source) {
		double multiplier = PaywallMod.config().priceMultiplier;

		source.sendSuccess(() -> Component.literal("Price multiplier: ")
				.withStyle(ChatFormatting.GRAY)
				.append(Component.literal(String.format("%.2f", multiplier))
						.withStyle(ChatFormatting.GOLD))
				.append(Component.literal("  (all " + Feature.values().length + " features cost "
						+ Feature.totalCost() + " cr from scratch)")
						.withStyle(ChatFormatting.DARK_GRAY)), false);

		return Command.SINGLE_SUCCESS;
	}

	private static int setDifficulty(CommandSourceStack source, double multiplier) {
		PaywallMod.config().setPriceMultiplier(multiplier);
		StoreMenu.refreshAll();

		source.sendSuccess(() -> Component.literal("Price multiplier set to ")
				.withStyle(ChatFormatting.GRAY)
				.append(Component.literal(String.format("%.2f", multiplier))
						.withStyle(ChatFormatting.GOLD))
				.append(Component.literal(". Everything now costs " + Feature.totalCost() + " cr.")
						.withStyle(ChatFormatting.GRAY)), true);

		return Command.SINGLE_SUCCESS;
	}

	private static int setCredits(CommandSourceStack source, ServerPlayer target, int amount) {
		Accounts.setCredits(target.getUUID(), amount);
		StoreMenu.refreshAll();

		source.sendSuccess(() -> Component.literal("Set " + target.getName().getString()
				+ " to " + amount + " credits").withStyle(ChatFormatting.GREEN), true);

		return Command.SINGLE_SUCCESS;
	}

	private static int refund(CommandSourceStack source, ServerPlayer target) {
		Accounts.grantAll(target.getUUID());
		Accounts.resetTrials(target.getUUID());
		StoreMenu.refreshAll();

		target.sendSystemMessage(Component.literal("Everything has been unlocked on your account.")
				.withStyle(ChatFormatting.GREEN));
		source.sendSuccess(() -> Component.literal("Unlocked everything for "
				+ target.getName().getString()).withStyle(ChatFormatting.GREEN), true);

		return Command.SINGLE_SUCCESS;
	}

	private static int relock(CommandSourceStack source, ServerPlayer target) {
		Accounts.revokeAll(target.getUUID());
		StoreMenu.refreshAll();

		target.sendSystemMessage(Component.literal("Your unlocks have been revoked.")
				.withStyle(ChatFormatting.RED));
		source.sendSuccess(() -> Component.literal("Revoked " + target.getName().getString())
				.withStyle(ChatFormatting.RED), true);

		return Command.SINGLE_SUCCESS;
	}
}
