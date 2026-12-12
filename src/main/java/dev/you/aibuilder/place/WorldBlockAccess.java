package dev.you.aibuilder.place;

/**
 * Minimal world read/write abstraction so placement and undo logic remain testable without Minecraft.
 */
public interface WorldBlockAccess {
	boolean isLoaded(BlockCoord pos);

	String getBlockState(BlockCoord pos);

	boolean setBlockState(BlockCoord pos, String stateSpec);
}
