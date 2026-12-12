package dev.you.aibuilder.plan;

import dev.you.aibuilder.compile.Blueprint;
import dev.you.aibuilder.compile.Facing;
import dev.you.aibuilder.compile.Palettes;
import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.compile.PlanCompiler;
import dev.you.aibuilder.llm.SiteContext;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;

import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Ensures repeated build executions — even on identical world seed and coordinates —
 * produce distinct designs with >= 10-20% block-level uniqueness while staying validator-compliant.
 */
public final class BuildVariation {
	public static final double DEFAULT_MIN_UNIQUENESS_RATIO = 0.20;
	private static final SecureRandom SECURE_RANDOM = new SecureRandom();
	private static final List<String> ROOF_STYLES = List.of("gable", "hip", "shed", "flat");
	private static final List<String> BUILD_STYLES = List.of("rustic", "medieval", "modern");
	private static final List<String> WALL_DIRS = List.of("south", "east", "north", "west");
	private static final List<String> EXTRA_INTERIOR = List.of("bookshelf", "barrel", "anvil", "lantern", "carpet", "table");

	public record UniqueOutcome(
			BuildPlan plan,
			long designSeed,
			Blueprint blueprint,
			double minDiffAgainstRecent) {
	}

	/**
	 * Thread-safe ring buffer of recent compiled blueprints for comparing new runs against prior ones.
	 */
	public static final class RecentBuildHistory {
		private final int capacity;
		private final Deque<Blueprint> recent = new ArrayDeque<>();

		public RecentBuildHistory(int capacity) {
			this.capacity = Math.max(1, capacity);
		}

		public synchronized List<Blueprint> snapshot() {
			return List.copyOf(recent);
		}

		public synchronized void record(Blueprint blueprint) {
			if (blueprint == null) {
				return;
			}
			recent.addLast(blueprint);
			while (recent.size() > capacity) {
				recent.removeFirst();
			}
		}

		public synchronized void clear() {
			recent.clear();
		}
	}

	private BuildVariation() {
	}

	public static long nextExecutionSeed() {
		long s = SECURE_RANDOM.nextLong() ^ System.nanoTime();
		return s == 0L ? 0x9E3779B97F4A7C15L : s;
	}

	public static String promptVariationHint(long executionSeed) {
		Random rng = new Random(executionSeed);
		String roof = ROOF_STYLES.get(rng.nextInt(ROOF_STYLES.size()));
		String style = BUILD_STYLES.get(rng.nextInt(BUILD_STYLES.size()));
		String doorWall = WALL_DIRS.get(rng.nextInt(WALL_DIRS.size()));
		String shape = switch (rng.nextInt(3)) {
			case 0 -> "wide horizontal proportions";
			case 1 -> "deeper elongated proportions";
			default -> "balanced square-ish proportions";
		};
		int ceiling = 3 + rng.nextInt(2);
		int overhang = rng.nextInt(3);
		return String.format(
				"Execution variant #%04x: consider %s style, %s roof (overhang %d), %s ceiling height, main door on %s wall, and %s within plot limits.",
				(int) (executionSeed & 0xFFFF), style, roof, overhang, ceiling, doorWall, shape);
	}

	public static UniqueOutcome ensureUnique(
			BuildPlan basePlan,
			SiteContext site,
			String biomeId,
			int[] siteHeights,
			PlanValidator validator,
			long executionSeed,
			double minDiffRatio,
			RecentBuildHistory history) {
		List<Blueprint> prior = history == null ? List.of() : history.snapshot();
		double threshold = Math.max(0.05, Math.min(0.60, minDiffRatio));

		BuildPlan bestPlan = basePlan;
		long bestSeed = executionSeed == 0L ? 1L : executionSeed;
		Blueprint bestBlueprint = PlanCompiler.compile(basePlan, biomeId, siteHeights, bestSeed);
		double bestMinDiff = minDiffRatioAgainst(bestBlueprint, prior);

		// Always apply at least pass 0 seeded architectural diversification so even independent
		// singleplayer runs with empty history diverge significantly at identical seed & coords.
		for (int attempt = 0; attempt < 8; attempt++) {
			long candidateSeed = executionSeed ^ (0x9E3779B97F4A7C15L * (attempt + 1));
			if (candidateSeed == 0L) {
				candidateSeed = attempt + 1L;
			}
			BuildPlan candidatePlan = diversify(basePlan, site, biomeId, candidateSeed, attempt);
			if (!validator.validate(candidatePlan).valid()) {
				continue;
			}
			Blueprint compiled = PlanCompiler.compile(candidatePlan, biomeId, siteHeights, candidateSeed);
			double diff = minDiffRatioAgainst(compiled, prior);
			if (attempt == 0 || diff > bestMinDiff) {
				bestPlan = candidatePlan;
				bestSeed = candidateSeed;
				bestBlueprint = compiled;
				bestMinDiff = diff;
			}
			if (prior.isEmpty() || diff >= threshold) {
				break;
			}
		}

		if (history != null) {
			history.record(bestBlueprint);
		}
		return new UniqueOutcome(bestPlan, bestSeed, bestBlueprint, bestMinDiff);
	}

