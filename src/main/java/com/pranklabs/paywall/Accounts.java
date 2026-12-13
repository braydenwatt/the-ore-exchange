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
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

/**
 * Per-player save data, keyed by UUID so it survives reconnects and name changes.
 *
 * <p>One record per player: what they own, what they have banked, and how much of each free trial
 * they have burned through. Trials are persisted deliberately — leaving them in memory meant a
 * relog handed out a fresh mining allowance, which in ore mode is an infinite money glitch.
 *
 * <p>Trial counters tick on every block break, so writes are batched: mutations mark the store
 * dirty and {@link #tickAutosave()} flushes at most once every 30 seconds, plus on disconnect and
 * on shutdown.
 */
public final class Accounts {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir()
			.resolve("premiumcraft-accounts.json");

	private static final int AUTOSAVE_INTERVAL_TICKS = 600;

	private static Map<String, PlayerData> players = new LinkedHashMap<>();
	private static boolean dirty = false;
	private static int sinceSave = 0;

	private Accounts() {
	}

	/** One player's entire footprint. Name and lastSeen exist purely so the file reads well. */
	public static class PlayerData {
		String name = "";
		int credits = 0;
		List<String> owned = new ArrayList<>();
		Map<String, Integer> trialsUsed = new LinkedHashMap<>();
		String lastSeen = "";
		boolean seeded = false;
		int hotbarUnlocks = 0;
		List<String> lessonsSeen = new ArrayList<>();
	}

	/** Non-consuming check, for deciding whether a lesson is safe to show yet. */
	public static boolean hasSeen(UUID player, String lesson) {
		List<String> seen = of(player).lessonsSeen;
		return seen != null && seen.contains(lesson);
	}

	/**
	 * One-shot tutorial beats. The mod explains itself the first time a rule bites rather than
	 * up front, so returning true means this is the first time and the long version is due.
	 */
	public static boolean firstTime(UUID player, String lesson) {
		PlayerData data = of(player);

		if (data.lessonsSeen == null) {
			data.lessonsSeen = new ArrayList<>();
		}

		if (data.lessonsSeen.contains(lesson)) {
			return false;
		}

		data.lessonsSeen.add(lesson);
		markDirty();
		return true;
	}

	/** How many hotbar slots this player has bought beyond the free tier. */
	public static int hotbarUnlocks(UUID player) {
		return of(player).hotbarUnlocks;
	}

	public static void addHotbarUnlock(UUID player) {
		of(player).hotbarUnlocks++;
		save();
	}

	public static void setHotbarUnlocks(UUID player, int count) {
		of(player).hotbarUnlocks = Math.max(0, count);
		save();
	}

	/** One-time welcome balance, so a brand new player is not staring at a zero. */
	public static void grantStartingCredits(UUID player, int amount) {
		PlayerData data = of(player);

		if (data.seeded) {
			return;
		}

		data.seeded = true;

		if (amount > 0) {
			data.credits += amount;
		}

		save();
	}

	/** Legacy shape, read once so existing saves are not thrown away. */
	private static class LegacyData {
		Map<String, List<String>> owned;
		Map<String, Integer> credits;
	}

	private static PlayerData of(UUID player) {
		return players.computeIfAbsent(player.toString(), key -> new PlayerData());
	}

	// --- persistence --------------------------------------------------------------------

	public static void load() {
		players = new LinkedHashMap<>();
		dirty = false;

		if (!Files.exists(PATH)) {
			return;
		}

		try (Reader reader = Files.newBufferedReader(PATH)) {
			Wrapper loaded = GSON.fromJson(reader, Wrapper.class);

			if (loaded != null && loaded.players != null && !loaded.players.isEmpty()) {
				players = loaded.players;
				return;
			}
		} catch (IOException | RuntimeException e) {
			PaywallMod.LOGGER.warn("Could not read premiumcraft-accounts.json", e);
		}

		migrateLegacy();
	}

