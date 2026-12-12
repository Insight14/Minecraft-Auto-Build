package dev.you.aibuilder.llm;

import com.sun.net.httpserver.HttpServer;
import dev.you.aibuilder.compile.Palettes;
import dev.you.aibuilder.llm.PlanPipeline.PathUsed;
import dev.you.aibuilder.llm.PlanPipeline.PlanResult;
import dev.you.aibuilder.llm.SiteContext.PaletteSummary;
import dev.you.aibuilder.llm.SiteContext.PlotSummary;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.Floor;
import dev.you.aibuilder.plan.Footprint;
import dev.you.aibuilder.plan.Foundation;
import dev.you.aibuilder.plan.Opening;
import dev.you.aibuilder.plan.PlanSchema;
import dev.you.aibuilder.plan.PlanValidator;
import dev.you.aibuilder.plan.Roof;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanPipelineTest {
	private final PlanValidator validator = new PlanValidator(
			id -> Palettes.allKnownBlocks().contains(PlanValidator.normalizeBlockId(id)),
			Palettes.allKnownBlocks());

	private static SiteContext sampleSite() {
		return new SiteContext(
				"taiga",
				"gentle_hill",
				new PlotSummary(13, 11, 2),
				List.of("river:30m S"),
				"day",
				new PaletteSummary(List.of("spruce_planks", "stripped_spruce_log"), "spruce_stairs", "cobblestone"),
				"cozy cabin");
	}

	private static BuildPlan validPlan() {
		return new BuildPlan(
				"Mock Cabin",
				"rustic",
				new Footprint(11, 9),
				new Foundation("cobblestone", 1, false),
				List.of(new Floor(4, "spruce_planks", "stripped_spruce_log", "spruce_planks")),
				new Roof("gable", "spruce_stairs", 1, "x"),
				List.of(new Opening("door", "south", 1), new Opening("window", "north", 2)),
				List.of("bed", "crafting_table", "furnace"));
	}

	private static BuildPlan invalidPlan() {
		return new BuildPlan(
				"Broken Cabin",
				"rustic",
				new Footprint(3, 3),
				new Foundation("cobblestone", 1, false),
				List.of(new Floor(4, "spruce_stairs", "stripped_spruce_log", "spruce_planks")),
				new Roof("gable", "spruce_stairs", 1, "z"),
				List.of(new Opening("window", "north", 5)),
				List.of("diamond_throne"));
	}

	@Test
	void retriesOnceWithErrorsThenSucceeds(@TempDir Path tempDir) {
		Path logFile = tempDir.resolve("aibuilder.log");
		LlmLog log = new LlmLog(logFile);
		AtomicReference<String> seenErrors = new AtomicReference<>();

		PlannerBackend backend = new PlannerBackend() {
			@Override
			public BuildPlan plan(String description, SiteContext site) {
				return invalidPlan();
			}

			@Override
			public BuildPlan planWithCorrection(String description, SiteContext site, String validationErrors) {
				seenErrors.set(validationErrors);
				return validPlan();
			}

			@Override
			public BuildIntent inferIntent(RecentBlocks blocks) {
				throw new UnsupportedOperationException();
			}

			@Override
			public SeedQuery parseSeedQuery(String text) {
				throw new UnsupportedOperationException();
			}

			@Override
			public String explain(Object context, String instruction) {
				return "";
			}
		};

		PlanPipeline pipeline = new PlanPipeline(backend, validator, log, "mock-model");
		PlanResult res = pipeline.generate("cozy cabin", sampleSite());

		assertEquals(PathUsed.LLM_RETRY, res.pathUsed());
		assertTrue(res.validation().valid());
		assertTrue(seenErrors.get().contains("footprint.width"));
		assertTrue(Files.exists(logFile));
	}

	@Test
	void fallsBackGracefullyWhenBackendThrowsOrDoubleFails(@TempDir Path tempDir) {
		LlmLog log = new LlmLog(tempDir.resolve("aibuilder.log"));
		PlannerBackend downBackend = new PlannerBackend() {
			@Override
			public BuildPlan plan(String description, SiteContext site) throws PlannerException {
				throw new PlannerException("Ollama is not running at http://localhost:11434");
			}

			@Override
			public BuildIntent inferIntent(RecentBlocks blocks) {
				throw new UnsupportedOperationException();
			}

			@Override
			public SeedQuery parseSeedQuery(String text) {
				throw new UnsupportedOperationException();
			}

			@Override
			public String explain(Object context, String instruction) {
				return "";
			}
		};

		PlanPipeline pipeline = new PlanPipeline(downBackend, validator, log, "qwen2.5:7b");
		PlanResult res = pipeline.generate("cozy cabin", sampleSite());

		assertEquals(PathUsed.TEMPLATE_FALLBACK, res.pathUsed());
		assertTrue(res.validation().valid());
		assertTrue(res.summaryMessage().contains("Ollama is not running"));
	}

	@Test
	void ollamaBackendParsesHttpResponseAndHandlesRefusedConnection() throws IOException, PlannerException {
		BuildPlan expected = validPlan();
		String planJson = PlanSchema.toJson(expected);
		String ollamaBody = "{\"model\":\"qwen2.5:7b\",\"done\":true,\"message\":{\"role\":\"assistant\",\"content\":"
				+ new com.google.gson.Gson().toJson(planJson) + "}}";

		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		AtomicReference<String> requestBody = new AtomicReference<>();
		server.createContext("/api/chat", exchange -> {
			byte[] reqBytes = exchange.getRequestBody().readAllBytes();
			requestBody.set(new String(reqBytes, StandardCharsets.UTF_8));
			byte[] respBytes = ollamaBody.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, respBytes.length);
			try (OutputStream os = exchange.getResponseBody()) {
				os.write(respBytes);
			}
		});
		server.start();
		try {
			int port = server.getAddress().getPort();
			OllamaBackend backend = new OllamaBackend(
					new OllamaBackend.Config("http://127.0.0.1:" + port, "qwen2.5:7b", 10, 10, 0.3, 4096));
			BuildPlan actual = backend.plan("cozy cabin", sampleSite());
			assertEquals(expected, actual);
			assertTrue(requestBody.get().contains("\"stream\":false"));
			assertTrue(requestBody.get().contains("\"format\""));
		} finally {
			server.stop(0);
		}

		// Closed port should produce friendly "Ollama is not running" message
		int closedPort;
		try (var ss = new java.net.ServerSocket(0)) {
			closedPort = ss.getLocalPort();
		}
		OllamaBackend closedBackend = new OllamaBackend(
				new OllamaBackend.Config("http://127.0.0.1:" + closedPort, "qwen2.5:7b", 5, 5, 0.3, 4096));
		PlannerException ex = assertThrows(PlannerException.class, () -> closedBackend.plan("cabin", sampleSite()));
		assertTrue(ex.getMessage().contains("Ollama is not running"));
	}
}
