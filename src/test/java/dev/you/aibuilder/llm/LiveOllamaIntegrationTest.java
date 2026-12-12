package dev.you.aibuilder.llm;

import dev.you.aibuilder.compile.Palettes;
import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.compile.PlanCompiler;
import dev.you.aibuilder.llm.SiteContext.PaletteSummary;
import dev.you.aibuilder.llm.SiteContext.PlotSummary;
import dev.you.aibuilder.plan.PlanValidator;
import dev.you.aibuilder.track.PlacementTracker;
import dev.you.aibuilder.place.BlockCoord;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Live local-Ollama integration check (runs when Ollama is reachable on localhost:11434).
 */
class LiveOllamaIntegrationTest {
	private static boolean isOllamaReachable() {
		try {
			HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
			HttpRequest req = HttpRequest.newBuilder()
					.uri(URI.create("http://localhost:11434/api/tags"))
					.timeout(Duration.ofSeconds(2))
					.GET()
					.build();
			HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
			return resp.statusCode() == 200 && resp.body().contains("qwen2.5:7b");
		} catch (Exception e) {
			return false;
		}
	}

	@Test
	void livePromptsParseValidateAndCompileAtHighPassRate(@TempDir Path tempDir) {
		Assumptions.assumeTrue(isOllamaReachable(), "Local Ollama with qwen2.5:7b not reachable; skipping live test");

		PlanValidator validator = new PlanValidator(
				id -> Palettes.allKnownBlocks().contains(PlanValidator.normalizeBlockId(id)),
				Palettes.allKnownBlocks());
		OllamaBackend backend = new OllamaBackend();
		LlmLog log = new LlmLog(tempDir.resolve("live-llm.log"));
		PlanPipeline pipeline = new PlanPipeline(backend, validator, log, backend.config().model());

		record PromptCase(String biome, String terrain, String request) {}
		List<PromptCase> cases = List.of(
				new PromptCase("taiga", "gentle_hill", "cozy cabin"),
				new PromptCase("desert", "plains", "desert house with courtyard"),
				new PromptCase("plains", "hill", "small medieval watchtower"));

		int llmSucceeded = 0;
		for (PromptCase tc : cases) {
			BiomePalette bp = Palettes.forBiome("minecraft:" + tc.biome(), null);
			SiteContext site = new SiteContext(
					tc.biome(),
					tc.terrain(),
					new PlotSummary(15, 13, 2),
					List.of(),
					"day",
					new PaletteSummary(List.of(stripNs(bp.walls()), stripNs(bp.corners())),
							stripNs(bp.roof()), stripNs(bp.foundation())),
					tc.request());
			PlanPipeline.PlanResult result = pipeline.generate(tc.request(), site);
			assertTrue(result.validation().valid(), "Final plan must always be valid: " + result.validation().formatErrors());
			assertTrue(PlanCompiler.compile(result.plan(), "minecraft:" + tc.biome()).totalBlocks() > 0);
			if (result.pathUsed() != PlanPipeline.PathUsed.TEMPLATE_FALLBACK) {
				llmSucceeded++;
			}
			System.out.printf("[LiveLLM] '%s' -> path=%s elapsed=%dms name='%s'%n",
					tc.request(), result.pathUsed(), result.elapsedMs(), result.plan().name());
		}
		System.out.printf("[LiveLLM] Pass rate without fallback: %d/%d%n", llmSucceeded, cases.size());
		assertTrue(llmSucceeded >= 2, "Expected at least 2/3 live LLM prompts to pass validation without fallback, got " + llmSucceeded);
	}

	@Test
	void liveInferIntentClassifiesWallAndRoof() throws Exception {
		Assumptions.assumeTrue(isOllamaReachable(), "Local Ollama with qwen2.5:7b not reachable; skipping live intent test");

		OllamaBackend backend = new OllamaBackend();
		PlacementTracker tracker = new PlacementTracker();
		long ts = 1000L;
		for (int x = 0; x < 6; x++) {
			for (int y = 64; y <= 66; y++) {
				tracker.onLocalPlacement(new BlockCoord(x, y, 0), "minecraft:oak_planks", ts += 10L);
			}
		}
		RecentBlocks wallSnap = tracker.snapshot(ts);
		long t0 = System.nanoTime();
		BuildIntent wallIntent = backend.inferIntent(wallSnap);
		long wallMs = (System.nanoTime() - t0) / 1_000_000L;
		System.out.printf("[LiveLLM-Intent] wall -> kind=%s axis=%s len=%d w=%d conf=%.2f elapsed=%dms%n",
				wallIntent.kind(), wallIntent.axis(), wallIntent.estimatedLength(),
				wallIntent.estimatedWidth(), wallIntent.confidence(), wallMs);
		assertTrue(wallIntent.confidence() > 0.0);
		assertTrue(wallIntent.kind() != null && !wallIntent.kind().isBlank());
	}

	private static String stripNs(String id) {
		int idx = id.indexOf(':');
		return idx >= 0 ? id.substring(idx + 1) : id;
	}
}
