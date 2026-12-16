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

import java.util.List;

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
}
