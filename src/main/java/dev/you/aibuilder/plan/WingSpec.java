package dev.you.aibuilder.plan;

/**
 * Additional structural mass/wing attached relative to the main footprint (for L-shapes, stacked modern boxes, or sheds).
 */
public record WingSpec(
		int dx,
		int dy,
		int dz,
		int width,
		int depth,
		int height,
		String roofStyle,
		String wallBlock,
		String frameBlock,
		String roofBlock) {
}
