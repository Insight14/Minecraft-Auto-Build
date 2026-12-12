package dev.you.aibuilder.scout;

import java.util.ArrayList;
import java.util.List;

/**
 * Locates nearby structures (villages, outposts, ruined portals, player-built portals)
 * and formats compact proximity labels for {@code SiteContext.nearby()}.
 */
public final class StructureLocator {
	public record NearbyStructure(String type, int x, int z, int boundingHalfExtent) {
		public double distanceTo(int px, int pz) {
			double dx = x - px;
			double dz = z - pz;
			return Math.hypot(dx, dz);
		}

		public boolean overlapsBox(int originX, int originZ, int width, int depth) {
			if (boundingHalfExtent <= 0) {
				return false;
			}
			int minX = x - boundingHalfExtent;
			int maxX = x + boundingHalfExtent;
			int minZ = z - boundingHalfExtent;
			int maxZ = z + boundingHalfExtent;
			return originX <= maxX && (originX + width - 1) >= minX
					&& originZ <= maxZ && (originZ + depth - 1) >= minZ;
		}

		public String formatFrom(int px, int pz) {
			int dist = (int) Math.round(distanceTo(px, pz));
			String dir = compass(x - px, z - pz);
			return type + ":" + dist + "m " + dir;
		}

		private static String compass(int dx, int dz) {
			if (Math.abs(dx) > Math.abs(dz)) {
				return dx >= 0 ? "E" : "W";
			}
			return dz >= 0 ? "S" : "N";
		}
	}

	private final List<NearbyStructure> structures;
	private final boolean seedKnown;

	public StructureLocator(List<NearbyStructure> structures, boolean seedKnown) {
		this.structures = structures == null ? List.of() : List.copyOf(structures);
		this.seedKnown = seedKnown;
	}

	public static StructureLocator empty(boolean seedKnown) {
		return new StructureLocator(List.of(), seedKnown);
	}

	public boolean isSeedKnown() {
		return seedKnown;
	}

	public List<NearbyStructure> all() {
		return structures;
	}

	public double nearestDistance(String type, int x, int z) {
		double best = Double.POSITIVE_INFINITY;
		for (NearbyStructure s : structures) {
			if (s.type().equalsIgnoreCase(type)) {
				best = Math.min(best, s.distanceTo(x, z));
			}
		}
		return best;
	}

	public boolean overlapsVillage(int originX, int originZ, int width, int depth) {
		for (NearbyStructure s : structures) {
			if ("village".equalsIgnoreCase(s.type()) && s.overlapsBox(originX, originZ, width, depth)) {
				return true;
			}
		}
		return false;
	}

	public NearbyStructure nearestAny(int x, int z) {
		NearbyStructure best = null;
		double bestDist = Double.POSITIVE_INFINITY;
		for (NearbyStructure s : structures) {
			double d = s.distanceTo(x, z);
			if (d < bestDist) {
				bestDist = d;
				best = s;
			}
		}
		return best;
	}

	public List<String> formatNearby(int x, int z, int maxRadius) {
		List<String> out = new ArrayList<>();
		for (NearbyStructure s : structures) {
			if (s.distanceTo(x, z) <= maxRadius) {
				out.add(s.formatFrom(x, z));
			}
		}
		return List.copyOf(out);
	}
}
