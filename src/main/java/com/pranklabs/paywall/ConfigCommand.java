package com.pranklabs.paywall;

import java.io.IOException;
import java.util.Arrays;
import java.util.function.Consumer;

import com.google.gson.JsonParseException;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

final class ConfigCommand {
    private ConfigCommand() {}

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("config").requires(PaywallCommand::isAdmin)
                .executes(context -> show(context.getSource()))
                .then(Commands.literal("feature").then(feature()
                        .then(Commands.literal("locked").executes(context -> lock(context, true)))
                        .then(Commands.literal("free").executes(context -> lock(context, false)))))
                .then(Commands.literal("trial").then(feature()
                        .then(Commands.argument("uses", IntegerArgumentType.integer(0))
                                .executes(ConfigCommand::trial))))
                .then(Commands.literal("armor")
                        .then(Commands.literal("bundled").executes(context -> armor(context.getSource(), true)))
                        .then(Commands.literal("separate").executes(context -> armor(context.getSource(), false))))
                .then(Commands.literal("hotbar")
                        .then(Commands.literal("locked").executes(context -> hotbar(context.getSource(), true)))
                        .then(Commands.literal("free").executes(context -> hotbar(context.getSource(), false))))
                .then(Commands.literal("reload").executes(context -> reload(context.getSource())));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> feature() {
        return Commands.argument("feature", StringArgumentType.word())
                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                        Arrays.stream(Feature.values()).map(feature -> feature.id), builder));
    }

    private static int show(CommandSourceStack source) {
        PaywallConfig config = PaywallMod.config();
        source.sendSuccess(() -> Component.literal("The Ore Exchange settings  ")
                .append(suggest("Reload file", "reload")), false);
        source.sendSuccess(() -> Component.literal("Hotbar: " + (config.hotbarPaywalled ? "locked" : "free") + " ")
                .append(suggest("Change", "hotbar " + (config.hotbarPaywalled ? "free" : "locked")))
                .append("  Armor: " + (config.bundleArmor ? "bundled" : "separate") + " ")
                .append(suggest("Change", "armor " + (config.bundleArmor ? "separate" : "bundled"))), false);
        for (Feature feature : Feature.values()) {
            if (!Gate.offered(feature)) continue;
            boolean locked = config.isLocked(feature);
            source.sendSuccess(() -> Component.literal(feature.id + ": " + (locked ? "locked " : "free "))
                    .append(suggest("Change", "feature " + feature.id + (locked ? " free" : " locked")))
                    .append("  ")
                    .append(suggest("Trial: " + config.trialUses(feature), "trial " + feature.id + " ")), false);
        }
        return 1;
    }

    private static Component suggest(String label, String command) {
        return Component.literal("[" + label + "]").withStyle(style -> style.withUnderlined(true)
                .withClickEvent(new ClickEvent.SuggestCommand("/premium config " + command)));
    }

    private static Feature resolve(CommandContext<CommandSourceStack> context) {
        String id = StringArgumentType.getString(context, "feature");
        Feature feature = Feature.byId(id);
        if (feature == null) context.getSource().sendFailure(Component.literal("Unknown feature: " + id));
        return feature;
    }

    private static int lock(CommandContext<CommandSourceStack> context, boolean locked) {
        Feature feature = resolve(context);
        if (feature == null) return 0;
        return update(context.getSource(), config -> config.lockedFeatures.put(feature.id, locked),
                feature.displayName + " is now " + (locked ? "locked." : "free."));
    }

    private static int trial(CommandContext<CommandSourceStack> context) {
        Feature feature = resolve(context);
        if (feature == null) return 0;
        int uses = IntegerArgumentType.getInteger(context, "uses");
        return update(context.getSource(), config -> config.freeTrialUses.put(feature.id, uses),
                feature.displayName + " trial allowance set to " + uses + ". Spent uses still count.");
    }

    private static int armor(CommandSourceStack source, boolean bundled) {
        return update(source, config -> config.bundleArmor = bundled,
                "Armor purchases are now " + (bundled ? "bundled." : "separate."));
    }

    private static int hotbar(CommandSourceStack source, boolean locked) {
        return update(source, config -> config.hotbarPaywalled = locked,
                locked ? "Extra hotbar slots are now locked." : "All hotbar slots are now free.");
    }

    private static int update(CommandSourceStack source, Consumer<PaywallConfig> edit, String message) {
        PaywallConfig updated = PaywallMod.config().copy();
        edit.accept(updated);
        try {
            updated.write();
        } catch (IOException e) {
            PaywallMod.LOGGER.warn("Could not save config", e);
            source.sendFailure(Component.literal("Could not save premiumcraft.json. No changes applied."));
            return 0;
        }
        apply(source, updated);
        source.sendSuccess(() -> Component.literal(message), true);
        return 1;
    }

    private static void apply(CommandSourceStack source, PaywallConfig config) {
        PaywallMod.replaceConfig(config);
        for (var player : source.getServer().getPlayerList().getPlayers()) {
            Locks.clearLockedSlotOverlay(player);
            Locks.tick(player);
        }
    }

    private static int reload(CommandSourceStack source) {
        try {
            apply(source, PaywallConfig.read());
        } catch (IOException | JsonParseException e) {
            PaywallMod.LOGGER.warn("Could not reload config", e);
            source.sendFailure(Component.literal("Could not reload premiumcraft.json. Active settings kept."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Reloaded premiumcraft.json."), true);
        return 1;
    }
}


