package dev.you.aibuilder.llm;

import java.util.List;

/**
 * Compact site summary passed to the LLM planner (never raw world coordinates).
 */
public record SiteContext(
		String biome,
		String terrain,
		PlotSummary plot,
		List<String> nearby,
		String timeOfDay,
		PaletteSummary palette,
		String userRequest,
		String variationHint) {

	public SiteContext(
			String biome,
			String terrain,
			PlotSummary plot,
			List<String> nearby,
			String timeOfDay,
			PaletteSummary palette,
			String userRequest) {
		this(biome, terrain, plot, nearby, timeOfDay, palette, userRequest, "");
	}

	public SiteContext withVariationHint(String hint) {
		return new SiteContext(
				biome,
				terrain,
				plot,
				nearby,
				timeOfDay,
				palette,
				userRequest,
				hint == null ? "" : hint);
	}

	public record PlotSummary(int width, int depth, int slope) {
	}

	public record PaletteSummary(List<String> wall, String roof, String foundation) {
	}
}
