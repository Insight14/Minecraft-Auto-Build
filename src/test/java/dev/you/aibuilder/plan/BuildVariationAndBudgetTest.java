package dev.you.aibuilder.plan;

import dev.you.aibuilder.compile.Blueprint;
import dev.you.aibuilder.compile.ExteriorDetails;
import dev.you.aibuilder.compile.Palettes;
import dev.you.aibuilder.compile.PlanCompiler;
import dev.you.aibuilder.llm.BuildIntent;
import dev.you.aibuilder.llm.LlmLog;
import dev.you.aibuilder.llm.PlanPipeline;
import dev.you.aibuilder.llm.PlanPipeline.UniquePlanResult;
import dev.you.aibuilder.llm.PlannerBackend;
import dev.you.aibuilder.llm.RecentBlocks;
import dev.you.aibuilder.llm.SeedQuery;
import dev.you.aibuilder.llm.SiteContext;
import dev.you.aibuilder.llm.SiteContext.PaletteSummary;
import dev.you.aibuilder.llm.SiteContext.PlotSummary;
import dev.you.aibuilder.plan.BuildVariation.RecentBuildHistory;
import dev.you.aibuilder.render.GhostCuller;
import dev.you.aibuilder.render.GhostEntry;
import dev.you.aibuilder.render.GhostOwner;
import dev.you.aibuilder.render.GhostSet;
import dev.you.aibuilder.render.GhostTint;
import dev.you.aibuilder.track.PlacementTracker;
import dev.you.aibuilder.track.SuggestionEngine;
import dev.you.aibuilder.track.WorldQuery;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildVariationAndBudgetTest {
	private static SiteContext sampleSite(String prompt) {
		return new SiteContext(
				"plains",
				"plains",
				new PlotSummary(15, 13, 1),
				List.of(),
				"day",
				new PaletteSummary(List.of("oak_planks", "stripped_oak_log"), "oak_stairs", "cobblestone"),
				prompt);
	}

	@Test
	void repeatedRunsAtSameSeedAndCoordsExceedMinimumUniquenessAndValidate(@TempDir Path tempDir) {
		BuildPlan fixedLlmReply = TemplateLibrary.get("cottage").orElseThrow();
		PlannerBackend fixedBackend = new PlannerBackend() {
			@Override
			public BuildPlan plan(String description, SiteContext site) {
				return fixedLlmReply;
			}

			@Override
			public BuildPlan planWithCorrection(String description, SiteContext site, String validationErrors) {
				return fixedLlmReply;
			}

			@Override
			public BuildIntent inferIntent(RecentBlocks blocks) {
				return new BuildIntent("other", "none", 1, 1, 0.1);
			}

			@Override
			public SeedQuery parseSeedQuery(String text) {
				return new SeedQuery("1.21.1", List.of(), List.of());
			}

			@Override
			public String explain(Object context, String instruction) {
				return "";
			}
		};

		PlanValidator validator = new PlanValidator(
				id -> Palettes.allKnownBlocks().contains(PlanValidator.normalizeBlockId(id)),
				Palettes.allKnownBlocks());
		PlanPipeline pipeline = new PlanPipeline(
				fixedBackend, validator, new LlmLog(tempDir.resolve("uniq.log")), "test-model");
		SiteContext site = sampleSite("cozy cottage");
		RecentBuildHistory sharedHistory = new RecentBuildHistory(16);

		List<Blueprint> built = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			UniquePlanResult res = pipeline.generateUnique(
					"cozy cottage",
					site,
					"minecraft:plains",
					null,
					BuildVariation.nextExecutionSeed(),
					0.20,
					sharedHistory);
			assertTrue(res.validation().valid(), "Varied plan must validate: " + res.validation().formatErrors());
			assertTrue(res.blueprint().totalBlocks() > 100);
			assertTrue(res.blueprint().steps().stream().anyMatch(s -> "Exterior details".equals(s.label())));
			for (Blueprint prev : built) {
				double diff = BuildVariation.blockDifferenceRatio(res.blueprint(), prev);
				assertTrue(diff >= 0.20,
						String.format("Expected >= 20%% block uniqueness, got %.2f%%", diff * 100.0));
			}
			built.add(res.blueprint());
		}

		// Simulate two completely independent singleplayer sessions (zero shared history!)
		UniquePlanResult userA = pipeline.generateUnique(
				"cozy cottage", site, "minecraft:plains", null, 0x1111_2222_3333_4444L, 0.20, new RecentBuildHistory(4));
		UniquePlanResult userB = pipeline.generateUnique(
				"cozy cottage", site, "minecraft:plains", null, 0x9999_8888_7777_6666L, 0.20, new RecentBuildHistory(4));
		double crossUserDiff = BuildVariation.blockDifferenceRatio(userA.blueprint(), userB.blueprint());
		assertTrue(crossUserDiff >= 0.20,
				String.format("Independent users at same seed/coords only differed by %.2f%%", crossUserDiff * 100.0));
	}

	@Test
	void exteriorDetailsGenerateGroundedPlacements() {
		BuildPlan cabin = TemplateLibrary.get("cabin").orElseThrow();
		List<Placement> details = ExteriorDetails.generate(cabin, Palettes.forBiome("minecraft:taiga", "rustic"), 987654321L);
		assertTrue(details.size() >= 10);
		Blueprint compiled = PlanCompiler.compile(cabin, "minecraft:taiga", null, 987654321L);
		assertEquals("Exterior details", compiled.steps().getLast().label());
	}

	@Test
	void meetsSection17PerformanceBudgetsForTier1PredictionAnd2000GhostPartitioning() {
		PlacementTracker tracker = new PlacementTracker();
		SuggestionEngine engine = new SuggestionEngine(tracker);
		WorldQuery openWorld = new WorldQuery() {
			@Override
			public boolean isEmptyOrReplaceable(BlockCoord pos) {
				return true;
			}

			@Override
			public boolean isSolidOrOccupied(BlockCoord pos) {
				return false;
			}

			@Override
			public String getBlockState(BlockCoord pos) {
				return "minecraft:air";
			}
		};
		for (int i = 0; i < 64; i++) {
			tracker.onLocalPlacement(new BlockCoord(i, 64, 0), "minecraft:oak_planks", 1000L + i);
		}
		// Warm up JIT slightly
		for (int i = 0; i < 10; i++) {
			engine.evaluateNow(openWorld, 2000L + i);
		}
		long t0 = System.nanoTime();
		for (int i = 0; i < 20; i++) {
			engine.evaluateNow(openWorld, 3000L + i);
		}
		double avgTier1Ms = ((System.nanoTime() - t0) / 20.0) / 1_000_000.0;
		assertTrue(avgTier1Ms < 5.0, "Tier-1 average exceeded 5ms budget: " + avgTier1Ms + " ms");

		List<GhostEntry> ghosts = new ArrayList<>(2000);
		for (int i = 0; i < 2000; i++) {
			int x = i % 20;
			int y = 64 + (i / 400);
			int z = (i / 20) % 20;
			ghosts.add(new GhostEntry(new BlockCoord(x, y, z), "minecraft:oak_planks", GhostOwner.PREVIEW, 0.42F));
		}
		long g0 = System.nanoTime();
		List<GhostCuller.BucketData> buckets = GhostCuller.partition(GhostSet.of(ghosts, GhostTint.GREEN));
		double partitionMs = (System.nanoTime() - g0) / 1_000_000.0;
		assertTrue(buckets.size() > 1);
		assertTrue(partitionMs < 100.0, "2000-ghost partitioning unexpectedly slow: " + partitionMs + " ms");
	}
}
