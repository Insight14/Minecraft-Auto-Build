package dev.you.aibuilder.llm;

import dev.you.aibuilder.compile.Blueprint;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.BuildVariation;
import dev.you.aibuilder.plan.BuildVariation.RecentBuildHistory;
import dev.you.aibuilder.plan.BuildVariation.UniqueOutcome;
import dev.you.aibuilder.plan.PlanSchema;
import dev.you.aibuilder.plan.PlanValidator;
import dev.you.aibuilder.plan.PlanValidator.ValidationResult;
import dev.you.aibuilder.plan.PromptTraitClassifier;

import java.util.Objects;

/**
 * Coordinates LLM planning, validation, single-retry correction, uniqueness diversification, and template fallback.
 */
public final class PlanPipeline {
	private static final RecentBuildHistory DEFAULT_BUILD_HISTORY = new RecentBuildHistory(16);

	public enum PathUsed {
		LLM_FIRST_TRY,
		LLM_RETRY,
		TEMPLATE_FALLBACK
	}

	public record PlanResult(
			BuildPlan plan,
			PathUsed pathUsed,
			String summaryMessage,
			ValidationResult validation,
			long elapsedMs,
			String rawJson) {
	}

	public record UniquePlanResult(
			BuildPlan plan,
			long designSeed,
			Blueprint blueprint,
			PathUsed pathUsed,
			String summaryMessage,
			ValidationResult validation,
			long elapsedMs,
			String rawJson,
			double minDiffRatio) {
	}

	private final PlannerBackend backend;
	private final PlanValidator validator;
	private final LlmLog llmLog;
	private final String modelName;

	public PlanPipeline(PlannerBackend backend, PlanValidator validator, LlmLog llmLog, String modelName) {
		this.backend = Objects.requireNonNull(backend, "backend");
		this.validator = Objects.requireNonNull(validator, "validator");
		this.llmLog = Objects.requireNonNull(llmLog, "llmLog");
		this.modelName = modelName == null ? "unknown" : modelName;
	}

	public PlanResult generate(String description, SiteContext site) {
		long startNs = System.nanoTime();
		String firstErrors = null;
		String failureReason;

		try {
			BuildPlan candidate = backend.plan(description, site);
			ValidationResult res1 = validator.validate(candidate);
			if (res1.valid()) {
				long ms = elapsedMs(startNs);
				llmLog.log("plan", modelName, ms, "LLM_FIRST_TRY", "req=" + description + " name=" + candidate.name());
				return new PlanResult(
						candidate,
						PathUsed.LLM_FIRST_TRY,
						String.format("Planned '%s' with %s in %.1fs.", candidate.name(), modelName, ms / 1000.0),
						res1,
						ms,
						PlanSchema.toJson(candidate));
			}
			firstErrors = res1.formatErrors();
			llmLog.log("plan", modelName, elapsedMs(startNs), "VALIDATION_FAILED_1", firstErrors);

			BuildPlan retried = backend.planWithCorrection(description, site, firstErrors);
			ValidationResult res2 = validator.validate(retried);
			if (res2.valid()) {
				long ms = elapsedMs(startNs);
				llmLog.log("plan_retry", modelName, ms, "LLM_RETRY", "req=" + description + " name=" + retried.name());
				return new PlanResult(
						retried,
						PathUsed.LLM_RETRY,
						String.format("Planned '%s' with %s after 1 correction retry in %.1fs.",
								retried.name(), modelName, ms / 1000.0),
						res2,
						ms,
						PlanSchema.toJson(retried));
			}
			failureReason = "LLM validation failed twice: " + res2.formatErrors();
			llmLog.log("plan_retry", modelName, elapsedMs(startNs), "VALIDATION_FAILED_2", res2.formatErrors());
		} catch (PlannerException e) {
			failureReason = e.getMessage();
			llmLog.log("plan", modelName, elapsedMs(startNs), "BACKEND_ERROR", failureReason);
		}

		TemplateFallback.FallbackResult fallback = TemplateFallback.pickNearestAndScale(description, site);
		ValidationResult fallbackValidation = validator.validate(fallback.plan());
		long ms = elapsedMs(startNs);
		llmLog.log("fallback", modelName, ms, "TEMPLATE_FALLBACK",
				"template=" + fallback.templateName() + " reason=" + failureReason);

		String msg = String.format(
				"%s — fell back to scaled template '%s' (%dx%d).",
				failureReason,
				fallback.templateName(),
				fallback.plan().footprint().width(),
				fallback.plan().footprint().depth());
		return new PlanResult(
				fallback.plan(),
				PathUsed.TEMPLATE_FALLBACK,
				msg,
				fallbackValidation,
				ms,
				PlanSchema.toJson(fallback.plan()));
	}

	public UniquePlanResult generateUnique(
			String description,
			SiteContext site,
			String biomeId,
			int[] siteHeights,
			long executionSeed,
			double minUniquenessRatio) {
		return generateUnique(description, site, biomeId, siteHeights, executionSeed, minUniquenessRatio, DEFAULT_BUILD_HISTORY);
	}

	public UniquePlanResult generateUnique(
			String description,
			SiteContext site,
			String biomeId,
			int[] siteHeights,
			long executionSeed,
			double minUniquenessRatio,
			RecentBuildHistory history) {
		long seed = executionSeed == 0L ? BuildVariation.nextExecutionSeed() : executionSeed;
		String traitHint = PromptTraitClassifier.classify(description).toPromptSummary();
		SiteContext hintedSite = site != null
				? site.withVariationHint(BuildVariation.promptVariationHint(seed) + " Traits: [" + traitHint + "]")
				: null;
		PlanResult baseResult = generate(description, hintedSite);
		UniqueOutcome outcome = BuildVariation.ensureUnique(
				BuildVariation.enforcePromptIntent(description, baseResult.plan(), hintedSite, seed),
				hintedSite,
				biomeId,
				siteHeights,
				validator,
				seed,
				minUniquenessRatio,
				history);
		ValidationResult finalValidation = validator.validate(outcome.plan());
		llmLog.log("uniqueness", modelName, baseResult.elapsedMs(),
				String.format("seed=%08x minDiff=%.2f", seed & 0xFFFFFFFFL, outcome.minDiffAgainstRecent()),
				"blocks=" + outcome.blueprint().totalBlocks());
		return new UniquePlanResult(
				outcome.plan(),
				outcome.designSeed(),
				outcome.blueprint(),
				baseResult.pathUsed(),
				baseResult.summaryMessage(),
				finalValidation,
				baseResult.elapsedMs(),
				PlanSchema.toJson(outcome.plan()),
				outcome.minDiffAgainstRecent());
	}

	private static long elapsedMs(long startNs) {
		return (System.nanoTime() - startNs) / 1_000_000L;
	}
}
