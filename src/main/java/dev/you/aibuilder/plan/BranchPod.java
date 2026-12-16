package dev.you.aibuilder.plan;

/**
 * An elevated room pod or hanging chest basket mounted on an angled tree branch.
 */
public record BranchPod(
		int dx,
		int dy,
		int dz,
		int width,
		int depth,
		int height,
		String shape,
		boolean glassWalls,
		String roofStyle,
		boolean hangingBasket) {
}
