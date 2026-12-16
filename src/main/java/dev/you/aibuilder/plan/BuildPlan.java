package dev.you.aibuilder.plan;

import java.util.List;

/**
 * Core composable build DSL contract between the LLM planner and deterministic compiler.
 */
public record BuildPlan(
		String name,
		String style,
		Footprint footprint,
		Foundation foundation,
		List<Floor> floors,
		Roof roof,
		List<Opening> openings,
		List<String> interior,
		String archetype,
		List<WingSpec> wings,
		List<PorchSpec> porches,
		TreeSpec treehouse,
		DetailSpec details) {

	public BuildPlan {
		floors = floors == null ? List.of() : List.copyOf(floors);
		openings = openings == null ? List.of() : List.copyOf(openings);
		interior = interior == null ? List.of() : List.copyOf(interior);
		archetype = (archetype == null || archetype.isBlank()) ? "auto" : archetype;
		wings = wings == null ? List.of() : List.copyOf(wings);
		porches = porches == null ? List.of() : List.copyOf(porches);
	}

	public BuildPlan(
			String name,
			String style,
			Footprint footprint,
			Foundation foundation,
			List<Floor> floors,
			Roof roof,
			List<Opening> openings,
			List<String> interior) {
		this(name, style, footprint, foundation, floors, roof, openings, interior,
				"auto", List.of(), List.of(), null, null);
	}

	public boolean isTreehouse() {
		return "treehouse".equalsIgnoreCase(archetype) || treehouse != null;
	}

	public String resolvedArchetype() {
		if (treehouse != null || "treehouse".equalsIgnoreCase(archetype)) {
			return "treehouse";
		}
		if (!"auto".equalsIgnoreCase(archetype) && archetype != null && !archetype.isBlank()) {
			return archetype.toLowerCase();
		}
		if ("modern".equalsIgnoreCase(style)) {
			return "modern";
		}
		return "house";
	}
}
