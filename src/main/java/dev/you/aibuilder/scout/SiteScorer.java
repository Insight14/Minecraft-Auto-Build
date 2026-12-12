package dev.you.aibuilder.scout;

import dev.you.aibuilder.compile.Facing;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.scout.StructureLocator.NearbyStructure;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic candidate-plot scoring, hard-rejection, and non-maximum suppression (Section 10.2).
 */
public final class SiteScorer {
	public static final int DEFAULT_PLOT_WIDTH = 15;
	public static final int DEFAULT_PLOT_DEPTH = 13;
	public static final int DEFAULT_TOP_N = 3;
	public static final int MIN_SEPARATION_BLOCKS = 12;
	public static final int DEFAULT_LEVEL_LIMIT = 3;

	public record Weights(
			double relief,
			double variance,
			double water,
			double trees,
			double steep,
			double villageBonus,
			double portalBonus,
			double waterNearbyBonus,
			double viewBonus) {
		public static Weights defaults() {
			return new Weights(30.0, 20.0, 25.0, 10.0, 15.0, 10.0, 6.0, 5.0, 4.0);
		}
	}

	private SiteScorer() {
	}

	public static List<Plot> findTopPlots(
			SampleGrid grid,
			int plotWidth,
			int plotDepth,
			int topN,
			int levelLimit,
			StructureLocator structures) {
		return findTopPlots(grid, plotWidth, plotDepth, topN, levelLimit, structures, Weights.defaults());
	}

	public static List<Plot> findTopPlots(
			SampleGrid grid,
			int plotWidth,
			int plotDepth,
			int topN,
			int levelLimit,
			StructureLocator structures,
			Weights weights) {
		int step = Math.max(2, grid.step());
		int r = grid.radius();
		int cx = grid.centerX();
		int cz = grid.centerZ();

		List<Plot> candidates = new ArrayList<>();
		for (int ox = cx - r; ox <= cx + r - plotWidth; ox += step) {
			for (int oz = cz - r; oz <= cz + r - plotDepth; oz += step) {
				Plot candidate = scoreCandidate(grid, ox, oz, plotWidth, plotDepth, levelLimit, structures, weights);
				if (candidate != null) {
					candidates.add(candidate);
				}
			}
		}

		candidates.sort(Comparator.comparingInt(Plot::score).reversed()
				.thenComparingInt(p -> Math.abs(p.origin().x() - cx) + Math.abs(p.origin().z() - cz)));

		List<Plot> selected = new ArrayList<>(topN);
		for (Plot candidate : candidates) {
			if (selected.size() >= topN) {
				break;
			}
			boolean tooClose = false;
			int candCenterX = candidate.origin().x() + candidate.width() / 2;
			int candCenterZ = candidate.origin().z() + candidate.depth() / 2;
			for (Plot existing : selected) {
				int exCenterX = existing.origin().x() + existing.width() / 2;
				int exCenterZ = existing.origin().z() + existing.depth() / 2;
				double dist = Math.hypot(candCenterX - exCenterX, candCenterZ - exCenterZ);
				if (dist < MIN_SEPARATION_BLOCKS) {
					tooClose = true;
					break;
				}
			}
			if (!tooClose) {
				int rank = selected.size() + 1;
				selected.add(new Plot(
						"plot-" + rank,
						rank,
						candidate.origin(),
						candidate.width(),
						candidate.depth(),
						candidate.score(),
						candidate.terrain(),
						candidate.biomeId(),
						candidate.recommendedFacing(),
						candidate.needsStilts(),
						candidate.pilingDepth(),
						candidate.relief(),
						candidate.relativeHeights(),
						candidate.suggestedStyle(),
						candidate.summary()));
			}
		}
		return List.copyOf(selected);
	}

