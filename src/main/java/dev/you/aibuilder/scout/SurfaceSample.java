package dev.you.aibuilder.scout;

/**
 * Single sampled surface column recorded during site scouting.
 */
public record SurfaceSample(
		int x,
		int z,
		int height,
		String surfaceBlock,
		String biomeId,
		int fluidDepth,
		boolean isLava,
		boolean hasLeafOrLog) {
}
