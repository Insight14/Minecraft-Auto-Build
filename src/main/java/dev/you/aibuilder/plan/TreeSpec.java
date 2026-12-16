package dev.you.aibuilder.plan;

import java.util.List;

/**
 * Sculpted organic treehouse specification: trunk, root flares, stairs/ladders, branch pods, and leaf canopy.
 */
public record TreeSpec(
		int trunkRadius,
		int trunkHeight,
		String woodType,
		String stairStyle,
		String canopyStyle,
		String leafBlock,
		List<BranchPod> pods,
		boolean hangingLanterns,
		boolean droopingVines) {
}