	static Plot scoreCandidate(
			SampleGrid grid,
			int originX,
			int originZ,
			int width,
			int depth,
			int levelLimit,
			StructureLocator structures,
			Weights weights) {
		if (structures != null && structures.overlapsVillage(originX, originZ, width, depth)) {
			return null;
		}

		int[] heights = new int[width * depth];
		int minH = Integer.MAX_VALUE;
		int maxH = Integer.MIN_VALUE;
		double sumH = 0.0;
		int waterCells = 0;
		int logCount = 0;
		int maxNeighborDelta = 0;
		Map<String, Integer> biomeCounts = new HashMap<>();

		for (int dx = 0; dx < width; dx++) {
			for (int dz = 0; dz < depth; dz++) {
				SurfaceSample s = grid.getNearest(originX + dx, originZ + dz);
				if (s == null) {
					return null;
				}
				if (s.isLava()) {
					return null;
				}
				int h = s.height();
				heights[dx * depth + dz] = h;
				minH = Math.min(minH, h);
				maxH = Math.max(maxH, h);
				sumH += h;
				if (s.fluidDepth() > 0) {
					waterCells++;
				}
				if (s.hasLeafOrLog()) {
					logCount++;
				}
				biomeCounts.merge(s.biomeId(), 1, Integer::sum);
			}
		}

		// Hard reject lava within 3 blocks of plot perimeter
		for (int dx = -3; dx <= width + 2; dx += 2) {
			for (int dz = -3; dz <= depth + 2; dz += 2) {
				SurfaceSample s = grid.getNearest(originX + dx, originZ + dz);
				if (s != null && s.isLava()) {
					return null;
				}
			}
		}

		double totalCells = width * depth;
		double waterFraction = waterCells / totalCells;
		if (waterFraction > 0.4) {
			return null;
		}

		for (int dx = 0; dx < width; dx++) {
			for (int dz = 0; dz < depth; dz++) {
				int h = heights[dx * depth + dz];
				if (dx + 1 < width) {
					maxNeighborDelta = Math.max(maxNeighborDelta, Math.abs(h - heights[(dx + 1) * depth + dz]));
				}
				if (dz + 1 < depth) {
					maxNeighborDelta = Math.max(maxNeighborDelta, Math.abs(h - heights[dx * depth + (dz + 1)]));
				}
			}
		}

		int relief = maxH - minH;
		double meanH = sumH / totalCells;
		double sqSum = 0.0;
		for (int h : heights) {
			double d = h - meanH;
			sqSum += d * d;
		}
		double stddev = Math.sqrt(sqSum / totalCells);

		double nRelief = clamp01(relief / 8.0);
		double nVariance = clamp01(stddev / 3.0);
		double nWater = clamp01(waterFraction);
		double nTrees = clamp01(logCount / 20.0);
		double nSteep = clamp01(maxNeighborDelta / 3.0);

		double penalty = weights.relief() * nRelief
				+ weights.variance() * nVariance
				+ weights.water() * nWater
				+ weights.trees() * nTrees
				+ weights.steep() * nSteep;

		int centerX = originX + width / 2;
		int centerZ = originZ + depth / 2;
		double villageProx = proximityScore(structures == null ? Double.POSITIVE_INFINITY : structures.nearestDistance("village", centerX, centerZ), 150.0);
		double portalProx = proximityScore(structures == null ? Double.POSITIVE_INFINITY : structures.nearestDistance("portal", centerX, centerZ), 120.0);
		boolean waterIn16 = hasWaterRing(grid, originX, originZ, width, depth, 5, 20);
		double waterNearby = waterIn16 ? 1.0 : 0.0;
		double viewScore = clamp01((meanH - 62.0) / 30.0);

		double bonus = weights.villageBonus() * villageProx
				+ weights.portalBonus() * portalProx
				+ weights.waterNearbyBonus() * waterNearby
				+ weights.viewBonus() * viewScore;

		int score = (int) Math.round(Math.max(0.0, Math.min(100.0, 100.0 - penalty + bonus)));

		String dominantBiome = dominantBiome(biomeCounts);
		int relief32 = computeRelief32(grid, centerX, centerZ, relief);
		boolean coastWater = hasWaterRing(grid, originX, originZ, width, depth, 1, 16);
		TerrainClass terrain = TerrainClass.classify(relief32, meanH, coastWater, waterFraction, dominantBiome);

		int baseY = (int) Math.round(meanH) - 1;
		boolean needsStilts = relief > levelLimit || terrain == TerrainClass.WETLAND;
		int pilingDepth = needsStilts ? Math.max(2, Math.min(8, (int) Math.ceil(meanH) - minH + 2)) : 1;
		int[] relHeights = new int[width * depth];
		for (int i = 0; i < heights.length; i++) {
			relHeights[i] = heights[i] - 1 - baseY;
		}

		Facing facing = chooseFacing(grid, originX, originZ, width, depth, heights, structures);
		String suggested = suggestHouseArchetype(terrain, dominantBiome);
		String summary = String.format("Score %d | %s | %dx%d | %s", score, terrain.id(), width, depth, suggested);

		return new Plot(
				"candidate",
				0,
				new BlockCoord(originX, baseY, originZ),
				width,
				depth,
				score,
				terrain,
				dominantBiome,
				facing,
				needsStilts,
				pilingDepth,
				relief,
				relHeights,
				suggested,
				summary);
	}

