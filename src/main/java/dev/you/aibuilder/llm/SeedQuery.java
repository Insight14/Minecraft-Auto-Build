package dev.you.aibuilder.llm;

import java.util.List;

/**
 * Structured seed-search query parsed from natural language.
 */
public record SeedQuery(String version, List<SeedNeed> needs, List<String> preferences) {
	public record SeedNeed(String type, String biome, Integer maxDistFromSpawn) {
	}
}