	public static BuildPlan diversify(
			BuildPlan base,
			SiteContext site,
			String biomeId,
			long seed,
			int passIndex) {
		Random rng = new Random(seed ^ (passIndex * 31L));
		BiomePalette bp = Palettes.forBiome(biomeId, base.style());

		int maxPlotW = (site != null && site.plot() != null)
				? Math.max(PlanValidator.MIN_FOOTPRINT, site.plot().width() - 2)
				: PlanValidator.MAX_FOOTPRINT;
		int maxPlotD = (site != null && site.plot() != null)
				? Math.max(PlanValidator.MIN_FOOTPRINT, site.plot().depth() - 2)
				: PlanValidator.MAX_FOOTPRINT;

		int origW = base.footprint().width();
		int origD = base.footprint().depth();
		int deltaW = (rng.nextInt(3) - 1) * 2; // -2, 0, or +2
		int deltaD = (rng.nextInt(3) - 1) * 2;
		if (deltaW == 0 && deltaD == 0 && passIndex > 0) {
			deltaW = (passIndex % 2 == 0) ? 2 : -2;
		}
		// Keep watchtower narrow or swap W/D when plot fits cleanly
		boolean swapOrientation = base.floors().size() <= 2 && origW != origD && rng.nextBoolean();
		int targetW = clampFootprint((swapOrientation ? origD : origW) + deltaW, maxPlotW);
		int targetD = clampFootprint((swapOrientation ? origW : origD) + deltaD, maxPlotD);

		// Vary roof style, overhang, and stair accent while obeying gable ridge rules
		String chosenRoofStyle = pickDifferent(ROOF_STYLES, base.roof().style(), rng, passIndex > 0 || rng.nextInt(10) < 7);
		int overhang = "flat".equals(chosenRoofStyle) ? Math.min(1, rng.nextInt(2)) : rng.nextInt(3);
		String ridgeAxis = "gable".equals(chosenRoofStyle)
				? (targetW > targetD ? "x" : "z")
				: "auto";
		String roofBlock = pickAlternateRoofStair(base.roof().block(), bp, rng);
		Roof roof = new Roof(chosenRoofStyle, roofBlock, overhang, ridgeAxis);

		// Vary style & biome palette trim safely within allowlist
		String style = rng.nextInt(10) < 4
				? pickDifferent(BUILD_STYLES, base.style(), rng, true)
				: base.style();
		BiomePalette styledBp = Palettes.forBiome(biomeId, style);
		String foundationBlock = rng.nextBoolean() ? base.foundation().block() : styledBp.foundation();
		Foundation foundation = new Foundation(foundationBlock, base.foundation().depth(), base.foundation().stilts());

		// Vary floor height (keep <= 24 total) and wall/corner accents from palette extras
		List<Floor> floors = new ArrayList<>(base.floors().size());
		String altWall = pickAlternateFullBlock(base.floors().getFirst().wallBlock(), styledBp, rng);
		String altCorner = rng.nextBoolean() ? styledBp.corners() : base.floors().getFirst().cornerBlock();
		int runningHeight = 0;
		for (int i = 0; i < base.floors().size(); i++) {
			Floor f = base.floors().get(i);
			int hDelta = rng.nextInt(3) - 1; // -1, 0, +1
			int h = Math.max(PlanValidator.MIN_FLOOR_HEIGHT, Math.min(5, f.height() + hDelta));
			if (runningHeight + h > PlanValidator.MAX_TOTAL_HEIGHT) {
				h = Math.max(PlanValidator.MIN_FLOOR_HEIGHT, PlanValidator.MAX_TOTAL_HEIGHT - runningHeight);
			}
			runningHeight += h;
			String floorWall = (rng.nextInt(10) < 4) ? altWall : f.wallBlock();
			floors.add(new Floor(h, floorWall, altCorner, f.floorBlock()));
		}

		// Rotate main door wall + vary window counts validly within per-wall opening caps
		int wallShift = rng.nextInt(4);
		List<Opening> openings = new ArrayList<>();
		Map<String, Integer> usedOnWall = new HashMap<>();
		boolean hasDoor = false;
		Set<String> seenKeys = new HashSet<>();
		for (Opening o : base.openings()) {
			String shiftedWall = shiftWall(o.wall(), wallShift);
			int wallLen = ("north".equals(shiftedWall) || "south".equals(shiftedWall)) ? targetW : targetD;
			int maxCount = wallLen / 3;
			String key = o.type().toLowerCase(Locale.ROOT) + ":" + shiftedWall;
			if (!seenKeys.add(key)) {
				continue;
			}
			int already = usedOnWall.getOrDefault(shiftedWall, 0);
			int interiorSlots = Math.max(0, wallLen - 2);
			int combinedMax = Math.max(Math.max(1, maxCount), (interiorSlots + 1) / 2);
			if ("door".equalsIgnoreCase(o.type())) {
				int cnt = Math.max(1, Math.min(o.count(), Math.max(1, maxCount)));
				openings.add(new Opening("door", shiftedWall, cnt));
				usedOnWall.put(shiftedWall, already + cnt);
				hasDoor = true;
			} else if ("window".equalsIgnoreCase(o.type()) && wallLen >= 5 && maxCount >= 1) {
				int delta = rng.nextBoolean() ? 1 : -1;
				int allowedRemaining = Math.min(maxCount, combinedMax - already);
				int count = Math.min(allowedRemaining, Math.max(1, o.count() + delta));
				if (count > 0) {
					openings.add(new Opening("window", shiftedWall, count));
					usedOnWall.put(shiftedWall, already + count);
				}
			}
		}
		if (!hasDoor) {
			openings.addFirst(new Opening("door", WALL_DIRS.get(wallShift), 1));
		}

		// Shuffle / add a couple interior items within room capacity
		int maxInterior = Math.max(1, ((targetW - 2) * (targetD - 2)) / 2);
		List<String> interior = new ArrayList<>(base.interior() == null ? List.of() : base.interior());
		String extra = EXTRA_INTERIOR.get(rng.nextInt(EXTRA_INTERIOR.size()));
		if (!interior.contains(extra) && interior.size() < maxInterior) {
			interior.add(extra);
		}
		Collections.shuffle(interior, rng);
		if (interior.size() > maxInterior) {
			interior = interior.subList(0, maxInterior);
		}

		return new BuildPlan(
				base.name(),
				style,
				new Footprint(targetW, targetD),
				foundation,
				List.copyOf(floors),
				roof,
				List.copyOf(openings),
				List.copyOf(interior));
	}

