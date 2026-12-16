package dev.you.aibuilder.compile;

import dev.you.aibuilder.llm.SiteContext;
import dev.you.aibuilder.llm.SiteContext.PaletteSummary;
import dev.you.aibuilder.llm.SiteContext.PlotSummary;
import dev.you.aibuilder.llm.TemplateFallback;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BranchPod;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.BuildVariation;
import dev.you.aibuilder.plan.DetailSpec;
import dev.you.aibuilder.plan.PlanValidator;
import dev.you.aibuilder.plan.TemplateLibrary;
import dev.you.aibuilder.plan.TreeSpec;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComposableArchitectureTest {
	private final PlanValidator validator = new PlanValidator(
			id -> Palettes.allKnownBlocks().contains(PlanValidator.normalizeBlockId(id)),
			Palettes.allKnownBlocks());

	@Test
	void treehouseTemplateAndPromptIntentCompileTrunksBranchesLeavesAndLadders() {
		BuildPlan treehouse = TemplateLibrary.get("treehouse").orElseThrow();
		assertTrue(validator.validate(treehouse).valid());

		Blueprint bp = PlanCompiler.compile(treehouse, "minecraft:plains", null, 12345L);
		List<Placement> all = bp.allRelativePlacements(Facing.NORTH);

		assertTrue(all.stream().anyMatch(p -> p.stateSpec().contains("_leaves")));
		assertTrue(all.stream().anyMatch(p -> p.stateSpec().contains("_log")));
		assertTrue(all.stream().anyMatch(p -> p.stateSpec().contains("minecraft:ladder")));
		assertTrue(all.stream().anyMatch(p -> p.stateSpec().contains("minecraft:chain")));
		assertTrue(all.stream().anyMatch(p -> p.stateSpec().contains("minecraft:lantern")));

		// Verify even if an LLM returned a boxy cottage plan for a treehouse prompt, enforcePromptIntent upgrades it!
		BuildPlan boxyCottage = TemplateLibrary.get("cottage").orElseThrow();
		BuildPlan upgraded = BuildVariation.enforcePromptIntent(
				"tree house with roof made of leaves and branches as rooms and stem as ladder",
				boxyCottage,
				null,
				99L);
		assertTrue(upgraded.isTreehouse());
		assertTrue(validator.validate(upgraded).valid(), validator.validate(upgraded).formatErrors());
		Blueprint treeBp = PlanCompiler.compile(upgraded, "minecraft:forest", null, 99L);
		List<Placement> upgradedPlacements = treeBp.allRelativePlacements(Facing.NORTH);
		assertTrue(upgradedPlacements.stream().anyMatch(p -> p.stateSpec().contains("azalea_leaves")));
		assertTrue(upgradedPlacements.stream().anyMatch(p -> p.stateSpec().contains("minecraft:ladder")));
	}

	@Test
	void spiralStaircaseAndCherryMultiPodCanopyCompileCleanly() {
		BuildPlan base = TemplateLibrary.get("treehouse").orElseThrow();
		TreeSpec spiralCherry = new TreeSpec(
				2, 11, "cherry", "spiral_outside", "leaf_umbrella", "cherry_leaves",
				List.of(
						new BranchPod(7, 1, 0, 5, 5, 4, "octagonal", true, "pagoda", false),
						new BranchPod(-6, -1, 1, 5, 5, 3, "rect", false, "canopy", false)),
				true, true);
		BuildPlan cherryTree = new BuildPlan(
				"Cherry Umbrella Treehouse", "rustic", base.footprint(), base.foundation(), base.floors(),
				base.roof(), base.openings(), base.interior(),
				"treehouse", List.of(), List.of(), spiralCherry,
				new DetailSpec(true, false, false, false, true, false, false));

		Blueprint bp = PlanCompiler.compile(cherryTree, "minecraft:cherry_grove", null, 777L);
		List<Placement> all = bp.allRelativePlacements(Facing.NORTH);
		assertTrue(all.stream().anyMatch(p -> p.stateSpec().contains("cherry_leaves")));
		assertTrue(all.stream().anyMatch(p -> p.stateSpec().contains("cherry_stairs")));
		assertTrue(all.stream().anyMatch(p -> p.stateSpec().contains("cherry_fence")));
	}

	@Test
	void modernVillaAndFramedCabinFallbacksValidateAndBuildWingsPorchesAndPools() {
		SiteContext plains = new SiteContext(
				"plains",
				"plains",
				new PlotSummary(17, 15, 1),
				List.of(),
				"day",
				new PaletteSummary(List.of("oak_planks", "oak_log"), "oak_stairs", "cobblestone"),
				"modern villa with pool");

		TemplateFallback.FallbackResult modernRes = TemplateFallback.pickNearestAndScale("modern villa with pool", plains);
		assertTrue(validator.validate(modernRes.plan()).valid());
		Blueprint modernBp = PlanCompiler.compile(modernRes.plan(), "minecraft:plains", null, 55L);
		List<Placement> modernAll = modernBp.allRelativePlacements(Facing.NORTH);
		assertTrue(modernAll.stream().anyMatch(p -> p.stateSpec().contains("smooth_quartz")));
		assertTrue(modernAll.stream().anyMatch(p -> p.stateSpec().contains("minecraft:water")));

		BuildPlan variedModern1 = BuildVariation.diversify(modernRes.plan(), plains, "minecraft:plains", 111L, 0);
		BuildPlan variedModern2 = BuildVariation.diversify(modernRes.plan(), plains, "minecraft:plains", 222L, 1);
		assertTrue(validator.validate(variedModern1).valid());
		assertTrue(validator.validate(variedModern2).valid());
		assertFalse(variedModern1.wings().isEmpty());
	}

	@Test
	void interiorsMixCreativeThemesAndBasicStarterLayoutsAcrossSeeds() {
		BuildPlan cottage = TemplateLibrary.get("cottage").orElseThrow();
		BuildPlan modern = TemplateLibrary.get("modern_villa").orElseThrow();

		Set<Interior.Theme> observedThemes = new HashSet<>();
		Set<Set<String>> distinctBlockSets = new HashSet<>();
		Set<String> nonAirKnown = new HashSet<>(Palettes.allKnownBlocks());
		nonAirKnown.add("minecraft:air");
		nonAirKnown.add("minecraft:glass");
		nonAirKnown.add("minecraft:ladder");

		for (long seed = 1L; seed <= 24L; seed++) {
			observedThemes.add(Interior.selectTheme(cottage, Palettes.forBiome("minecraft:plains", "rustic"), seed));
			List<Placement> rusticInterior = Interior.generate(cottage, Palettes.forBiome("minecraft:plains", "rustic"), seed);
			assertFalse(rusticInterior.isEmpty());
			distinctBlockSets.add(rusticInterior.stream().map(Placement::stateSpec).collect(Collectors.toSet()));

			List<Placement> modernInterior = Interior.generate(modern, Palettes.forBiome("minecraft:plains", "modern"), seed);
			assertFalse(modernInterior.isEmpty());
			for (Placement p : modernInterior) {
				String base = baseId(p.stateSpec());
				assertTrue(nonAirKnown.contains(base) || base.contains("carpet") || base.contains("_bed"),
						"Unknown block in interior: " + p.stateSpec());
			}
		}

		// Should include BOTH uncluttered BASIC_STARTER and creative themes, plus diverse outputs
		assertTrue(observedThemes.contains(Interior.Theme.BASIC_STARTER), "Expected occasional basic starter layout");
		assertTrue(observedThemes.size() >= 3, "Expected creative theme variety, got " + observedThemes);
		assertTrue(distinctBlockSets.size() >= 3, "Expected varied interior furniture across seeds");
	}

	@Test
	void treehouseInteriorsIncludeNatureDetailsAndKeepCentralHubOpen() {
		BuildPlan treehouse = TemplateLibrary.get("treehouse").orElseThrow();
		Set<String> allEmittedBlocks = new HashSet<>();

		for (long seed = 1L; seed <= 12L; seed++) {
			Blueprint bp = PlanCompiler.compile(treehouse, "minecraft:forest", null, seed);
			List<Placement> all = bp.allRelativePlacements(Facing.NORTH);
			assertEquals(bp, PlanCompiler.compile(treehouse, "minecraft:forest", null, seed));
			all.forEach(p -> allEmittedBlocks.add(p.stateSpec()));
		}

		assertTrue(allEmittedBlocks.stream().anyMatch(s -> s.contains("moss_carpet") || s.contains("flowering_azalea")),
				"Expected organic botanical touches in treehouse interiors");
		assertTrue(allEmittedBlocks.stream().anyMatch(s -> s.contains("bookshelf") || s.contains("smoker")),
				"Expected functional cozy furnishings in treehouse interiors");
		assertTrue(allEmittedBlocks.stream().anyMatch(s -> s.equals("minecraft:glass")),
				"Expected glass floor peek window in CANOPY_STUDY_LOUNGE variant");
	}

	private static String baseId(String stateSpec) {
		int idx = stateSpec.indexOf('[');
		return idx >= 0 ? stateSpec.substring(0, idx) : stateSpec;
	}
}
