package dev.you.aibuilder.seed;

import dev.you.aibuilder.llm.LlmLog;
import dev.you.aibuilder.llm.PlannerBackend;
import dev.you.aibuilder.llm.PlannerException;
import dev.you.aibuilder.llm.SeedQuery;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Coordinates natural-language seed parsing, Cubiomes CLI search, and LLM build-idea pitches.
 */
public final class SeedSearchPipeline {
	public record SearchOutcome(
			SeedQuery query,
			boolean usedFallbackParser,
			List<SeedResult> topResults,
			String note) {
	}

	private final PlannerBackend backend;
	private final SeedSearch seedSearch;
	private final LlmLog llmLog;
	private final String modelName;

	public SeedSearchPipeline(PlannerBackend backend, SeedSearch seedSearch, LlmLog llmLog, String modelName) {
		this.backend = Objects.requireNonNull(backend, "backend");
		this.seedSearch = Objects.requireNonNull(seedSearch, "seedSearch");
		this.llmLog = Objects.requireNonNull(llmLog, "llmLog");
		this.modelName = modelName == null ? "unknown" : modelName;
	}

	public SeedSearch seedSearch() {
		return seedSearch;
	}

	public SearchOutcome run(
			String userText,
			long startSeed,
			long count,
			int threads,
			int topLimit,
			Consumer<SeedResult> onStreamedHit) throws IOException, InterruptedException {
		long startNs = System.nanoTime();
		SeedQuery query;
		boolean usedFallback = false;
		String parseNote = "";

		try {
			SeedQuery raw = backend.parseSeedQuery(userText);
			query = SeedQueryValidator.validateAndNormalize(raw, SeedQueryValidator.PINNED_MC_VERSION);
			llmLog.log("seed_query", modelName, elapsedMs(startNs), "LLM_OK", userText);
		} catch (PlannerException | IllegalArgumentException e) {
			usedFallback = true;
			query = SeedQueryValidator.parseFallback(userText, SeedQueryValidator.PINNED_MC_VERSION);
			parseNote = "LLM seed query fallback (" + e.getMessage() + ")";
			llmLog.log("seed_query", modelName, elapsedMs(startNs), "FALLBACK", e.getMessage());
		}

		List<SeedResult> hits = seedSearch.search(
				query, startSeed, count, threads, Math.max(topLimit * 2, 10), onStreamedHit);
		List<SeedResult> top = hits.size() <= topLimit ? hits : hits.subList(0, topLimit);

		List<SeedResult> annotated = new ArrayList<>(top.size());
		for (SeedResult r : top) {
			String pitch = "";
			try {
				pitch = backend.explain(
						r.hits(),
						"Write one short sentence pitching build ideas for seed " + r.seed()
								+ " (MC " + r.mcVersion() + ") based strictly on these hits.");
			} catch (PlannerException ignored) {
				pitch = "Build near spawn (" + r.spawn().x() + ", " + r.spawn().z() + ") near " + r.hitsSummary() + ".";
			}
			annotated.add(r.withPitch(pitch));
		}

		String summary = String.format(
				"MC %s: found %d matching seeds%s.",
				query.version(),
				annotated.size(),
				usedFallback ? " [" + parseNote + "]" : "");
		llmLog.log("seed_search", modelName, elapsedMs(startNs), "DONE", summary);
		return new SearchOutcome(query, usedFallback, List.copyOf(annotated), summary);
	}

	private static long elapsedMs(long startNs) {
		return (System.nanoTime() - startNs) / 1_000_000L;
	}
}
