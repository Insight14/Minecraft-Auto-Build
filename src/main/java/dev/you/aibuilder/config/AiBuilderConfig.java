package dev.you.aibuilder.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import dev.you.aibuilder.llm.OllamaBackend;
import dev.you.aibuilder.plan.BuildVariation;
import dev.you.aibuilder.plan.PlanValidator;
import dev.you.aibuilder.scout.SiteSampler;
import dev.you.aibuilder.scout.SiteScorer.Weights;
import dev.you.aibuilder.seed.SeedSearch;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Runtime configuration loaded from {@code config/aibuilder.json} with safe defaults and hot reload.
 */
public record AiBuilderConfig(
		OllamaConfig ollama,
		BuildConfig build,
		ScoutConfig scout,
		AutocompleteConfig autocomplete,
		SeedConfig seed,
		RenderConfig render) {

	public static final Path DEFAULT_PATH = Path.of("config", "aibuilder.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

	public record OllamaConfig(
			String url,
			String model,
			int planTimeoutSec,
			int intentTimeoutSec,
			double temperature,
			int numCtx) {
		public static OllamaConfig defaults() {
			return new OllamaConfig(
					OllamaBackend.DEFAULT_URL,
					OllamaBackend.DEFAULT_MODEL,
					120,
					20,
					0.3,
					8192);
		}
	}

	public record BuildConfig(
			int blocksPerTick,
			int maxBlocksPerPlan,
			int levelLimit,
			double minUniquenessRatio) {
		public static BuildConfig defaults() {
			return new BuildConfig(40, PlanValidator.DEFAULT_MAX_BLOCKS, 3, BuildVariation.DEFAULT_MIN_UNIQUENESS_RATIO);
		}
	}

	public record WeightsConfig(
			double reliefPenalty,
			double variancePenalty,
			double waterPenalty,
			double treesPenalty,
			double steepPenalty,
			double villageBonus,
			double portalBonus,
			double waterNearbyBonus,
			double viewBonus) {
		public static WeightsConfig defaults() {
			Weights w = Weights.defaults();
			return new WeightsConfig(
					w.relief(),
					w.variance(),
					w.water(),
					w.trees(),
					w.steep(),
					w.villageBonus(),
					w.portalBonus(),
					w.waterNearbyBonus(),
					w.viewBonus());
		}

		public Weights toScoreWeights() {
			return new Weights(
					reliefPenalty,
					variancePenalty,
					waterPenalty,
					treesPenalty,
					steepPenalty,
					villageBonus,
					portalBonus,
					waterNearbyBonus,
					viewBonus);
		}
	}

	public record ScoutConfig(
			int defaultRadius,
			int maxRadius,
			int plotWidth,
			int plotDepth,
			WeightsConfig weights) {
		public static ScoutConfig defaults() {
			return new ScoutConfig(SiteSampler.DEFAULT_RADIUS, SiteSampler.MAX_RADIUS, 15, 13, WeightsConfig.defaults());
		}
	}

	public record AutocompleteCapsConfig(int column, int row, int layer, int section) {
		public static AutocompleteCapsConfig defaults() {
			return new AutocompleteCapsConfig(16, 24, 64, 160);
		}
	}

	public record AutocompleteConfig(
			boolean enabled,
			double minConfidence,
			int debounceMs,
			int idleIntentMs,
			AutocompleteCapsConfig caps) {
		public static AutocompleteConfig defaults() {
			return new AutocompleteConfig(true, 0.6, 80, 1000, AutocompleteCapsConfig.defaults());
		}
	}

	public record SeedConfig(
			Long worldSeed,
			String cliPath,
			long searchCount) {
		public static SeedConfig defaults() {
			return new SeedConfig(null, SeedSearch.DEFAULT_CLI_RELATIVE, 2_000_000L);
		}
	}

	public record RenderConfig(
			float ghostAlpha,
			int maxDistance) {
		public static RenderConfig defaults() {
			return new RenderConfig(0.42F, 64);
		}
	}

	public static AiBuilderConfig defaults() {
		return new AiBuilderConfig(
				OllamaConfig.defaults(),
				BuildConfig.defaults(),
				ScoutConfig.defaults(),
				AutocompleteConfig.defaults(),
				SeedConfig.defaults(),
				RenderConfig.defaults());
	}

	public static AiBuilderConfig loadOrCreate(Path path) throws IOException {
		Path target = path == null ? DEFAULT_PATH : path;
		if (!Files.exists(target)) {
			AiBuilderConfig def = defaults();
			Path parent = target.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Files.writeString(target, GSON.toJson(def) + "\n", StandardCharsets.UTF_8);
			return def;
		}
		String raw = Files.readString(target, StandardCharsets.UTF_8);
		try {
			AiBuilderConfig parsed = GSON.fromJson(raw, AiBuilderConfig.class);
			return (parsed == null ? defaults() : parsed).normalized();
		} catch (JsonSyntaxException e) {
			throw new IllegalArgumentException("Invalid JSON in " + target + ": " + e.getMessage(), e);
		}
	}

	public OllamaBackend.Config toOllamaConfig() {
		return new OllamaBackend.Config(
				ollama.url(),
				ollama.model(),
				ollama.planTimeoutSec(),
				ollama.intentTimeoutSec(),
				ollama.temperature(),
				ollama.numCtx());
	}

	public AiBuilderConfig normalized() {
		OllamaConfig ol = ollama == null ? OllamaConfig.defaults() : ollama;
		ol = new OllamaConfig(
				nonBlank(ol.url(), OllamaBackend.DEFAULT_URL),
				nonBlank(ol.model(), OllamaBackend.DEFAULT_MODEL),
				clamp(ol.planTimeoutSec(), 5, 600),
				clamp(ol.intentTimeoutSec(), 3, 120),
				clamp(ol.temperature(), 0.0, 1.5),
				clamp(ol.numCtx(), 1024, 32768));

		BuildConfig b = build == null ? BuildConfig.defaults() : build;
		b = new BuildConfig(
				clamp(b.blocksPerTick(), 1, 2000),
				clamp(b.maxBlocksPerPlan(), 100, 50000),
				clamp(b.levelLimit(), 0, 16),
				clamp(b.minUniquenessRatio(), 0.0, 0.50));

		ScoutConfig sc = scout == null ? ScoutConfig.defaults() : scout;
		int maxR = clamp(sc.maxRadius(), 24, SiteSampler.MAX_RADIUS);
		int defR = clamp(sc.defaultRadius(), 24, maxR);
		WeightsConfig w = sc.weights() == null ? WeightsConfig.defaults() : sc.weights();
		sc = new ScoutConfig(
				defR,
				maxR,
				clamp(sc.plotWidth(), 5, 31),
				clamp(sc.plotDepth(), 5, 31),
				w);

		AutocompleteConfig ac = autocomplete == null ? AutocompleteConfig.defaults() : autocomplete;
		AutocompleteCapsConfig caps = ac.caps() == null ? AutocompleteCapsConfig.defaults() : ac.caps();
		caps = new AutocompleteCapsConfig(
				clamp(caps.column(), 1, 64),
				clamp(caps.row(), 1, 64),
				clamp(caps.layer(), 1, 256),
				clamp(caps.section(), 1, 512));
		ac = new AutocompleteConfig(
				ac.enabled(),
				clamp(ac.minConfidence(), 0.1, 0.99),
				clamp(ac.debounceMs(), 0, 1000),
				clamp(ac.idleIntentMs(), 200, 10000),
				caps);

		SeedConfig sd = seed == null ? SeedConfig.defaults() : seed;
		sd = new SeedConfig(
				sd.worldSeed(),
				nonBlank(sd.cliPath(), SeedSearch.DEFAULT_CLI_RELATIVE),
				Math.max(1000L, Math.min(20_000_000L, sd.searchCount() <= 0 ? 2_000_000L : sd.searchCount())));

		RenderConfig rd = render == null ? RenderConfig.defaults() : render;
		float alpha = (float) clamp(rd.ghostAlpha() <= 0.0f ? 0.42 : rd.ghostAlpha(), 0.10, 0.95);
		rd = new RenderConfig(alpha, clamp(rd.maxDistance(), 16, 256));

		return new AiBuilderConfig(ol, b, sc, ac, sd, rd);
	}

	private static String nonBlank(String v, String fallback) {
		return (v == null || v.isBlank()) ? fallback : v.trim();
	}

	private static int clamp(int v, int min, int max) {
		return Math.max(min, Math.min(max, v));
	}

	private static double clamp(double v, double min, double max) {
		if (Double.isNaN(v)) {
			return min;
		}
		return Math.max(min, Math.min(max, v));
	}
}
