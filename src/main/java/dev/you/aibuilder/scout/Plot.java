package dev.you.aibuilder.scout;

import dev.you.aibuilder.compile.Facing;
import dev.you.aibuilder.place.BlockCoord;

/**
 * Ranked candidate building plot returned by {@link SiteScorer}.
 */
public record Plot(
		String id,
		int rank,
		BlockCoord origin,
		int width,
		int depth,
		int score,
		TerrainClass terrain,
		String biomeId,
		Facing recommendedFacing,
		boolean needsStilts,
		int pilingDepth,
		int relief,
		int[] relativeHeights,
		String suggestedStyle,
		String summary) {
}
