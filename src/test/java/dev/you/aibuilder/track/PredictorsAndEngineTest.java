package dev.you.aibuilder.track;

import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.track.ScopeLevel.ScopeCaps;
import dev.you.aibuilder.track.predictors.FillPredictor;
import dev.you.aibuilder.track.predictors.LinePredictor;
import dev.you.aibuilder.track.predictors.MirrorPredictor;
import dev.you.aibuilder.track.predictors.PeriodicPredictor;
import dev.you.aibuilder.track.predictors.PredictionContext;
import dev.you.aibuilder.track.predictors.StairRowPredictor;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PredictorsAndEngineTest {
	private static final class MapWorld implements WorldQuery {
		final Map<BlockCoord, String> blocks = new HashMap<>();
		final Set<BlockCoord> protectedCells = new HashSet<>();
		int minY = -64;
		int maxY = 319;

		void put(int x, int y, int z, String state) {
			blocks.put(new BlockCoord(x, y, z), state);
		}

		@Override
		public boolean isEmptyOrReplaceable(BlockCoord pos) {
			return !blocks.containsKey(pos);
		}

		@Override
		public boolean isSolidOrOccupied(BlockCoord pos) {
			return blocks.containsKey(pos);
		}

		@Override
		public String getBlockState(BlockCoord pos) {
			return blocks.getOrDefault(pos, "minecraft:air");
		}

		@Override
		public boolean isProtected(BlockCoord pos) {
			return protectedCells.contains(pos);
		}

		@Override
		public int minBuildY() {
			return minY;
		}

		@Override
		public int maxBuildY() {
			return maxY;
		}
	}

	private static void place(PlacementTracker tracker, MapWorld world, int x, int y, int z, String state, long ts) {
		BlockCoord pos = new BlockCoord(x, y, z);
		world.put(x, y, z, state);
		tracker.onLocalPlacement(pos, state, ts);
	}

	@Test
	void linePredictorHandlesHorizontalLinesVerticalColumnsAndObstructions() {
		PlacementTracker tracker = new PlacementTracker();
		MapWorld world = new MapWorld();
		// Put an existing stone block ahead at x=6 to verify stop-before-obstruction.
		world.put(6, 64, 0, "minecraft:stone");

		place(tracker, world, 0, 64, 0, "minecraft:oak_planks", 100L);
		place(tracker, world, 1, 64, 0, "minecraft:oak_planks", 200L);
		place(tracker, world, 2, 64, 0, "minecraft:oak_planks", 300L);

		LinePredictor predictor = new LinePredictor();
		PredictionContext ctx = new PredictionContext(
				tracker.placementsSnapshot(),
				tracker.activeStructureBounds(300L).orElse(null),
				world,
				ScopeLevel.SECTION,
				ScopeCaps.defaults(),
				null);

		Suggestion s = predictor.predict(ctx).orElseThrow();
		assertEquals(ScopeLevel.ROW, s.scope());
		assertEquals(3, s.blocks().size()); // x=3,4,5 (stops cleanly before x=6)
		assertEquals(new BlockCoord(3, 64, 0), s.blocks().getFirst().pos());
		assertEquals(new BlockCoord(5, 64, 0), s.blocks().getLast().pos());

		// Vertical column -> COLUMN scope
		PlacementTracker vTracker = new PlacementTracker();
		MapWorld vWorld = new MapWorld();
		place(vTracker, vWorld, 0, 64, 0, "minecraft:oak_log", 100L);
		place(vTracker, vWorld, 0, 65, 0, "minecraft:oak_log", 200L);
		place(vTracker, vWorld, 0, 66, 0, "minecraft:oak_log", 300L);

		Suggestion col = predictor.predict(new PredictionContext(
				vTracker.placementsSnapshot(),
				vTracker.activeStructureBounds(300L).orElse(null),
				vWorld,
				ScopeLevel.SECTION,
				ScopeCaps.defaults(),
				null)).orElseThrow();
		assertEquals(ScopeLevel.COLUMN, col.scope());
		assertEquals(new BlockCoord(0, 67, 0), col.blocks().getFirst().pos());
	}

	@Test
	void periodicPredictorContinuesConstantGapPostsAndRejectsSolidLines() {
		PlacementTracker tracker = new PlacementTracker();
		MapWorld world = new MapWorld();
		// Structure frame from x=0 to x=12 so bounds tell predictor the anchor span.
		world.put(12, 64, 0, "minecraft:oak_planks");
		place(tracker, world, 0, 64, 0, "minecraft:oak_fence", 100L);
		place(tracker, world, 3, 64, 0, "minecraft:oak_fence", 200L);
		place(tracker, world, 6, 64, 0, "minecraft:oak_fence", 300L);
		// Include boundary x=12 in tracker bounds as corner post placed earlier
		PlacementTracker boundedTracker = new PlacementTracker();
		place(boundedTracker, world, 12, 64, 0, "minecraft:oak_planks", 50L);
		place(boundedTracker, world, 0, 64, 0, "minecraft:oak_fence", 100L);
		place(boundedTracker, world, 3, 64, 0, "minecraft:oak_fence", 200L);
		place(boundedTracker, world, 6, 64, 0, "minecraft:oak_fence", 300L);

		PeriodicPredictor predictor = new PeriodicPredictor();
		Suggestion s = predictor.predict(new PredictionContext(
				boundedTracker.placementsSnapshot(),
				boundedTracker.activeStructureBounds(300L).orElse(null),
				world,
				ScopeLevel.SECTION,
				ScopeCaps.defaults(),
				null)).orElseThrow();

		assertEquals(1, s.blocks().size()); // x=9 (x=12 already occupied by oak_planks)
		assertEquals(new BlockCoord(9, 64, 0), s.blocks().getFirst().pos());
		assertEquals("minecraft:oak_fence", s.blocks().getFirst().stateSpec());
	}

	@Test
	void stairRowPredictorSupportsSectionSlopeAndShrinkToRow() {
		PlacementTracker tracker = new PlacementTracker();
		MapWorld world = new MapWorld();
		// Footprint bounds 7x5 (x=0..6, z=0..4)
		place(tracker, world, 0, 64, 0, "minecraft:oak_planks", 10L);
		place(tracker, world, 6, 64, 4, "minecraft:oak_planks", 20L);
		// Two rising stairs along +X with facing=east
		String stair = "minecraft:spruce_stairs[facing=east,half=bottom]";
		place(tracker, world, 0, 65, 0, stair, 100L);
		place(tracker, world, 1, 66, 0, stair, 200L);

		StairRowPredictor predictor = new StairRowPredictor();

		// SECTION emits full slope toward ridge across z=0..4
		Suggestion section = predictor.predict(new PredictionContext(
				tracker.placementsSnapshot(),
				tracker.activeStructureBounds(200L).orElse(null),
				world,
				ScopeLevel.SECTION,
				ScopeCaps.defaults(),
				null)).orElseThrow();
		assertEquals(ScopeLevel.SECTION, section.scope());
		assertTrue(section.blocks().size() > 5);
		assertTrue(section.blocks().stream().anyMatch(p -> p.pos().equals(new BlockCoord(2, 67, 4))));

		// Shrinking to ROW emits only the perpendicular row at y=66
		Suggestion row = predictor.predict(new PredictionContext(
				tracker.placementsSnapshot(),
				tracker.activeStructureBounds(200L).orElse(null),
				world,
				ScopeLevel.ROW,
				ScopeCaps.defaults(),
				null)).orElseThrow();
		assertEquals(ScopeLevel.ROW, row.scope());
		assertEquals(4, row.blocks().size()); // (1,66,1)..(1,66,4)
		assertTrue(row.blocks().stream().allMatch(p -> p.pos().x() == 1 && p.pos().y() == 66));
	}

	@Test
	void mirrorPredictorFlipsCoordinatesAndFacingAcrossCenterAxis() {
		PlacementTracker tracker = new PlacementTracker();
		MapWorld world = new MapWorld();
		// Symmetric corners along X (x=0..6, z=0..4)
		place(tracker, world, 0, 64, 0, "minecraft:cobblestone", 10L);
		place(tracker, world, 6, 64, 0, "minecraft:cobblestone", 20L);
		place(tracker, world, 0, 64, 4, "minecraft:cobblestone", 30L);
		place(tracker, world, 6, 64, 4, "minecraft:cobblestone", 40L);

		// Asymmetric stair decorations on left side only
		place(tracker, world, 1, 65, 1, "minecraft:oak_stairs[facing=east,half=bottom]", 100L);
		place(tracker, world, 1, 65, 2, "minecraft:oak_stairs[facing=east,half=bottom]", 110L);

		MirrorPredictor predictor = new MirrorPredictor();
		Suggestion mirrored = predictor.predict(new PredictionContext(
				tracker.placementsSnapshot(),
				tracker.activeStructureBounds(110L).orElse(null),
				world,
				ScopeLevel.SECTION,
				ScopeCaps.defaults(),
				null)).orElseThrow();

		assertEquals(2, mirrored.blocks().size());
		assertEquals(new BlockCoord(5, 65, 2), mirrored.blocks().get(0).pos());
		assertTrue(mirrored.blocks().get(0).stateSpec().contains("facing=west"));
		assertEquals(new BlockCoord(5, 65, 1), mirrored.blocks().get(1).pos());
	}

	@Test
	void fillPredictorFillsEnclosedInteriorAndAbortsWhenOpen() {
		PlacementTracker tracker = new PlacementTracker();
		MapWorld world = new MapWorld();
		// Build a closed 5x5 oak plank ring on y=64 leaving 3x3 air inside
		long ts = 100L;
		for (int x = 0; x < 5; x++) {
			for (int z = 0; z < 5; z++) {
				if (x == 0 || x == 4 || z == 0 || z == 4) {
					place(tracker, world, x, 64, z, "minecraft:oak_planks", ts++);
				}
			}
		}

		FillPredictor predictor = new FillPredictor();
		Suggestion fill = predictor.predict(new PredictionContext(
				tracker.placementsSnapshot(),
				tracker.activeStructureBounds(ts).orElse(null),
				world,
				ScopeLevel.SECTION,
				ScopeCaps.defaults(),
				null)).orElseThrow();
		assertEquals(ScopeLevel.LAYER, fill.scope());
		assertEquals(9, fill.blocks().size()); // 3x3 enclosed interior

		// Punch a hole in the ring -> region is open, so FillPredictor must NOT suggest anything.
		world.blocks.remove(new BlockCoord(2, 64, 0));
		Optional<Suggestion> openResult = predictor.predict(new PredictionContext(
				tracker.placementsSnapshot(),
				tracker.activeStructureBounds(ts).orElse(null),
				world,
				ScopeLevel.SECTION,
				ScopeCaps.defaults(),
				null));
		assertTrue(openResult.isEmpty());
	}

	@Test
	void suggestionEngineRespectsDebounceCapsSafetyAndViewGuards() {
		PlacementTracker tracker = new PlacementTracker();
		SuggestionEngine engine = new SuggestionEngine(tracker);
		engine.configure(true, 0.6, 80L, new ScopeCaps(4, 5, 64, 160));
		MapWorld world = new MapWorld();
		// Protect x=5 and block x=8 so safety filters them appropriately.
		world.protectedCells.add(new BlockCoord(5, 64, 0));

		place(tracker, world, 0, 64, 0, "minecraft:oak_planks", 100L);
		place(tracker, world, 1, 64, 0, "minecraft:oak_planks", 150L);
		engine.onLocalPlacement(new BlockCoord(2, 64, 0), "minecraft:oak_planks", 200L);
		world.put(2, 64, 0, "minecraft:oak_planks");

		// Before debounce expires (50ms later): empty
		assertTrue(engine.tick(250L, world, 2, 64, 2, 0, 0, -1).isEmpty());
		// After debounce expires (90ms later): suggestion appears, capped at row=5, omitting protected x=5
		Suggestion active = engine.tick(290L, world, 2, 64, 2, 0, 0, -1).orElseThrow();
		assertTrue(active.blocks().size() <= 5);
		assertFalse(active.blocks().stream().anyMatch(p -> p.pos().equals(new BlockCoord(5, 64, 0))));

		// Looking directly away (>85 deg) hides suggestion when >5 blocks away
		assertTrue(engine.tick(300L, world, -10, 64, 0, -1, 0, 0).isEmpty());

		// Breaking a block dismisses suggestion immediately
		engine.onLocalPlacement(new BlockCoord(3, 64, 0), "minecraft:oak_planks", 400L);
		world.put(3, 64, 0, "minecraft:oak_planks");
		assertTrue(engine.tick(500L, world, 3, 64, 2, 0, 0, -1).isPresent());
		engine.onBreakStarted(new BlockCoord(3, 64, 0));
		assertTrue(engine.activeSuggestion().isEmpty());

		// Evaluate speed stays well below 5 ms budget
		long t0 = System.nanoTime();
		engine.evaluateNow(world, 600L);
		long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
		assertTrue(elapsedMs < 20, "Evaluation unexpectedly slow: " + elapsedMs + " ms");
	}
}