	/**
	 * Computes normalized symmetric block difference in [0.0, 1.0] between two blueprints.
	 */
	public static double blockDifferenceRatio(Blueprint a, Blueprint b) {
		if (a == null || b == null) {
			return 1.0;
		}
		Map<BlockCoord, String> mapA = toPositionMap(a);
		Map<BlockCoord, String> mapB = toPositionMap(b);
		if (mapA.isEmpty() && mapB.isEmpty()) {
			return 0.0;
		}
		Set<BlockCoord> union = new HashSet<>(mapA.keySet());
		union.addAll(mapB.keySet());
		int diff = 0;
		for (BlockCoord pos : union) {
			String sa = mapA.get(pos);
			String sb = mapB.get(pos);
			if (sa == null || sb == null || !sa.equals(sb)) {
				diff++;
			}
		}
		return (double) diff / union.size();
	}

	private static double minDiffRatioAgainst(Blueprint candidate, List<Blueprint> prior) {
		if (prior.isEmpty()) {
			return 1.0;
		}
		double min = 1.0;
		for (Blueprint prev : prior) {
			min = Math.min(min, blockDifferenceRatio(candidate, prev));
		}
		return min;
	}

	private static Map<BlockCoord, String> toPositionMap(Blueprint bp) {
		Map<BlockCoord, String> map = new HashMap<>();
		for (Placement p : bp.allRelativePlacements(Facing.NORTH)) {
			if (!"minecraft:air".equals(p.stateSpec())) {
				map.put(p.pos(), p.stateSpec());
			}
		}
		return map;
	}

	private static int clampFootprint(int value, int maxPlot) {
		int limit = Math.max(PlanValidator.MIN_FOOTPRINT, Math.min(PlanValidator.MAX_FOOTPRINT, maxPlot));
		int clamped = Math.max(PlanValidator.MIN_FOOTPRINT, Math.min(limit, value));
		if (clamped > PlanValidator.MIN_FOOTPRINT && clamped % 2 == 0) {
			clamped -= 1;
		}
		return clamped;
	}

	private static String pickDifferent(List<String> options, String current, Random rng, boolean forceDifferent) {
		if (!forceDifferent) {
			return current;
		}
		List<String> filtered = new ArrayList<>();
		for (String opt : options) {
			if (!opt.equalsIgnoreCase(current)) {
				filtered.add(opt);
			}
		}
		if (filtered.isEmpty()) {
			return options.get(rng.nextInt(options.size()));
		}
		return filtered.get(rng.nextInt(filtered.size()));
	}

	private static String shiftWall(String wall, int shift) {
		int idx = WALL_DIRS.indexOf(wall == null ? "south" : wall.toLowerCase(Locale.ROOT));
		if (idx < 0) {
			idx = 0;
		}
		return WALL_DIRS.get((idx + shift) % WALL_DIRS.size());
	}

	private static String pickAlternateRoofStair(String current, BiomePalette bp, Random rng) {
		if (rng.nextInt(10) < 4) {
			for (String ex : bp.extras()) {
				if (ex.endsWith("_stairs") && !ex.equals(current)) {
					return ex;
				}
			}
			return bp.roof();
		}
		return current;
	}

	private static String pickAlternateFullBlock(String current, BiomePalette bp, Random rng) {
		List<String> candidates = new ArrayList<>();
		for (String ex : bp.extras()) {
			if (!ex.endsWith("_stairs") && !ex.endsWith("_slab")) {
				candidates.add(ex);
			}
		}
		if (!candidates.isEmpty() && rng.nextInt(10) < 6) {
			return candidates.get(rng.nextInt(candidates.size()));
		}
		return bp.walls();
	}
}
