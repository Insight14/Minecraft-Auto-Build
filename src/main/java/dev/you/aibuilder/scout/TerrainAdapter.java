package dev.you.aibuilder.scout;

import dev.you.aibuilder.compile.Palettes;
import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.llm.SiteContext;
import dev.you.aibuilder.llm.SiteContext.PaletteSummary;
import dev.you.aibuilder.llm.SiteContext.PlotSummary;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.Floor;
import dev.you.aibuilder.plan.Footprint;
import dev.you.aibuilder.plan.Foundation;
import dev.you.aibuilder.plan.Opening;
import dev.you.aibuilder.plan.PlanValidator;
import dev.you.aibuilder.plan.Roof;

import java.util.ArrayList;
import java.util.List;

/**
 * Adapts a {@link BuildPlan} and {@link SiteContext} to a scouted {@link Plot}
 * (cut/fill leveling vs stilts/pilings, orientation, and footprint fit).
 */
public final class TerrainAdapter {
	private TerrainAdapter() {
	}

	public static BuildPlan adaptPlan(BuildPlan plan, Plot plot) {
		if (plot == null) {
			return plan;
		}
		int w = Math.max(PlanValidator.MIN_FOOTPRINT, Math.min(plan.footprint().width(), plot.width()));
		int d = Math.max(PlanValidator.MIN_FOOTPRINT, Math.min(plan.footprint().depth(), plot.depth()));

		boolean stilts = plan.foundation().stilts() || plot.needsStilts();
		int depth = stilts
				? Math.max(plan.foundation().depth(), Math.min(8, Math.max(2, plot.pilingDepth())))
				: Math.max(plan.foundation().depth(), Math.min(4, Math.max(1, plot.relief() > 0 ? 2 : 1)));

		String foundationBlock = plan.foundation().block();
		if (stilts && plot.terrain() == TerrainClass.WETLAND) {
			foundationBlock = "oak_log";
		}
		Foundation adaptedFoundation = new Foundation(foundationBlock, depth, stilts);

		String ridgeAxis = plan.roof().ridgeAxis();
		if ("gable".equalsIgnoreCase(plan.roof().style())) {
			ridgeAxis = w > d ? "x" : "z";
		}
		Roof adaptedRoof = new Roof(plan.roof().style(), plan.roof().block(), plan.roof().overhang(), ridgeAxis);

		List<Opening> openings = new ArrayList<>();
		boolean hasDoor = false;
		for (Opening o : plan.openings()) {
			int wallLen = ("north".equalsIgnoreCase(o.wall()) || "south".equalsIgnoreCase(o.wall())) ? w : d;
			int maxCount = wallLen / 3;
			if ("door".equalsIgnoreCase(o.type())) {
				openings.add(new Opening("door", o.wall(), Math.max(1, Math.min(o.count(), Math.max(1, maxCount)))));
				hasDoor = true;
			} else if ("window".equalsIgnoreCase(o.type()) && wallLen >= 5 && maxCount >= 1) {
				int count = Math.min(o.count(), maxCount);
				if (count > 0) {
					openings.add(new Opening("window", o.wall(), count));
				}
			}
		}
		if (!hasDoor) {
			openings.addFirst(new Opening("door", "south", 1));
		}

		int maxInterior = Math.max(1, ((w - 2) * (d - 2)) / 2);
		List<String> interior = plan.interior().size() <= maxInterior
				? plan.interior()
				: plan.interior().subList(0, maxInterior);

		return new BuildPlan(
				plan.name(),
				plan.style(),
				new Footprint(w, d),
				adaptedFoundation,
				List.copyOf(plan.floors()),
				adaptedRoof,
				List.copyOf(openings),
				List.copyOf(interior));
	}

	public static SiteContext toSiteContext(Plot plot, StructureLocator structures, String timeOfDay, String userRequest) {
		BiomePalette bp = Palettes.forBiome(plot.biomeId(), null);
		List<String> nearby = structures == null
				? List.of()
				: structures.formatNearby(plot.origin().x() + plot.width() / 2, plot.origin().z() + plot.depth() / 2, 256);
		return new SiteContext(
				stripNs(plot.biomeId()),
				plot.terrain().id(),
				new PlotSummary(plot.width(), plot.depth(), plot.relief()),
				nearby,
				timeOfDay,
				new PaletteSummary(List.of(stripNs(bp.walls()), stripNs(bp.corners())),
						stripNs(bp.roof()), stripNs(bp.foundation())),
				userRequest);
	}

	private static String stripNs(String id) {
		int idx = id.indexOf(':');
		return idx >= 0 ? id.substring(idx + 1) : id;
	}
}
