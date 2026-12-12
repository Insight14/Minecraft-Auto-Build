package dev.you.aibuilder.compile;

import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.Floor;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic compiler pipeline converting a validated {@link BuildPlan} into an ordered {@link Blueprint}.
 */
public final class PlanCompiler {
	private PlanCompiler() {
	}

	public static Blueprint compile(BuildPlan plan, String biomeId) {
		return compile(plan, biomeId, null);
	}

	public static Blueprint compile(BuildPlan plan, String biomeId, int[] siteHeights) {
		return compile(plan, biomeId, siteHeights, 0L);
	}

	public static Blueprint compile(BuildPlan plan, String biomeId, int[] siteHeights, long designSeed) {
		Objects.requireNonNull(plan, "plan");
		BiomePalette palette = Palettes.forBiome(biomeId, plan.style());
		List<Step> steps = new ArrayList<>();

		addIfNonEmpty(steps, "Site prep", FoundationGenerator.levelAndFill(plan, siteHeights, palette));
		addIfNonEmpty(steps, "Foundation", FoundationGenerator.generate(plan, palette));

		int yBase = 1;
		for (int i = 0; i < plan.floors().size(); i++) {
			Floor floor = plan.floors().get(i);
			addIfNonEmpty(steps, "Walls, floor " + (i + 1), Walls.generate(plan, floor, i, yBase, palette));
			addIfNonEmpty(steps, "Floor slab " + (i + 1), Floors.generate(plan, floor, i, yBase, palette));
			yBase += floor.height();
		}

		addIfNonEmpty(steps, "Openings", Openings.generate(plan, palette));
		addIfNonEmpty(steps, "Roof", RoofGenerators.get(plan.roof().style()).generate(plan, palette));
		addIfNonEmpty(steps, "Interior", Interior.generate(plan, palette));
		if (designSeed != 0L) {
			addIfNonEmpty(steps, "Exterior details", ExteriorDetails.generate(plan, palette, designSeed));
		}

		return new Blueprint(plan.footprint().width(), plan.footprint().depth(), steps);
	}

	private static void addIfNonEmpty(List<Step> steps, String label, List<Placement> placements) {
		if (!placements.isEmpty()) {
			steps.add(new Step(label, placements));
		}
	}
}
