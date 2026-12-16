package dev.you.aibuilder.plan;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Loads hand-authored fallback house templates from {@code /templates/*.json}.
 */
public final class TemplateLibrary {
	public static final List<String> TEMPLATE_NAMES = List.of(
			"cottage", "cabin", "farmhouse", "longhouse", "watchtower",
			"desert_house", "stilt_house", "treehouse", "modern_villa");

	private static final Map<String, BuildPlan> TEMPLATES = loadAll();

	private TemplateLibrary() {
	}

	public static Optional<BuildPlan> get(String name) {
		if (name == null || name.isBlank()) {
			return Optional.empty();
		}
		return Optional.ofNullable(TEMPLATES.get(name.toLowerCase(Locale.ROOT)));
	}

	public static Map<String, BuildPlan> all() {
		return TEMPLATES;
	}

	private static Map<String, BuildPlan> loadAll() {
		Map<String, BuildPlan> loaded = new LinkedHashMap<>();
		for (String name : TEMPLATE_NAMES) {
			String resourcePath = "/templates/" + name + ".json";
			try (InputStream in = TemplateLibrary.class.getResourceAsStream(resourcePath)) {
				if (in == null) {
					continue;
				}
				try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
					StringBuilder sb = new StringBuilder();
					char[] buf = new char[1024];
					int n;
					while ((n = reader.read(buf)) >= 0) {
						sb.append(buf, 0, n);
					}
					BuildPlan plan = PlanSchema.fromJson(sb.toString());
					loaded.put(name, plan);
				}
			} catch (IOException e) {
				throw new IllegalStateException("Failed to load template " + resourcePath, e);
			}
		}
		return Map.copyOf(loaded);
	}
}
