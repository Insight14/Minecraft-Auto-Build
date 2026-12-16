package dev.you.aibuilder.llm;

import dev.you.aibuilder.compile.Palettes;
import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.Floor;
import dev.you.aibuilder.plan.Footprint;
import dev.you.aibuilder.plan.Foundation;
import dev.you.aibuilder.plan.Opening;
import dev.you.aibuilder.plan.PlanValidator;
import dev.you.aibuilder.plan.Roof;
import dev.you.aibuilder.plan.TemplateLibrary;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Selects the nearest template from {@code templates/} and scales it to fit {@link SiteContext}.
 */
public final class TemplateFallback {
	public record FallbackResult(String templateName, BuildPlan plan) {
	}

	private TemplateFallback() {
	}

	public static FallbackResult pickNearestAndScale(String description, SiteContext site) {
		String templateName = chooseTemplateName(description, site);
		BuildPlan base = TemplateLibrary.get(templateName)
				.orElseGet(() -> TemplateLibrary.get("cottage").orElseThrow());
		BuildPlan scaled = scaleToSite(base, site);
		return new FallbackResult(templateName, scaled);
	}

	static String chooseTemplateName(String description, SiteContext site) {
		String text = description == null ? "" : description.toLowerCase(Locale.ROOT);
		if (text.contains("tree") || text.contains("canopy") || text.contains("leaf") || text.contains("leaves") || text.contains("branch")) return "treehouse";
		if (text.contains("modern") || text.contains("villa") || text.contains("quartz") || text.contains("pool") || text.contains("mansion")) return "modern_villa";
		if (text.contains("tower") || text.contains("watchtower") || text.contains("keep")) return "watchtower";
		if (text.contains("longhouse") || text.contains("hall") || text.contains("barn")) return "longhouse";
		if (text.contains("farm") || text.contains("manor") || text.contains("two-story") || text.contains("2 story")) return "farmhouse";
		if (text.contains("stilt") || text.contains("dock") || text.contains("pier") || text.contains("swamp")) return "stilt_house";
		if (text.contains("desert") || text.contains("sandstone") || text.contains("adobe") || text.contains("courtyard")) return "desert_house";
		if (text.contains("cabin") || text.contains("lodge") || text.contains("log")) return "cabin";
		if (text.contains("cottage") || text.contains("hut") || text.contains("cozy") || text.contains("house")) return "cottage";

		if (site != null) {
			String terrain = site.terrain() == null ? "" : site.terrain().toLowerCase(Locale.ROOT);
			String biome = site.biome() == null ? "" : site.biome().toLowerCase(Locale.ROOT);
			if (terrain.contains("wetland") || biome.contains("swamp") || biome.contains("mangrove")) {
				return "stilt_house";
			}
			if (biome.contains("desert") || biome.contains("badlands")) {
				return "desert_house";
			}
		}
		return "cottage";
	}

	public static BuildPlan scaleToSite(BuildPlan base, SiteContext site) {
		int maxW = (site != null && site.plot() != null)
				? Math.max(PlanValidator.MIN_FOOTPRINT, site.plot().width() - 2)
				: base.footprint().width();
		int maxD = (site != null && site.plot() != null)
				? Math.max(PlanValidator.MIN_FOOTPRINT, site.plot().depth() - 2)
				: base.footprint().depth();

		int w = clampAndPreferOdd(Math.min(base.footprint().width(), maxW));
		int d = clampAndPreferOdd(Math.min(base.footprint().depth(), maxD));

		String biome = site != null ? site.biome() : "minecraft:plains";
		BiomePalette bp = Palettes.forBiome(biome, base.style());
		String wallBlock = (site != null && site.palette() != null && !site.palette().wall().isEmpty())
				? site.palette().wall().getFirst()
				: bp.walls();
		String cornerBlock = (site != null && site.palette() != null && site.palette().wall().size() > 1)
				? site.palette().wall().get(1)
				: bp.corners();
		String roofBlock = (site != null && site.palette() != null && site.palette().roof() != null)
				? site.palette().roof()
				: bp.roof();
		String foundationBlock = (site != null && site.palette() != null && site.palette().foundation() != null)
				? site.palette().foundation()
				: bp.foundation();

		Foundation foundation = new Foundation(foundationBlock, base.foundation().depth(), base.foundation().stilts());

		List<Floor> scaledFloors = new ArrayList<>(base.floors().size());
		for (Floor f : base.floors()) {
			scaledFloors.add(new Floor(f.height(), wallBlock, cornerBlock, bp.floor()));
		}

		String roofStyle = base.roof().style();
		String ridgeAxis = base.roof().ridgeAxis();
		if ("gable".equalsIgnoreCase(roofStyle)) {
			ridgeAxis = w > d ? "x" : "z";
		}
		String chosenRoofBlock = base.isTreehouse() && base.roof().block().contains("leaves")
				? base.roof().block()
				: roofBlock;
		Roof roof = new Roof(roofStyle, chosenRoofBlock, base.roof().overhang(), ridgeAxis);

		List<Opening> scaledOpenings = new ArrayList<>();
		boolean hasDoor = false;
		for (Opening o : base.openings()) {
			int wallLen = ("north".equalsIgnoreCase(o.wall()) || "south".equalsIgnoreCase(o.wall())) ? w : d;
			int maxCount = wallLen / 3;
			if ("door".equalsIgnoreCase(o.type())) {
				int count = Math.max(1, Math.min(o.count(), Math.max(1, maxCount)));
				scaledOpenings.add(new Opening("door", o.wall(), count));
				hasDoor = true;
			} else if ("window".equalsIgnoreCase(o.type()) && wallLen >= 5 && maxCount >= 1) {
				int count = Math.min(o.count(), maxCount);
				if (count > 0) {
					scaledOpenings.add(new Opening("window", o.wall(), count));
				}
			}
		}
		if (!hasDoor) {
			scaledOpenings.addFirst(new Opening("door", "south", 1));
		}

		int maxInterior = Math.max(1, ((w - 2) * (d - 2)) / 2);
		List<String> scaledInterior = base.interior().size() <= maxInterior
				? base.interior()
				: base.interior().subList(0, maxInterior);

		return new BuildPlan(
				base.name(),
				base.style(),
				new Footprint(w, d),
				foundation,
				List.copyOf(scaledFloors),
				roof,
				List.copyOf(scaledOpenings),
				List.copyOf(scaledInterior),
				base.archetype(),
				base.wings(),
				base.porches(),
				base.treehouse(),
				base.details());
	}

	private static int clampAndPreferOdd(int value) {
		int clamped = Math.max(PlanValidator.MIN_FOOTPRINT, Math.min(PlanValidator.MAX_FOOTPRINT, value));
		if (clamped > PlanValidator.MIN_FOOTPRINT && clamped % 2 == 0) {
			clamped -= 1;
		}
		return clamped;
	}
}
