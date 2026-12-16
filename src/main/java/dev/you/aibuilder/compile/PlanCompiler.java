package dev.you.aibuilder.compile;

import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.Floor;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic composable compiler pipeline converting a validated {@link BuildPlan}
 * into ordered {@link Step}s for treehouses, multi-wing houses/cabins, and modern villas.
 */
public final class PlanCompiler {
	private PlanCompiler() {
	}

	public static Blueprint compile(BuildPlan plan, String biomeId) {
		return compile(plan, biomeId, null, 0L);
	}

	public static Blueprint compile(BuildPlan plan, String biomeId, int[] siteHeights) {
		return compile(plan, biomeId, siteHeights, 0L);
	}

	public static Blueprint compile(BuildPlan plan, String biomeId, int[] siteHeights, long designSeed) {
		Objects.requireNonNull(plan, "plan");
		BiomePalette palette = Palettes.forBiome(biomeId, plan.style());
		List<Step> steps = new ArrayList<>();

		if (plan.isTreehouse()) {
			addIfNonEmpty(steps, "Site prep", FoundationGenerator.levelAndFill(plan, siteHeights, palette));
			for (Step s : TreehouseGenerator.generate(plan, palette, designSeed)) {
				addIfNonEmpty(steps, s.label(), s.placements());
			}
			return new Blueprint(plan.footprint().width(), plan.footprint().depth(), steps);
		}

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
		addIfNonEmpty(steps, "Interior", Interior.generate(plan, palette, designSeed));

		boolean hasComposableFeatures = (plan.wings() != null && !plan.wings().isEmpty())
				|| (plan.porches() != null && !plan.porches().isEmpty())
				|| plan.details() != null;

		if (hasComposableFeatures) {
			addIfNonEmpty(steps, "Wings & terraces", WingAndPorchGenerator.generateWings(plan, palette));
			addIfNonEmpty(steps, "Porches & stairs", WingAndPorchGenerator.generatePorches(plan, palette));
		}

		if (designSeed != 0L || hasComposableFeatures) {
			addIfNonEmpty(steps, "Pro detailing", ProDetailing.generate(plan, palette, designSeed));
			if (designSeed != 0L && !"modern".equalsIgnoreCase(plan.resolvedArchetype())) {
				addIfNonEmpty(steps, "Exterior details", ExteriorDetails.generate(plan, palette, designSeed));
			}
		}

		return new Blueprint(plan.footprint().width(), plan.footprint().depth(), steps);
	}

	private static void addIfNonEmpty(List<Step> steps, String label, List<Placement> placements) {
		if (!placements.isEmpty()) {
			steps.add(new Step(label, placements));
		}
	}
}
