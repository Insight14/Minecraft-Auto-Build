package dev.you.aibuilder.compile;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.you.aibuilder.plan.PlanValidator;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Data-driven biome + style block palettes loaded from {@code /palettes.json}.
 */
public final class Palettes {
	public record BiomePalette(
			String walls,
			String corners,
			String floor,
			String roof,
			String roofSlab,
			String foundation,
			String door,
			String window,
			List<String> extras) {

		public Set<String> allowlist() {
			Set<String> set = new LinkedHashSet<>();
			set.add(walls);
			set.add(corners);
			set.add(floor);
			set.add(roof);
			set.add(roofSlab);
			set.add(foundation);
			set.add(door);
			set.add(window);
			set.addAll(extras);
			return Set.copyOf(set);
		}
	}

	private record StyleOverride(
			String walls,
			String corners,
			String floor,
			String roof,
			String roofSlab,
			String foundation,
			String door,
			String window,
			List<String> extras) {
	}

	private static final Map<String, BiomePalette> BIOMES;
	private static final Map<String, StyleOverride> STYLE_OVERRIDES;
	private static final Set<String> ALL_KNOWN_BLOCKS;

	static {
		Map<String, BiomePalette> loadedBiomes = new LinkedHashMap<>();
		Map<String, StyleOverride> loadedStyles = new LinkedHashMap<>();
		Set<String> knownBlocks = new LinkedHashSet<>();
		load(loadedBiomes, loadedStyles, knownBlocks);
		BIOMES = Collections.unmodifiableMap(loadedBiomes);
		STYLE_OVERRIDES = Collections.unmodifiableMap(loadedStyles);
		ALL_KNOWN_BLOCKS = Collections.unmodifiableSet(knownBlocks);
	}

	private Palettes() {
	}

	public static BiomePalette forBiome(String biomeId, String style) {
		String family = matchBiomeFamily(biomeId);
		BiomePalette base = BIOMES.getOrDefault(family, BIOMES.get("plains"));
		if (style == null || style.isBlank()) {
			return base;
		}
		StyleOverride ov = STYLE_OVERRIDES.get(style.toLowerCase(Locale.ROOT));
		if (ov == null) {
			return base;
		}
		Set<String> mergedExtras = new LinkedHashSet<>(base.extras());
		if (ov.extras() != null) {
			mergedExtras.addAll(ov.extras());
		}
		return new BiomePalette(
				pick(ov.walls(), base.walls()),
				pick(ov.corners(), base.corners()),
				pick(ov.floor(), base.floor()),
				pick(ov.roof(), base.roof()),
				pick(ov.roofSlab(), base.roofSlab()),
				pick(ov.foundation(), base.foundation()),
				pick(ov.door(), base.door()),
				pick(ov.window(), base.window()),
				List.copyOf(mergedExtras));
	}

	public static Set<String> allKnownBlocks() {
		return ALL_KNOWN_BLOCKS;
	}

	public static Map<String, BiomePalette> allBiomes() {
		return BIOMES;
	}

	public static String slabForRoofBlock(String roofBlock, BiomePalette fallback) {
		if (roofBlock == null || roofBlock.isBlank()) {
			return fallback.roofSlab();
		}
		String norm = PlanValidator.normalizeBlockId(roofBlock);
		if (norm.equals(PlanValidator.normalizeBlockId(fallback.roof()))) {
			return fallback.roofSlab();
		}
		if (norm.endsWith("_stairs")) {
			String stem = norm.substring(0, norm.length() - "_stairs".length());
			if (stem.endsWith("brick")) {
				stem += "s";
			}
			String candidate = stem + "_slab";
			if (ALL_KNOWN_BLOCKS.contains(candidate)) {
				return candidate;
			}
		}
		return fallback.roofSlab();
	}

	public static String matchBiomeFamily(String biomeId) {
		if (biomeId == null || biomeId.isBlank()) {
			return "plains";
		}
		String b = biomeId.toLowerCase(Locale.ROOT);
		if (b.contains("cherry")) return "cherry_grove";
		if (b.contains("mangrove")) return "mangrove";
		if (b.contains("swamp")) return "swamp";
		if (b.contains("desert")) return "desert";
		if (b.contains("badlands") || b.contains("mesa")) return "badlands";
		if (b.contains("savanna")) return "savanna";
		if (b.contains("jungle") || b.contains("bamboo")) return "jungle";
		if (b.contains("snow") || b.contains("frozen") || b.contains("ice")) return "snowy";
		if (b.contains("taiga") || b.contains("grove")) return "taiga";
		if (b.contains("stony") || b.contains("peak")) return "stony";
		if (b.contains("mountain") || b.contains("windswept") || b.contains("cliff")) return "mountain";
		if (b.contains("forest") || b.contains("birch") || b.contains("dark_oak") || b.contains("wooded")) return "forest";
		return "plains";
	}

	private static String pick(String overrideVal, String baseVal) {
		return (overrideVal != null && !overrideVal.isBlank()) ? overrideVal : baseVal;
	}

	private static void load(
			Map<String, BiomePalette> biomesOut,
			Map<String, StyleOverride> stylesOut,
			Set<String> knownOut) {
		try (InputStream in = Palettes.class.getResourceAsStream("/palettes.json")) {
			if (in == null) {
				throw new IllegalStateException("Missing /palettes.json resource");
			}
			Gson gson = new Gson();
			JsonObject root = gson.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class);

			JsonObject biomesObj = root.getAsJsonObject("biomes");
			for (Map.Entry<String, JsonElement> entry : biomesObj.entrySet()) {
				BiomePalette p = gson.fromJson(entry.getValue(), BiomePalette.class);
				biomesOut.put(entry.getKey(), p);
				knownOut.addAll(p.allowlist());
			}

			if (root.has("styleOverrides")) {
				JsonObject stylesObj = root.getAsJsonObject("styleOverrides");
				for (Map.Entry<String, JsonElement> entry : stylesObj.entrySet()) {
					StyleOverride ov = gson.fromJson(entry.getValue(), StyleOverride.class);
					stylesOut.put(entry.getKey(), ov);
					addIfPresent(knownOut, ov.walls());
					addIfPresent(knownOut, ov.corners());
					addIfPresent(knownOut, ov.floor());
					addIfPresent(knownOut, ov.roof());
					addIfPresent(knownOut, ov.roofSlab());
					addIfPresent(knownOut, ov.foundation());
					addIfPresent(knownOut, ov.door());
					addIfPresent(knownOut, ov.window());
					if (ov.extras() != null) {
						ov.extras().forEach(s -> addIfPresent(knownOut, s));
					}
				}
			}
			if (root.has("detailBlocks")) {
				for (JsonElement el : root.getAsJsonArray("detailBlocks")) {
					addIfPresent(knownOut, el.getAsString());
				}
			}
			knownOut.add("minecraft:glass");
			knownOut.add("minecraft:glass_pane");
			knownOut.add("minecraft:ladder");
		} catch (IOException e) {
			throw new IllegalStateException("Failed to load /palettes.json", e);
		}
	}

	private static void addIfPresent(Set<String> set, String blockId) {
		if (blockId != null && !blockId.isBlank()) {
			set.add(PlanValidator.normalizeBlockId(blockId));
		}
	}
}
