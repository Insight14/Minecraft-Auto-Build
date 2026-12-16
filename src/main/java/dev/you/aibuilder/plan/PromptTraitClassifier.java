package dev.you.aibuilder.plan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Lightweight multi-label nearest-centroid / decision-tree trait classifier over Minecraft
 * architectural keyword clusters (treehouse, modern, cabin, hillside, wraparound, spiral, nature, etc.).
 * Groups free-form user phrasing into structured traits while handling basic negations ("no pool").
 */
public final class PromptTraitClassifier {
	public record TraitProfile(
			String primaryArchetype,
			String sizeTier,
			boolean nature,
			boolean cozy,
			boolean hillside,
			boolean spiral,
			boolean ladder,
			boolean wraparound,
			boolean pool,
			boolean glassBalcony,
			List<String> matchedClusters,
			Map<String, Double> clusterScores) {

		public String toPromptSummary() {
			List<String> tags = new ArrayList<>();
			tags.add("archetype=" + primaryArchetype);
			tags.add("size=" + sizeTier);
			if (nature) tags.add("nature");
			if (cozy) tags.add("cozy");
			if (hillside) tags.add("hillside");
			if (spiral) tags.add("spiral");
			if (ladder) tags.add("ladder");
			if (wraparound) tags.add("wraparound_porch");
			if (pool) tags.add("pool");
			if (glassBalcony) tags.add("glass_balcony");
			return String.join(", ", tags);
		}
	}

	private record ClusterDef(String name, Map<String, Double> weightedTerms) {
	}

	private static final List<ClusterDef> ARCHETYPE_CLUSTERS = List.of(
			new ClusterDef("treehouse", Map.ofEntries(
					Map.entry("treehouse", 3.0),
					Map.entry("tree", 2.4),
					Map.entry("canopy", 2.2),
					Map.entry("branch", 1.8),
					Map.entry("branches", 1.8),
					Map.entry("leaf", 1.7),
					Map.entry("leaves", 1.7),
					Map.entry("stem", 1.5),
					Map.entry("trunk", 1.8),
					Map.entry("azalea", 1.6),
					Map.entry("blossom", 1.4),
					Map.entry("hanging", 1.2))),
			new ClusterDef("modern", Map.ofEntries(
					Map.entry("modern", 3.0),
					Map.entry("contemporary", 2.5),
					Map.entry("minimalist", 2.4),
					Map.entry("villa", 2.3),
					Map.entry("quartz", 2.0),
					Map.entry("concrete", 2.0),
					Map.entry("sleek", 1.8),
					Map.entry("cantilever", 2.0),
					Map.entry("pool", 1.5),
					Map.entry("terrace", 1.3),
					Map.entry("glass", 1.2))),
			new ClusterDef("cabin", Map.ofEntries(
					Map.entry("cabin", 3.0),
					Map.entry("lodge", 2.5),
					Map.entry("chalet", 2.4),
					Map.entry("log", 1.8),
					Map.entry("timber", 1.7),
					Map.entry("hillside", 1.6),
					Map.entry("mountain", 1.3),
					Map.entry("cozy", 1.4),
					Map.entry("chimney", 1.3),
					Map.entry("wood", 1.2),
					Map.entry("spruce", 1.4))),
			new ClusterDef("house", Map.ofEntries(
					Map.entry("house", 1.8),
					Map.entry("cottage", 2.2),
					Map.entry("home", 1.8),
					Map.entry("manor", 2.2),
					Map.entry("farmhouse", 2.4),
					Map.entry("longhouse", 2.4),
					Map.entry("watchtower", 2.5),
					Map.entry("tower", 2.3),
					Map.entry("medieval", 2.0),
					Map.entry("rustic", 1.6))));

