package dev.you.aibuilder.compile;

import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.TemplateLibrary;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanCompilerTest {
	@Test
	void compilesAllTemplatesDeterministicallyWithBottomUpSteps() {
		for (String name : TemplateLibrary.TEMPLATE_NAMES) {
			BuildPlan plan = TemplateLibrary.get(name).orElseThrow();
			Blueprint b1 = PlanCompiler.compile(plan, "minecraft:plains");
			Blueprint b2 = PlanCompiler.compile(plan, "minecraft:plains");

			assertEquals(b1, b2, "Compiler must be deterministic for " + name);
			assertTrue(b1.totalBlocks() > 50, "Expected substantial blocks for " + name);
			assertTrue(b1.totalBlocks() <= 6000, "Exceeded block cap for " + name);
			assertFalse(b1.steps().isEmpty());

			for (Step step : b1.steps()) {
				int prevY = Integer.MIN_VALUE;
				for (Placement p : step.placements()) {
					assertTrue(p.pos().y() >= prevY,
							"Step '" + step.label() + "' in " + name + " is not bottom-up sorted");
					prevY = p.pos().y();
				}
			}
		}
	}

	@Test
	void goldenSnapshotForCottageAndRotationInvariants() {
		BuildPlan cottage = TemplateLibrary.get("cottage").orElseThrow();
		Blueprint blueprint = PlanCompiler.compile(cottage, "minecraft:plains");

		// Golden step structure check
		List<String> labels = blueprint.steps().stream().map(Step::label).toList();
		assertEquals(
				List.of("Site prep", "Foundation", "Walls, floor 1", "Floor slab 1", "Openings", "Roof", "Interior"),
				labels);
		assertEquals(9, blueprint.width());
		assertEquals(7, blueprint.depth());

		// Rotation preserves total count and rotates coordinates & facing properties cleanly
		List<Placement> north = blueprint.toWorldPlacements(new BlockCoord(0, 64, 0), Facing.NORTH);
		List<Placement> east = blueprint.toWorldPlacements(new BlockCoord(0, 64, 0), Facing.EAST);
		List<Placement> south = blueprint.toWorldPlacements(new BlockCoord(0, 64, 0), Facing.SOUTH);
		List<Placement> west = blueprint.toWorldPlacements(new BlockCoord(0, 64, 0), Facing.WEST);

		assertEquals(north.size(), east.size());
		assertEquals(north.size(), south.size());
		assertEquals(north.size(), west.size());
		assertTrue(east.stream().anyMatch(p -> p.stateSpec().contains("oak_door") && p.stateSpec().contains("facing=west")));
	}
}
