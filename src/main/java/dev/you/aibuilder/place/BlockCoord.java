package dev.you.aibuilder.place;

/**
 * Immutable 3D integer block coordinate independent of Minecraft classes.
 */
public record BlockCoord(int x, int y, int z) {
	public BlockCoord offset(int dx, int dy, int dz) {
		return new BlockCoord(x + dx, y + dy, z + dz);
	}
}