	/** Pulls forward the old {owned:{}, credits:{}} layout into per-player records. */
	private static void migrateLegacy() {
		try (Reader reader = Files.newBufferedReader(PATH)) {
			LegacyData legacy = GSON.fromJson(reader, LegacyData.class);

			if (legacy == null || (legacy.owned == null && legacy.credits == null)) {
				return;
			}

			if (legacy.owned != null) {
				legacy.owned.forEach((uuid, list) ->
						players.computeIfAbsent(uuid, key -> new PlayerData()).owned =
								new ArrayList<>(list));
			}

			if (legacy.credits != null) {
				legacy.credits.forEach((uuid, amount) ->
						players.computeIfAbsent(uuid, key -> new PlayerData()).credits = amount);
			}

			PaywallMod.LOGGER.info("Migrated {} account(s) to the per-player save format",
					players.size());
			save();
		} catch (IOException | RuntimeException e) {
			PaywallMod.LOGGER.warn("Could not migrate legacy accounts file", e);
		}
	}

	private static class Wrapper {
		Map<String, PlayerData> players = new LinkedHashMap<>();
	}

	public static void save() {
		try {
			Files.createDirectories(PATH.getParent());

			Wrapper wrapper = new Wrapper();
			wrapper.players = players;

			try (Writer writer = Files.newBufferedWriter(PATH)) {
				GSON.toJson(wrapper, writer);
			}

			dirty = false;
			sinceSave = 0;
		} catch (IOException e) {
			PaywallMod.LOGGER.warn("Could not write premiumcraft-accounts.json", e);
		}
	}

	/** Called once per server tick; batches the high-frequency trial writes. */
	public static void tickAutosave() {
		if (!dirty) {
			return;
		}

		if (++sinceSave >= AUTOSAVE_INTERVAL_TICKS) {
			save();
		}
	}

	private static void markDirty() {
		dirty = true;
	}

	/** Records who this UUID belongs to, so the save file is readable by a human. */
	public static void touch(ServerPlayer player) {
		PlayerData data = of(player.getUUID());
		data.name = player.getName().getString();
		markDirty();
	}

	public static void noteDisconnect(ServerPlayer player) {
		of(player.getUUID()).lastSeen = player.getName().getString();
		save();
	}

	// --- entitlements -------------------------------------------------------------------

	public static boolean owns(UUID player, Feature feature) {
		return of(player).owned.contains(feature.id);
	}

	public static void grant(UUID player, Feature feature) {
		PlayerData data = of(player);

		if (!data.owned.contains(feature.id)) {
			data.owned.add(feature.id);
			save();
		}
	}

	public static void grantAll(UUID player) {
		PlayerData data = of(player);

		for (Feature feature : Feature.values()) {
			if (!data.owned.contains(feature.id)) {
				data.owned.add(feature.id);
			}
		}

		save();
	}

	public static void revokeAll(UUID player) {
		PlayerData data = of(player);
		data.owned.clear();
		data.trialsUsed.clear();
		save();
	}

	public static int ownedCount(UUID player) {
		return of(player).owned.size();
	}

	// --- credits ------------------------------------------------------------------------

	public static int balance(UUID player) {
		return of(player).credits;
	}

	public static void deposit(UUID player, int amount) {
		if (amount > 0) {
			of(player).credits += amount;
			save();
		}
	}

	/** Spends credits only if the player can afford the whole cost. */
	public static boolean charge(UUID player, int amount) {
		PlayerData data = of(player);

		if (data.credits < amount) {
			return false;
		}

		data.credits -= amount;
		save();
		return true;
	}

	public static void setCredits(UUID player, int amount) {
		of(player).credits = Math.max(0, amount);
		save();
	}

	// --- trials -------------------------------------------------------------------------

	public static int trialRemaining(UUID player, Feature feature) {
		int total = PaywallMod.config().trialUses(feature);
		return Math.max(0, total - of(player).trialsUsed.getOrDefault(feature.id, 0));
	}

	public static void consumeTrial(UUID player, Feature feature) {
		of(player).trialsUsed.merge(feature.id, 1, Integer::sum);
		markDirty();
	}

	public static void resetTrials(UUID player) {
		of(player).trialsUsed.clear();
		save();
	}
}
