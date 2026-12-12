package dev.you.aibuilder.plan;

import dev.you.aibuilder.compile.Palettes;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanValidatorTest {
	private final PlanValidator validator = new PlanValidator(
			id -> Palettes.allKnownBlocks().contains(PlanValidator.normalizeBlockId(id)),
			Palettes.allKnownBlocks());

	private static BuildPlan validBasePlan() {
		return new BuildPlan(
				"Test Cabin",
				"rustic",
				new Footprint(9, 7),
				new Foundation("cobblestone", 1, false),
				List.of(new Floor(4, "oak_planks", "stripped_oak_log", "oak_planks")),
				new Roof("gable", "spruce_stairs", 1, "x"),
				List.of(
						new Opening("door", "south", 1),
						new Opening("window", "north", 2)),
				List.of("bed", "crafting_table", "furnace"));
	}

	@Test
	void allBuiltInTemplatesPassValidation() {
		for (String name : TemplateLibrary.TEMPLATE_NAMES) {
			BuildPlan plan = TemplateLibrary.get(name).orElseThrow();
			PlanValidator.ValidationResult res = validator.validate(plan);
			assertTrue(res.valid(), "Template " + name + " failed: " + res.formatErrors());
		}
	}

	@Test
	void rejectsInvalidFootprintAndFloorHeight() {
		BuildPlan base = validBasePlan();
		BuildPlan badFp = new BuildPlan(base.name(), base.style(), new Footprint(3, 35),
				base.foundation(), base.floors(), base.roof(), base.openings(), base.interior());
		assertFalse(validator.validate(badFp).valid());

		BuildPlan tooManyFloors = new BuildPlan(base.name(), base.style(), base.footprint(), base.foundation(),
				List.of(
						new Floor(6, "oak_planks", "stripped_oak_log", "oak_planks"),
						new Floor(6, "oak_planks", "stripped_oak_log", "oak_planks"),
						new Floor(6, "oak_planks", "stripped_oak_log", "oak_planks"),
						new Floor(6, "oak_planks", "stripped_oak_log", "oak_planks"),
						new Floor(3, "oak_planks", "stripped_oak_log", "oak_planks")),
				base.roof(), base.openings(), base.interior());
		assertFalse(validator.validate(tooManyFloors).valid());
	}

	@Test
	void rejectsStairsInWallsAndMissingDoorAndBadGableAxis() {
		BuildPlan base = validBasePlan();
		BuildPlan stairWall = new BuildPlan(base.name(), base.style(), base.footprint(), base.foundation(),
				List.of(new Floor(4, "spruce_stairs", "stripped_oak_log", "oak_planks")),
				base.roof(), base.openings(), base.interior());
		assertFalse(validator.validate(stairWall).valid());

		BuildPlan noDoor = new BuildPlan(base.name(), base.style(), base.footprint(), base.foundation(),
				base.floors(), base.roof(), List.of(new Opening("window", "north", 2)), base.interior());
		assertFalse(validator.validate(noDoor).valid());

		// width 9 > depth 7 -> gable ridgeAxis 'z' is along shorter side and must be rejected
		BuildPlan wrongAxis = new BuildPlan(base.name(), base.style(), base.footprint(), base.foundation(),
				base.floors(), new Roof("gable", "spruce_stairs", 1, "z"), base.openings(), base.interior());
		assertFalse(validator.validate(wrongAxis).valid());
	}

	@Test
	void rejectsUnknownInteriorAndTooManyOpenings() {
		BuildPlan base = validBasePlan();
		BuildPlan badInterior = new BuildPlan(base.name(), base.style(), base.footprint(), base.foundation(),
				base.floors(), base.roof(), base.openings(), List.of("diamond_throne"));
		assertFalse(validator.validate(badInterior).valid());

		BuildPlan tooManyWindows = new BuildPlan(base.name(), base.style(), base.footprint(), base.foundation(),
				base.floors(), base.roof(),
				List.of(new Opening("door", "south", 1), new Opening("window", "south", 5)),
				base.interior());
		assertFalse(validator.validate(tooManyWindows).valid());
	}
}
