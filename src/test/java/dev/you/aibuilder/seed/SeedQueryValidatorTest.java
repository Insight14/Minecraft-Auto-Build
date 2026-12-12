package dev.you.aibuilder.seed;

import dev.you.aibuilder.llm.SeedQuery;
import dev.you.aibuilder.llm.SeedQuery.SeedNeed;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeedQueryValidatorTest {
	@Test
	void validatesKnownStructuresAndBiomesAndEnforcesPinnedVersion() {
		SeedQuery raw = new SeedQuery("1.20.4", List.of(
				new SeedNeed("village", "minecraft:desert", 300),
				new SeedNeed("biome", "mountains", 500)), List.of("river"));

		SeedQuery clean = SeedQueryValidator.validateAndNormalize(raw, SeedQueryValidator.PINNED_MC_VERSION);
		assertEquals("1.21.1", clean.version());
		assertEquals("desert", clean.needs().get(0).biome());
		assertEquals("mountains", clean.needs().get(1).biome());
	}

	@Test
	void rejectsUnknownStructuresAndUnknownBiomes() {
		SeedQuery badStruct = new SeedQuery("1.21.1", List.of(new SeedNeed("space_station", null, 500)), List.of());
		assertThrows(IllegalArgumentException.class,
				() -> SeedQueryValidator.validateAndNormalize(badStruct, "1.21.1"));

		SeedQuery badBiome = new SeedQuery("1.21.1", List.of(new SeedNeed("biome", "candy_land", 500)), List.of());
		assertThrows(IllegalArgumentException.class,
				() -> SeedQueryValidator.validateAndNormalize(badBiome, "1.21.1"));
	}

	@Test
	void fallbackParserExtractsNeedsAndDistanceFromNaturalLanguage() {
		SeedQuery q = SeedQueryValidator.parseFallback(
				"desert village near mountains within 450 blocks of spawn", "1.21.1");
		assertEquals("1.21.1", q.version());
		assertTrue(q.needs().stream().anyMatch(n -> "village".equals(n.type()) && "desert".equals(n.biome())));
		assertTrue(q.needs().stream().anyMatch(n -> "biome".equals(n.type()) && "mountains".equals(n.biome())));
	}
}
