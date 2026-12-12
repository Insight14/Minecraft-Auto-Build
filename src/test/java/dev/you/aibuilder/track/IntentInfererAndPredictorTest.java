package dev.you.aibuilder.track;

import dev.you.aibuilder.llm.BuildIntent;
import dev.you.aibuilder.llm.PlannerBackend;
import dev.you.aibuilder.llm.PlannerException;
import dev.you.aibuilder.llm.RecentBlocks;
import dev.you.aibuilder.llm.SeedQuery;
import dev.you.aibuilder.llm.SiteContext;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.plan.BuildPlan;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IntentInfererAndPredictorTest {
	private static final class MapWorld implements WorldQuery {
		final Map<BlockCoord, String> blocks = new HashMap<>();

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
	}

	private static class StubBackend implements PlannerBackend {
		final AtomicInteger intentCalls = new AtomicInteger(0);
		volatile BuildIntent nextIntent = new BuildIntent("roof_gable", "x", 7, 7, 0.88);
		volatile PlannerException nextError = null;
		volatile CountDownLatch insideCall = null;
		volatile CountDownLatch releaseCall = null;

		@Override
		public BuildPlan plan(String description, SiteContext site) {
			throw new UnsupportedOperationException();
		}

		@Override
		public BuildPlan planWithCorrection(String description, SiteContext site, String validationErrors) {
			throw new UnsupportedOperationException();
		}

		@Override
		public BuildIntent inferIntent(RecentBlocks blocks) throws PlannerException {
			intentCalls.incrementAndGet();
			if (insideCall != null) {
				insideCall.countDown();
			}
			if (releaseCall != null) {
				try {
					releaseCall.await(2, TimeUnit.SECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}
			if (nextError != null) {
				throw nextError;
			}
			return nextIntent;
		}

		@Override
		public SeedQuery parseSeedQuery(String text) {
			throw new UnsupportedOperationException();
		}

		@Override
		public String explain(Object context, String instruction) {
			return "";
		}
	}

	@Test
	void respectsIdleThresholdHighConfidenceSkipAndBoundsCache() throws Exception {
		StubBackend backend = new StubBackend();
		ExecutorService exec = Executors.newSingleThreadExecutor();
		try {
			IntentInferer inferer = new IntentInferer(backend, exec, null);
			inferer.configure(1000L, 3, 0.85);
			PlacementTracker tracker = new PlacementTracker();

			tracker.onLocalPlacement(new BlockCoord(0, 64, 0), "minecraft:oak_planks", 1000L);
			tracker.onLocalPlacement(new BlockCoord(0, 64, 4), "minecraft:oak_planks", 1100L);
			tracker.onLocalPlacement(new BlockCoord(4, 64, 0), "minecraft:spruce_stairs[facing=east,half=bottom]", 1200L);

			// Before 1s idle -> does not trigger
			assertFalse(inferer.maybeTrigger(1900L, tracker, Optional.empty(), i -> {}));

			// High-confidence Tier-1 suggestion -> does not trigger
			Suggestion highT1 = new Suggestion("s1", ScopeLevel.ROW, List.of(), 0.90, "high");
			assertFalse(inferer.maybeTrigger(2500L, tracker, Optional.of(highT1), i -> {}));

			// Idle >= 1s and no high Tier-1 -> triggers async inference once
			CountDownLatch latch = new CountDownLatch(1);
			AtomicReference<BuildIntent> received = new AtomicReference<>();
			assertTrue(inferer.maybeTrigger(2500L, tracker, Optional.empty(), intent -> {
				received.set(intent);
				latch.countDown();
			}));
			assertTrue(latch.await(2, TimeUnit.SECONDS));
			assertEquals("roof_gable", received.get().kind());
			assertEquals(1, backend.intentCalls.get());

			// Minor addition inside bounds (+1 block) -> uses cache, does NOT re-call LLM
			tracker.onLocalPlacement(new BlockCoord(4, 64, 1), "minecraft:spruce_stairs[facing=east,half=bottom]", 3000L);
			assertFalse(inferer.maybeTrigger(4500L, tracker, Optional.empty(), i -> {}));
			assertEquals(1, backend.intentCalls.get());

			// Material expansion of structure bounds (>= 2 blocks larger) -> invalidates cache and triggers again
			CountDownLatch latch2 = new CountDownLatch(1);
			tracker.onLocalPlacement(new BlockCoord(8, 64, 4), "minecraft:oak_planks", 5000L);
			assertTrue(inferer.maybeTrigger(6200L, tracker, Optional.empty(), i -> latch2.countDown()));
			assertTrue(latch2.await(2, TimeUnit.SECONDS));
			assertEquals(2, backend.intentCalls.get());
		} finally {
			exec.shutdownNow();
		}
	}

	@Test
	void discardsStaleAsyncResultAndFailsSoftOnBackendError() throws Exception {
		StubBackend backend = new StubBackend();
		backend.insideCall = new CountDownLatch(1);
		backend.releaseCall = new CountDownLatch(1);
		ExecutorService exec = Executors.newSingleThreadExecutor();
		try {
			IntentInferer inferer = new IntentInferer(backend, exec, null);
			inferer.configure(1000L, 3, 0.85);
			PlacementTracker tracker = new PlacementTracker();
			tracker.onLocalPlacement(new BlockCoord(0, 64, 0), "minecraft:oak_planks", 1000L);
			tracker.onLocalPlacement(new BlockCoord(1, 64, 0), "minecraft:oak_planks", 1100L);
			tracker.onLocalPlacement(new BlockCoord(4, 64, 2), "minecraft:oak_planks", 1200L);

			AtomicInteger delivered = new AtomicInteger(0);
			assertTrue(inferer.maybeTrigger(2500L, tracker, Optional.empty(), i -> delivered.incrementAndGet()));
			assertTrue(backend.insideCall.await(2, TimeUnit.SECONDS));

			// Player builds again while LLM is in-flight -> bump generation
			inferer.onStructureChanged();
			backend.releaseCall.countDown();
			Thread.sleep(100L);
			assertEquals(0, delivered.get());
			assertTrue(inferer.cachedIntentFor(tracker.activeStructureBounds(2500L).orElseThrow(), 3).isEmpty());

			// Backend outage fails soft without crashing
			backend.insideCall = null;
			backend.releaseCall = null;
			backend.nextError = new PlannerException("Ollama is not running");
			tracker.onLocalPlacement(new BlockCoord(4, 65, 2), "minecraft:oak_planks", 3000L);
			assertTrue(inferer.maybeTrigger(4500L, tracker, Optional.empty(), i -> delivered.incrementAndGet()));
			Thread.sleep(100L);
			assertFalse(inferer.isInFlight());
			assertEquals(0, delivered.get());
			assertTrue(inferer.lastError().contains("Ollama is not running"));
		} finally {
			exec.shutdownNow();
		}
	}

	@Test
	void tier2IntentUnlocksRoofAndTowerSuggestionsInSuggestionEngine() {
		PlacementTracker tracker = new PlacementTracker();
		SuggestionEngine engine = new SuggestionEngine(tracker);
		MapWorld world = new MapWorld();

		// Ambiguous partial corners + 1 stair (Tier 1 alone has no suggestion)
		BlockCoord[] setup = {
				new BlockCoord(0, 64, 0),
				new BlockCoord(6, 64, 4),
				new BlockCoord(0, 65, 0)
		};
		world.put(setup[0].x(), setup[0].y(), setup[0].z(), "minecraft:oak_planks");
		world.put(setup[1].x(), setup[1].y(), setup[1].z(), "minecraft:oak_planks");
		world.put(setup[2].x(), setup[2].y(), setup[2].z(), "minecraft:spruce_stairs[facing=east,half=bottom]");
		tracker.onLocalPlacement(setup[0], "minecraft:oak_planks", 100L);
		tracker.onLocalPlacement(setup[1], "minecraft:oak_planks", 200L);
		tracker.onLocalPlacement(setup[2], "minecraft:spruce_stairs[facing=east,half=bottom]", 300L);

		assertTrue(engine.evaluateNow(world, 400L).isEmpty());

		// After Tier-2 infers roof_gable, SuggestionEngine proposes roof completion
		BuildIntent roofIntent = new BuildIntent("roof_gable", "x", 7, 5, 0.86);
		engine.setActiveIntent(roofIntent, tracker.activeStructureBounds(400L).orElse(null), 3);
		Suggestion roofSuggestion = engine.evaluateNow(world, 1500L).orElseThrow();
		assertEquals(ScopeLevel.SECTION, roofSuggestion.scope());
		assertTrue(roofSuggestion.label().contains("roof_gable"));
		assertTrue(roofSuggestion.blocks().stream().anyMatch(p -> p.pos().equals(new BlockCoord(0, 65, 4))));

		// Tower ring detection via Tier-2 intent raises next layer
		PlacementTracker towerTracker = new PlacementTracker();
		SuggestionEngine towerEngine = new SuggestionEngine(towerTracker);
		MapWorld towerWorld = new MapWorld();
		String cobble = "minecraft:cobblestone";
		BlockCoord[] corners = {
				new BlockCoord(0, 64, 0), new BlockCoord(4, 64, 0),
				new BlockCoord(0, 64, 4), new BlockCoord(4, 64, 4)
		};
		long ts = 100L;
		for (BlockCoord c : corners) {
			towerWorld.put(c.x(), c.y(), c.z(), cobble);
			towerTracker.onLocalPlacement(c, cobble, ts += 50L);
		}
		towerEngine.setActiveIntent(
				new BuildIntent("tower", "y", 10, 5, 0.82),
				towerTracker.activeStructureBounds(500L).orElse(null),
				4);
		Suggestion towerSuggestion = towerEngine.evaluateNow(towerWorld, 1600L).orElseThrow();
		assertEquals(ScopeLevel.LAYER, towerSuggestion.scope());
		assertEquals(4, towerSuggestion.blocks().size());
		assertTrue(towerSuggestion.blocks().stream().allMatch(p -> p.pos().y() == 65));
	}
}
