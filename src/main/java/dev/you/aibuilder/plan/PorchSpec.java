package dev.you.aibuilder.plan;

/**
 * Elevated or ground-level timber deck / wraparound porch with railings, stilts, and optional roof cover.
 */
public record PorchSpec(
		String wall,
		int depth,
		int elevationY,
		boolean stairs,
		boolean roof,
		boolean wrapAround) {
}
