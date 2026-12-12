package dev.you.aibuilder.compile;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PalettesTest {
	@Test
	void mapsAllBiomeFamiliesAndStyleOverrides() {
		assertEquals("minecraft:oak_planks", Palettes.forBiome("minecraft:plains", "rustic").walls());
		assertEquals("minecraft:spruce_planks", Palettes.forBiome("minecraft:taiga", "rustic").walls());
		assertEquals("minecraft:smooth_sandstone", Palettes.forBiome("minecraft:desert", "rustic").walls());
		assertEquals("minecraft:acacia_planks", Palettes.forBiome("minecraft:savanna", "rustic").walls());
		assertEquals("minecraft:jungle_planks", Palettes.forBiome("minecraft:jungle", "rustic").walls());
		assertEquals("minecraft:stone_bricks", Palettes.forBiome("minecraft:windswept_hills", "rustic").walls());
		assertEquals("minecraft:mangrove_planks", Palettes.forBiome("minecraft:swamp", "rustic").walls());
		assertEquals("minecraft:cherry_planks", Palettes.forBiome("minecraft:cherry_grove", "rustic").walls());

		Palettes.BiomePalette modern = Palettes.forBiome("minecraft:plains", "modern");
		assertEquals("minecraft:smooth_quartz", modern.walls());
		assertEquals("minecraft:gray_concrete", modern.corners());

		assertFalse(Palettes.allKnownBlocks().isEmpty());
		assertTrue(Palettes.allKnownBlocks().contains("minecraft:deepslate_tile_stairs"));
	}
}
