package dev.you.aibuilder.render;

import dev.you.aibuilder.place.BlockCoord;

import java.util.Collection;

/**
 * Inclusive integer bounding box for a ghost set or spatial bucket.
 */
public record GhostBounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
	public static GhostBounds fromCoords(Collection<BlockCoord> coords) {
		if (coords.isEmpty()) {
			return null;
		}
		int minX = Integer.MAX_VALUE;
		int minY = Integer.MAX_VALUE;
		int minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE;
		int maxY = Integer.MIN_VALUE;
		int maxZ = Integer.MIN_VALUE;
		for (BlockCoord c : coords) {
			if (c.x() < minX) minX = c.x();
			if (c.y() < minY) minY = c.y();
			if (c.z() < minZ) minZ = c.z();
			if (c.x() > maxX) maxX = c.x();
			if (c.y() > maxY) maxY = c.y();
			if (c.z() > maxZ) maxZ = c.z();
		}
		return new GhostBounds(minX, minY, minZ, maxX, maxY, maxZ);
	}
}
