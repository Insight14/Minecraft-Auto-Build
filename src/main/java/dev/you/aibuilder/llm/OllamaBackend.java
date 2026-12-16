package dev.you.aibuilder.llm;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.PlanSchema;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Local Ollama HTTP API backend using {@code java.net.http.HttpClient} and JSON-schema structured output.
 */
public final class OllamaBackend implements PlannerBackend {
	public static final String DEFAULT_URL = "http://localhost:11434";
	public static final String DEFAULT_MODEL = "qwen2.5:7b";

	public record Config(
			String baseUrl,
			String model,
			int planTimeoutSec,
			int intentTimeoutSec,
			double temperature,
			int numCtx) {
		public static Config defaults() {
			return new Config(DEFAULT_URL, DEFAULT_MODEL, 120, 20, 0.3, 8192);
		}
	}

	private static final Gson GSON = new GsonBuilder().create();
	private volatile Config config;
	private final HttpClient httpClient;

	public OllamaBackend() {
		this(Config.defaults());
	}

	public OllamaBackend(Config config) {
		this(config, HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(10))
				.build());
	}

	public OllamaBackend(Config config, HttpClient httpClient) {
		this.config = Objects.requireNonNull(config, "config");
		this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
	}

	public Config config() {
		return config;
	}

	public void updateConfig(Config newConfig) {
		this.config = Objects.requireNonNull(newConfig, "newConfig");
	}

	@Override
	public BuildPlan plan(String description, SiteContext site) throws PlannerException {
		String userContent = GSON.toJson(site);
		boolean hasVariation = site != null && site.variationHint() != null && !site.variationHint().isBlank();
		double temp = hasVariation ? Math.max(0.55, config.temperature()) : config.temperature();
		String rawJson = chat(
				Prompts.PLANNER_SYSTEM,
				userContent,
				PlanSchema.toJsonSchema(),
				config.planTimeoutSec(),
				temp);
		try {
			BuildPlan parsed = PlanSchema.fromJson(stripCodeFences(rawJson));
			if (parsed == null) {
				throw new PlannerException("Ollama returned empty BuildPlan JSON");
			}
			return parsed;
		} catch (JsonSyntaxException e) {
			throw new PlannerException("Failed to parse BuildPlan JSON from Ollama: " + e.getMessage(), e);
		}
	}

	@Override
	public BuildPlan planWithCorrection(String description, SiteContext site, String validationErrors)
			throws PlannerException {
		JsonObject correctionRequest = new JsonObject();
		correctionRequest.add("site", GSON.toJsonTree(site));
		correctionRequest.addProperty("validationErrors", validationErrors);
		correctionRequest.addProperty("instruction",
				"Your previous plan failed validation. Fix all listed errors and return valid JSON.");
		String rawJson = chat(
				Prompts.PLANNER_SYSTEM,
				GSON.toJson(correctionRequest),
				PlanSchema.toJsonSchema(),
				config.planTimeoutSec());
		try {
			BuildPlan parsed = PlanSchema.fromJson(stripCodeFences(rawJson));
			if (parsed == null) {
				throw new PlannerException("Ollama returned empty corrected BuildPlan JSON");
			}
			return parsed;
		} catch (JsonSyntaxException e) {
			throw new PlannerException("Failed to parse corrected BuildPlan JSON: " + e.getMessage(), e);
		}
	}

	@Override
	public BuildIntent inferIntent(RecentBlocks blocks) throws PlannerException {
		String rawJson = chat(
				Prompts.INTENT_SYSTEM,
				GSON.toJson(blocks),
				Prompts.intentSchema(),
				config.intentTimeoutSec());
		try {
			BuildIntent intent = GSON.fromJson(stripCodeFences(rawJson), BuildIntent.class);
			if (intent == null) {
				throw new PlannerException("Ollama returned empty BuildIntent JSON");
			}
			return intent;
		} catch (JsonSyntaxException e) {
			throw new PlannerException("Failed to parse BuildIntent JSON: " + e.getMessage(), e);
		}
	}

	@Override
	public SeedQuery parseSeedQuery(String text) throws PlannerException {
		String rawJson = chat(
				Prompts.SEEDQUERY_SYSTEM,
				text,
				Prompts.seedQuerySchema(),
				config.intentTimeoutSec());
		try {
			SeedQuery query = GSON.fromJson(stripCodeFences(rawJson), SeedQuery.class);
			if (query == null) {
				throw new PlannerException("Ollama returned empty SeedQuery JSON");
			}
			return query;
		} catch (JsonSyntaxException e) {
			throw new PlannerException("Failed to parse SeedQuery JSON: " + e.getMessage(), e);
		}
	}

	@Override
	public String explain(Object context, String instruction) throws PlannerException {
		JsonObject payload = new JsonObject();
		payload.add("context", GSON.toJsonTree(context));
		payload.addProperty("instruction", instruction);
		return chat(Prompts.EXPLAIN_SYSTEM, GSON.toJson(payload), null, config.intentTimeoutSec()).trim();
	}

	public ChatbotPlanner.ChatAction planChatbotAction(
			String message,
			boolean hasActiveAiBuild,
			String activeBuildName,
			String facing,
			List<String> nearbyTopBlocks) throws PlannerException {
		JsonObject req = new JsonObject();
		req.addProperty("userMessage", message);
		req.addProperty("hasActiveAiBuild", hasActiveAiBuild);
		req.addProperty("activeBuildName", activeBuildName == null ? "" : activeBuildName);
		req.addProperty("playerFacing", facing == null ? "south" : facing);
		req.add("nearbyBlocks", GSON.toJsonTree(nearbyTopBlocks == null ? List.of() : nearbyTopBlocks));
		String raw = chat(
				Prompts.CHATBOT_SYSTEM,
				GSON.toJson(req),
				Prompts.chatbotActionSchema(),
				config.intentTimeoutSec(),
				0.2);
		try {
			ChatbotPlanner.ChatAction parsed = GSON.fromJson(stripCodeFences(raw), ChatbotPlanner.ChatAction.class);
			if (parsed == null || parsed.action() == null) {
				throw new PlannerException("Ollama returned empty ChatAction");
			}
			return parsed;
		} catch (JsonSyntaxException e) {
			throw new PlannerException("Malformed ChatAction JSON: " + e.getMessage(), e);
		}
	}

	public BuildPlan refinePlan(BuildPlan currentPlan, String instruction) throws PlannerException {
		JsonObject req = new JsonObject();
		req.add("currentPlan", JsonParser.parseString(PlanSchema.toJson(currentPlan)));
		req.addProperty("requestedChange", instruction);
		String raw = chat(
				Prompts.CHATBOT_REFINE_SYSTEM,
				GSON.toJson(req),
				PlanSchema.toJsonSchema(),
				config.planTimeoutSec(),
				0.25);
		try {
			BuildPlan parsed = PlanSchema.fromJson(stripCodeFences(raw));
			if (parsed == null) {
				throw new PlannerException("Ollama returned empty refined BuildPlan");
			}
			return parsed;
		} catch (JsonSyntaxException e) {
			throw new PlannerException("Malformed refined BuildPlan JSON: " + e.getMessage(), e);
		}
	}

	private String chat(String systemPrompt, String userPrompt, JsonObject formatSchema, int timeoutSec)
			throws PlannerException {
		return chat(systemPrompt, userPrompt, formatSchema, timeoutSec, config.temperature());
	}

	private String chat(
			String systemPrompt,
			String userPrompt,
			JsonObject formatSchema,
			int timeoutSec,
			double temperature)
			throws PlannerException {
		Config current = this.config;
		JsonObject body = new JsonObject();
		body.addProperty("model", current.model());
		body.addProperty("stream", false);

		if (formatSchema != null) {
			body.add("format", formatSchema);
		}

		JsonObject options = new JsonObject();
		options.addProperty("temperature", temperature);
		options.addProperty("num_ctx", current.numCtx());
		body.add("options", options);

		JsonArray messages = new JsonArray();
		messages.add(message("system", systemPrompt));
		messages.add(message("user", userPrompt));
		body.add("messages", messages);

		String endpoint = current.baseUrl().replaceAll("/+$", "") + "/api/chat";
		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create(endpoint))
				.timeout(Duration.ofSeconds(Math.max(1, timeoutSec)))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body), StandardCharsets.UTF_8))
				.build();

		HttpResponse<String> response;
		try {
			response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (ConnectException e) {
			throw new PlannerException("Ollama is not running at " + config.baseUrl(), e);
		} catch (HttpTimeoutException e) {
			throw new PlannerException("Ollama timed out after " + timeoutSec + "s", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new PlannerException("Ollama request interrupted", e);
		} catch (IOException e) {
			String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
			if (msg.contains("connection refused") || msg.contains("connect")) {
				throw new PlannerException("Ollama is not running at " + config.baseUrl(), e);
			}
			throw new PlannerException("Ollama HTTP error: " + e.getMessage(), e);
		}

		if (response.statusCode() < 200 || response.statusCode() >= 300) {
			throw new PlannerException("Ollama returned HTTP " + response.statusCode() + ": " + truncate(response.body(), 200));
		}

		try {
			JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
			if (json.has("error")) {
				throw new PlannerException("Ollama error: " + json.get("error").getAsString());
			}
			JsonElement msgElem = json.get("message");
			if (msgElem == null || !msgElem.isJsonObject()) {
				throw new PlannerException("Ollama response missing 'message' object");
			}
			JsonElement contentElem = msgElem.getAsJsonObject().get("content");
			if (contentElem == null || contentElem.isJsonNull()) {
				throw new PlannerException("Ollama response missing 'message.content'");
			}
			return contentElem.getAsString();
		} catch (IllegalStateException | JsonSyntaxException e) {
			throw new PlannerException("Malformed response from Ollama: " + e.getMessage(), e);
		}
	}

	private static JsonObject message(String role, String content) {
		JsonObject m = new JsonObject();
		m.addProperty("role", role);
		m.addProperty("content", content);
		return m;
	}

	static String stripCodeFences(String text) {
		String trimmed = text.trim();
		if (trimmed.startsWith("```")) {
			int firstNl = trimmed.indexOf('\n');
			int lastFence = trimmed.lastIndexOf("```");
			if (firstNl > 0 && lastFence > firstNl) {
				return trimmed.substring(firstNl + 1, lastFence).trim();
			}
		}
		return trimmed;
	}

	private static String truncate(String s, int max) {
		if (s == null) return "";
		return s.length() <= max ? s : s.substring(0, max) + "...";
	}
}
