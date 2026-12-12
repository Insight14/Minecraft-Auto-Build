package dev.you.aibuilder.scout;

import java.util.Locale;

/**
 * Terrain classification rules per Section 10.3.
 */
public enum TerrainClass {
	PLAINS("plains"),
	GENTLE_HILL("gentle_hill"),
	HILL("hill"),
	MOUNTAIN("mountain"),
	COAST("coast"),
	WETLAND("wetland");

	private final String id;

	TerrainClass(String id) {
		this.id = id;
	}

	public String id() {
		return id;
	}

	public static TerrainClass classify(
			int relief32,
			double meanHeight,
			boolean waterWithin16,
			double waterFraction,
			String biomeId) {
		String biome = biomeId == null ? "" : biomeId.toLowerCase(Locale.ROOT);
		if (biome.contains("swamp") || biome.contains("mangrove") || (waterFraction >= 0.15 && waterFraction <= 0.4)) {
			return WETLAND;
		}
		if (meanHeight >= 120.0 || relief32 > 35) {
			return MOUNTAIN;
		}
		if (waterWithin16 && relief32 <= 18) {
			return COAST;
		}
		if (relief32 >= 19) {
			return HILL;
		}
		if (relief32 >= 7) {
			return GENTLE_HILL;
		}
		return PLAINS;
	}
}