	private static int computeRelief32(SampleGrid grid, int centerX, int centerZ, int fallbackRelief) {
		int min = Integer.MAX_VALUE;
		int max = Integer.MIN_VALUE;
		int count = 0;
		int step = Math.max(2, grid.step());
		for (int dx = -16; dx <= 16; dx += step) {
			for (int dz = -16; dz <= 16; dz += step) {
				SurfaceSample s = grid.getNearest(centerX + dx, centerZ + dz);
				if (s != null) {
					min = Math.min(min, s.height());
					max = Math.max(max, s.height());
					count++;
				}
			}
		}
		return count > 0 ? (max - min) : fallbackRelief;
	}

	private static boolean hasWaterRing(SampleGrid grid, int ox, int oz, int w, int d, int minDist, int maxDist) {
		int step = Math.max(2, grid.step());
		for (int x = ox - maxDist; x <= ox + w - 1 + maxDist; x += step) {
			for (int z = oz - maxDist; z <= oz + d - 1 + maxDist; z += step) {
				int dx = Math.max(0, Math.max(ox - x, x - (ox + w - 1)));
				int dz = Math.max(0, Math.max(oz - z, z - (oz + d - 1)));
				int dist = Math.max(dx, dz);
				if (dist >= minDist && dist <= maxDist) {
					SurfaceSample s = grid.getNearest(x, z);
					if (s != null && s.fluidDepth() > 0 && !s.isLava()) {
						return true;
					}
				}
			}
		}
		return false;
	}

	static Facing chooseFacing(
			SampleGrid grid,
			int ox,
			int oz,
			int w,
			int d,
			int[] heights,
			StructureLocator structures) {
		int cx = ox + w / 2;
		int cz = oz + d / 2;
		if (structures != null) {
			NearbyStructure nearest = structures.nearestAny(cx, cz);
			if (nearest != null && nearest.distanceTo(cx, cz) <= 150.0) {
				int dx = nearest.x() - cx;
				int dz = nearest.z() - cz;
				if (Math.abs(dx) > Math.abs(dz)) {
					return dx >= 0 ? Facing.EAST : Facing.WEST;
				}
				return dz >= 0 ? Facing.SOUTH : Facing.NORTH;
			}
		}

		// Default to the downhill side
		double northAvg = edgeAvg(heights, w, d, "north");
		double southAvg = edgeAvg(heights, w, d, "south");
		double westAvg = edgeAvg(heights, w, d, "west");
		double eastAvg = edgeAvg(heights, w, d, "east");
		double min = northAvg;
		Facing best = Facing.NORTH;
		if (southAvg < min) {
			min = southAvg;
			best = Facing.SOUTH;
		}
		if (westAvg < min) {
			min = westAvg;
			best = Facing.WEST;
		}
		if (eastAvg < min) {
			best = Facing.EAST;
		}
		return best;
	}

	private static double edgeAvg(int[] heights, int w, int d, String edge) {
		double sum = 0.0;
		int count = 0;
		switch (edge) {
			case "north" -> {
				for (int x = 0; x < w; x++) {
					sum += heights[x * d];
					count++;
				}
			}
			case "south" -> {
				for (int x = 0; x < w; x++) {
					sum += heights[x * d + (d - 1)];
					count++;
				}
			}
			case "west" -> {
				for (int z = 0; z < d; z++) {
					sum += heights[z];
					count++;
				}
			}
			case "east" -> {
				for (int z = 0; z < d; z++) {
					sum += heights[(w - 1) * d + z];
					count++;
				}
			}
			default -> {
			}
		}
		return count == 0 ? 0.0 : sum / count;
	}

	static String suggestHouseArchetype(TerrainClass terrain, String biomeId) {
		String b = biomeId == null ? "" : biomeId.toLowerCase(Locale.ROOT);
		if (terrain == TerrainClass.WETLAND) {
			return "stilt house";
		}
		if (b.contains("desert") || b.contains("badlands")) {
			return "desert courtyard house";
		}
		if (terrain == TerrainClass.MOUNTAIN) {
			return "stone watchtower";
		}
		if (terrain == TerrainClass.COAST) {
			return "coastal timber cabin";
		}
		if (terrain == TerrainClass.HILL || terrain == TerrainClass.GENTLE_HILL) {
			return "cozy hillside cabin";
		}
		return "rustic farmhouse";
	}

	private static String dominantBiome(Map<String, Integer> counts) {
		String best = "minecraft:plains";
		int max = -1;
		for (Map.Entry<String, Integer> e : counts.entrySet()) {
			if (e.getValue() > max) {
				max = e.getValue();
				best = e.getKey();
			}
		}
		return best;
	}

	private static double proximityScore(double dist, double scale) {
		if (!Double.isFinite(dist) || dist > scale * 2.0) {
			return 0.0;
		}
		return clamp01(1.0 - dist / (scale * 2.0));
	}

	private static double clamp01(double v) {
		return Math.max(0.0, Math.min(1.0, v));
	}
}
