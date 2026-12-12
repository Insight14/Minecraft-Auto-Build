package dev.you.aibuilder.track;

import dev.you.aibuilder.place.BlockCoord;

/**
 * Pure-Java abstraction over world queries needed by autocomplete predictors and safety guards.
 */
public interface WorldQuery {
	boolean isEmptyOrReplaceable(BlockCoord pos);

	boolean isSolidOrOccupied(BlockCoord pos);

	String getBlockState(BlockCoord pos);

	default boolean isProtected(BlockCoord pos) {
		return false;
	}

	default int minBuildY() {
		return -64;
	}

	default int maxBuildY() {
		return 319;
	}

	default boolean isWithinBuildHeight(BlockCoord pos) {
		return pos.y() >= minBuildY() && pos.y() <= maxBuildY();
	}
}
