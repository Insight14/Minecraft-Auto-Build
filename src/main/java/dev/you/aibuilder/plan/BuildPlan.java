package dev.you.aibuilder.plan;

import java.util.List;

/**
 * Core build DSL contract between the LLM planner and deterministic compiler.
 */
public record BuildPlan(
		String name,
		String style,
		Footprint footprint,
		Foundation foundation,
		List<Floor> floors,
		Roof roof,
		List<Opening> openings,
		List<String> interior) {
}
