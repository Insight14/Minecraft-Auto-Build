package dev.you.aibuilder.llm;

/**
 * Classification of what a player is currently building manually (Tier 2 intent inference).
 */
public record BuildIntent(
		String kind,
		String axis,
		int estimatedLength,
		int estimatedWidth,
		double confidence) {
}
