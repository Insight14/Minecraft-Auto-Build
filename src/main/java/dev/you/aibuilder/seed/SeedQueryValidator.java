package dev.you.aibuilder.seed;

import dev.you.aibuilder.llm.SeedQuery;
import dev.you.aibuilder.llm.SeedQuery.SeedNeed;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validates LLM-parsed {@link SeedQuery} instances against known Cubiomes structures/biomes
 * and provides a deterministic keyword fallback when the LLM is unavailable.
 */
public final class SeedQueryValidator {
	public static final String PINNED_MC_VERSION = "1.21.1";

	public static final Set<String> KNOWN_STRUCTURES = Set.of(
			"village", "outpost", "stronghold", "ruined_portal",
			"monument", "mansion", "swamp_hut", "desert_pyramid",
			"jungle_temple", "ancient_city", "trial_chambers", "igloo", "shipwreck");

	public static final Set<String> KNOWN_BIOMES = Set.of(
			"plains", "sunflower_plains", "forest", "flower_forest", "birch_forest", "dark_forest",
			"taiga", "snowy_taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga",
			"desert", "savanna", "savanna_plateau", "windswept_savanna",
			"jungle", "sparse_jungle", "bamboo_jungle",
			"swamp", "mangrove_swamp", "cherry_grove", "meadow", "grove",
			"mountains", "windswept_hills", "windswept_forest", "stony_peaks", "jagged_peaks",
			"frozen_peaks", "snowy_slopes", "snowy_plains", "badlands", "wooded_badlands",
			"eroded_badlands", "mushroom_fields", "beach", "stony_shore", "ocean", "deep_ocean");

	private static final Pattern DIST_PATTERN = Pattern.compile("within\\s+(\\d{2,4})\\s*(?:blocks|m)?");

	private SeedQueryValidator() {
	}

	public static SeedQuery validateAndNormalize(SeedQuery raw, String pinnedVersion) {
		if (raw == null || raw.needs() == null || raw.needs().isEmpty()) {
			throw new IllegalArgumentException("SeedQuery must contain at least one need");
		}
		List<SeedNeed> cleanNeeds = new ArrayList<>();
		for (SeedNeed n : raw.needs()) {
			if (n == null || n.type() == null || n.type().isBlank()) {
				continue;
			}
			String type = n.type().trim().toLowerCase(Locale.ROOT);
			String biome = n.biome() == null ? null : n.biome().trim().toLowerCase(Locale.ROOT).replace("minecraft:", "");
			int dist = (n.maxDistFromSpawn() == null || n.maxDistFromSpawn() <= 0)
					? 500
					: Math.min(5000, n.maxDistFromSpawn());

			if ("biome".equals(type)) {
				if (biome == null || !isKnownBiome(biome)) {
					throw new IllegalArgumentException("Unknown biome in SeedQuery: '" + n.biome() + "'");
				}
				cleanNeeds.add(new SeedNeed("biome", biome, dist));
			} else if (KNOWN_STRUCTURES.contains(type)) {
				if (biome != null && !biome.isBlank() && !isKnownBiome(biome)) {
					throw new IllegalArgumentException("Unknown biome filter for " + type + ": '" + n.biome() + "'");
				}
				cleanNeeds.add(new SeedNeed(type, (biome != null && biome.isBlank()) ? null : biome, dist));
			} else {
				throw new IllegalArgumentException("Unknown structure type in SeedQuery: '" + n.type() + "'");
			}
		}
		if (cleanNeeds.isEmpty()) {
			throw new IllegalArgumentException("SeedQuery had no valid structure or biome needs");
		}
		List<String> cleanPrefs = raw.preferences() == null ? List.of() : List.copyOf(raw.preferences());
		return new SeedQuery(pinnedVersion, List.copyOf(cleanNeeds), cleanPrefs);
	}

	public static SeedQuery parseFallback(String text, String pinnedVersion) {
		String lower = text == null ? "" : text.toLowerCase(Locale.ROOT);
		int dist = 500;
		Matcher m = DIST_PATTERN.matcher(lower);
		if (m.find()) {
			dist = Math.max(100, Math.min(5000, Integer.parseInt(m.group(1))));
		}

		String detectedBiome = null;
		for (String b : List.of("desert", "cherry_grove", "taiga", "snowy_taiga", "jungle", "savanna",
				"mangrove_swamp", "swamp", "badlands", "plains", "meadow", "mushroom_fields")) {
			if (lower.contains(b.replace('_', ' ')) || lower.contains(b)) {
				detectedBiome = b;
				break;
			}
		}

		List<SeedNeed> needs = new ArrayList<>();
		for (String struct : KNOWN_STRUCTURES) {
			String spaced = struct.replace('_', ' ');
			if (lower.contains(spaced) || lower.contains(struct)) {
				String structBiome = "village".equals(struct) ? detectedBiome : null;
				needs.add(new SeedNeed(struct, structBiome, Math.min(dist, 400)));
			}
		}

		final String targetBiome = detectedBiome;
		if (lower.contains("mountain") || lower.contains("peak")) {
			needs.add(new SeedNeed("biome", "mountains", dist));
		} else if (targetBiome != null && needs.stream().noneMatch(n -> targetBiome.equals(n.biome()))) {
			needs.add(new SeedNeed("biome", targetBiome, dist));
		}

		if (needs.isEmpty()) {
			needs.add(new SeedNeed("village", null, dist));
		}
		return new SeedQuery(pinnedVersion, List.copyOf(needs), List.of());
	}

	public static boolean isKnownBiome(String biome) {
		if (biome == null || biome.isBlank()) {
			return false;
		}
		String norm = biome.trim().toLowerCase(Locale.ROOT).replace("minecraft:", "");
		return KNOWN_BIOMES.contains(norm);
	}
}
