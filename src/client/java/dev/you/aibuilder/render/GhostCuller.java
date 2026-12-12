package dev.you.aibuilder.render;

import dev.you.aibuilder.place.BlockCoord;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java spatial bucketing and distance culling helpers for {@link WorldGhostRenderer}.
 */
public final class GhostCuller {
	public record BucketKey(int bx, int by, int bz) {
		public static BucketKey of(BlockCoord pos) {
			return new BucketKey(pos.x() >> 4, pos.y() >> 4, pos.z() >> 4);
		}

		public int originX() {
			return bx << 4;
		}

		public int originY() {
			return by << 4;
		}

		public int originZ() {
			return bz << 4;
		}
	}

	public record BucketData(BucketKey key, GhostBounds bounds, List<GhostEntry> entries) {
	}

	private GhostCuller() {
	}

	public static List<BucketData> partition(GhostSet set) {
		if (set == null || set.entries().isEmpty()) {
			return List.of();
		}
		Map<BucketKey, List<GhostEntry>> grouped = new LinkedHashMap<>();
		for (GhostEntry entry : set.entries().values()) {
			BucketKey key = BucketKey.of(entry.pos());
			grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(entry);
		}
		List<BucketData> result = new ArrayList<>(grouped.size());
		for (Map.Entry<BucketKey, List<GhostEntry>> e : grouped.entrySet()) {
			List<BlockCoord> coords = new ArrayList<>(e.getValue().size());
			for (GhostEntry entry : e.getValue()) {
				coords.add(entry.pos());
			}
			result.add(new BucketData(e.getKey(), GhostBounds.fromCoords(coords), List.copyOf(e.getValue())));
		}
		return List.copyOf(result);
	}

	public static double distanceSquaredToBounds(double camX, double camY, double camZ, GhostBounds bounds) {
		double minX = bounds.minX();
		double minY = bounds.minY();
		double minZ = bounds.minZ();
		double maxX = bounds.maxX() + 1.0;
		double maxY = bounds.maxY() + 1.0;
		double maxZ = bounds.maxZ() + 1.0;

		double dx = clampDist(camX, minX, maxX);
		double dy = clampDist(camY, minY, maxY);
		double dz = clampDist(camZ, minZ, maxZ);
		return dx * dx + dy * dy + dz * dz;
	}

	private static double clampDist(double v, double min, double max) {
		if (v < min) return min - v;
		if (v > max) return v - max;
		return 0.0;
	}
}
