package dev.you.aibuilder.seed;

import dev.you.aibuilder.llm.BuildIntent;
import dev.you.aibuilder.llm.LlmLog;
import dev.you.aibuilder.llm.PlannerBackend;
import dev.you.aibuilder.llm.PlannerException;
import dev.you.aibuilder.llm.RecentBlocks;
import dev.you.aibuilder.llm.SeedQuery;
import dev.you.aibuilder.llm.SeedQuery.SeedNeed;
import dev.you.aibuilder.llm.SiteContext;
import dev.you.aibuilder.plan.BuildPlan;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeedSearchTest {
	@Test
	void cubiomesCliFindsDesertVillageNearMountainsAndRejectsUnsupportedVersion(@TempDir Path tempDir)
			throws IOException, InterruptedException {
		Path cli = SeedSearch.resolveDefaultCliPath();
		Assumptions.assumeTrue(Files.isExecutable(cli), "cubiomes-cli not built at " + cli);

		SeedSearch search = new SeedSearch(cli);
		SeedQuery query = new SeedQuery("1.21.1", List.of(
				new SeedNeed("village", "desert", 350),
				new SeedNeed("biome", "mountains", 500)), List.of());

		List<SeedResult> streamed = new ArrayList<>();
		List<SeedResult> results = search.search(query, 1L, 25_000L, 4, 3, streamed::add);

		assertFalse(results.isEmpty(), "Expected matching 1.21.1 seeds");
		assertEquals(results.size(), streamed.size());
		SeedResult top = results.getFirst();
		assertEquals("1.21.1", top.mcVersion());
		assertEquals(2, top.hits().size());
		assertTrue(top.score() > 0.35);

		// Unsupported version fails softly with error message
		SeedQuery badVer = new SeedQuery("99.9", query.needs(), List.of());
		IOException ex = assertThrows(IOException.class, () -> search.search(badVer, 1L, 10L, 1, 1, null));
		assertTrue(ex.getMessage().contains("Unsupported"));

		// Pipeline integration with stub LLM falling back to keyword parser & writing pitch
		PlannerBackend stubBackend = new PlannerBackend() {
			@Override
			public BuildPlan plan(String description, SiteContext site) {
				throw new UnsupportedOperationException();
			}

			@Override
			public BuildIntent inferIntent(RecentBlocks blocks) {
				throw new UnsupportedOperationException();
			}

			@Override
			public SeedQuery parseSeedQuery(String text) throws PlannerException {
				throw new PlannerException("stub offline");
			}

			@Override
			public String explain(Object context, String instruction) {
				return "Great desert mountain starter seed.";
			}
		};
		SeedSearchPipeline pipeline = new SeedSearchPipeline(
				stubBackend, new SeedSearch(cli), new LlmLog(tempDir.resolve("seed.log")), "stub");
		SeedSearchPipeline.SearchOutcome outcome = pipeline.run(
				"desert village near mountains within 500 blocks", 1L, 25_000L, 4, 2, null);
		assertTrue(outcome.usedFallbackParser());
		assertFalse(outcome.topResults().isEmpty());
		assertEquals("Great desert mountain starter seed.", outcome.topResults().getFirst().pitch());
	}
}
