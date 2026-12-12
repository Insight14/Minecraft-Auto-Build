package dev.you.aibuilder.llm;

import dev.you.aibuilder.plan.BuildPlan;

/**
 * Abstraction over local or hosted LLM backends.
 */
public interface PlannerBackend {
	BuildPlan plan(String description, SiteContext site) throws PlannerException;

	default BuildPlan planWithCorrection(String description, SiteContext site, String validationErrors)
			throws PlannerException {
		return plan(description + "\nPrevious output failed validation with errors: " + validationErrors
				+ "\nFix every error and output valid JSON.", site);
	}

	BuildIntent inferIntent(RecentBlocks blocks) throws PlannerException;

	SeedQuery parseSeedQuery(String text) throws PlannerException;

	String explain(Object context, String instruction) throws PlannerException;
}