	private static final Set<String> NATURE_TERMS = Set.of(
			"nature", "natural", "leaf", "leaves", "flower", "flowers", "azalea", "blossom",
			"vine", "vines", "moss", "mossy", "garden", "greenery", "woodland", "forest");
	private static final Set<String> COZY_TERMS = Set.of(
			"cozy", "cosy", "warm", "snug", "cottage", "hearth", "lantern", "chimney", "fireplace");
	private static final Set<String> HILLSIDE_TERMS = Set.of(
			"hill", "hillside", "slope", "sloped", "mountain", "cliff", "stilt", "stilts", "piling", "elevated");
	private static final Set<String> SPIRAL_TERMS = Set.of("spiral", "winding", "helical");
	private static final Set<String> LADDER_TERMS = Set.of("ladder", "stem", "climb");
	private static final Set<String> WRAP_TERMS = Set.of("wraparound", "wrap", "porch", "deck", "veranda", "balconies");
	private static final Set<String> SMALL_TERMS = Set.of("small", "tiny", "compact", "mini", "starter", "little");
	private static final Set<String> LARGE_TERMS = Set.of("large", "big", "huge", "grand", "mansion", "estate", "spacious");

	private PromptTraitClassifier() {
	}

	public static TraitProfile classify(String prompt) {
		List<String> tokens = tokenize(prompt);
		Set<String> positive = new LinkedHashSet<>();
		Set<String> negated = new LinkedHashSet<>();

		for (int i = 0; i < tokens.size(); i++) {
			String tok = tokens.get(i);
			boolean negBefore = (i > 0 && isNegator(tokens.get(i - 1)))
					|| (i > 1 && isNegator(tokens.get(i - 2)));
			if (negBefore) {
				negated.add(tok);
			} else {
				positive.add(tok);
			}
		}

		// Multi-cluster weighted score (Nearest-Centroid / linear classifier behavior)
		Map<String, Double> scores = new LinkedHashMap<>();
		String bestArchetype = "house";
		double bestScore = 0.0;
		for (ClusterDef cluster : ARCHETYPE_CLUSTERS) {
			double sum = 0.0;
			for (String tok : positive) {
				sum += cluster.weightedTerms().getOrDefault(tok, 0.0);
			}
			for (String neg : negated) {
				sum -= cluster.weightedTerms().getOrDefault(neg, 0.0) * 1.5;
			}
			// Normalize smoothly and record
			double normalized = Math.max(0.0, sum);
			scores.put(cluster.name(), normalized);
			if (normalized > bestScore) {
				bestScore = normalized;
				bestArchetype = cluster.name();
			}
		}

		// Decision-tree attribute extraction with negation guard
		boolean nature = hasAny(positive, NATURE_TERMS) && !negated.contains("nature");
		boolean cozy = hasAny(positive, COZY_TERMS);
		boolean hillside = hasAny(positive, HILLSIDE_TERMS);
		boolean spiral = hasAny(positive, SPIRAL_TERMS) && !negated.contains("spiral");
		boolean ladder = hasAny(positive, LADDER_TERMS) && !negated.contains("ladder");
		boolean wraparound = hasAny(positive, WRAP_TERMS) && !negated.contains("porch");
		boolean pool = positive.contains("pool") && !negated.contains("pool");
		boolean glassBalcony = positive.contains("balcony") || positive.contains("balconies")
				|| (positive.contains("glass") && !negated.contains("glass"));

		String sizeTier = hasAny(positive, LARGE_TERMS) ? "large"
				: (hasAny(positive, SMALL_TERMS) ? "small" : "medium");

		List<String> matched = new ArrayList<>();
		scores.forEach((k, v) -> {
			if (v > 0.0) {
				matched.add(k);
			}
		});
		if (matched.isEmpty()) {
			matched.add(bestArchetype);
		}

		return new TraitProfile(
				bestArchetype,
				sizeTier,
				nature,
				cozy,
				hillside,
				spiral,
				ladder,
				wraparound,
				pool,
				glassBalcony,
				List.copyOf(matched),
				Map.copyOf(scores));
	}

	private static boolean isNegator(String token) {
		return "no".equals(token) || "without".equals(token) || "not".equals(token) || "exclude".equals(token);
	}

	private static boolean hasAny(Set<String> tokens, Set<String> dict) {
		for (String t : tokens) {
			if (dict.contains(t)) {
				return true;
			}
		}
		return false;
	}

	private static List<String> tokenize(String raw) {
		if (raw == null || raw.isBlank()) {
			return List.of();
		}
		String clean = raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s-]", " ").replace('-', ' ');
		String[] parts = clean.trim().split("\\s+");
		List<String> out = new ArrayList<>(parts.length);
		for (String p : parts) {
			if (!p.isBlank()) {
				out.add(p);
			}
		}
		return out;
	}
}
