package dev.you.aibuilder.scout;

import dev.you.aibuilder.compile.Facing;
import dev.you.aibuilder.scout.StructureLocator.NearbyStructure;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SiteScorerTest {
	@Test
	void prefersFlatSafePlotsRejectsLavaWaterAndVillageOverlapAndSeparatesTopN() {
		SampleGrid grid = new SampleGrid(0, 0, 40, 2);
		for (int x = -56; x <= 56; x += 2) {
			for (int z = -56; z <= 56; z += 2) {
				int height = 64;
				int fluid = 0;
				boolean lava = false;
				boolean tree = false;

				// Steep rocky ridge on the west (x < -10)
				if (x < -10) {
					height = 64 + Math.abs(x + 10);
				}
				// Lava pit around (15, 15)
				if (x >= 10 && x <= 20 && z >= 10 && z <= 20) {
					lava = true;
				}
				// Deep lake around (-20, -20)
				if (x <= -14 && z <= -14) {
					fluid = 3;
					height = 60;
				}
				// Dense forest patch around (20, -20)
				if (x >= 16 && x <= 32 && z <= -12 && z >= -30) {
					tree = true;
				}
				grid.put(new SurfaceSample(x, z, height, "minecraft:grass_block", "minecraft:plains", fluid, lava, tree));
			}
		}

		// Village at (0, -30) with half-extent 10 -> any overlapping plot must be rejected
		StructureLocator structures = new StructureLocator(
				List.of(new NearbyStructure("village", 0, -30, 10)),
				true);

		List<Plot> top = SiteScorer.findTopPlots(grid, 15, 13, 3, 3, structures);
		assertEquals(3, top.size());
		assertTrue(top.get(0).score() >= top.get(1).score());
		assertTrue(top.get(1).score() >= top.get(2).score());
		assertTrue(top.get(0).terrain() == TerrainClass.PLAINS || top.get(0).terrain() == TerrainClass.COAST);

		// Non-maximum suppression: every pair of top plots >= 12 blocks apart
		for (int i = 0; i < top.size(); i++) {
			Plot p = top.get(i);
			assertFalse(structures.overlapsVillage(p.origin().x(), p.origin().z(), p.width(), p.depth()));
			for (int j = i + 1; j < top.size(); j++) {
				Plot q = top.get(j);
				double dist = Math.hypot(
						(p.origin().x() + p.width() / 2.0) - (q.origin().x() + q.width() / 2.0),
						(p.origin().z() + p.depth() / 2.0) - (q.origin().z() + q.depth() / 2.0));
				assertTrue(dist >= SiteScorer.MIN_SEPARATION_BLOCKS, "Plots too close: " + dist);
			}
		}
	}

	@Test
	void classifiesTerrainAndFacesDownhillWhenNoStructurePresent() {
		assertEquals(TerrainClass.PLAINS, TerrainClass.classify(4, 65, false, 0.0, "minecraft:plains"));
		assertEquals(TerrainClass.GENTLE_HILL, TerrainClass.classify(10, 72, false, 0.0, "minecraft:forest"));
		assertEquals(TerrainClass.HILL, TerrainClass.classify(24, 85, false, 0.0, "minecraft:taiga"));
		assertEquals(TerrainClass.MOUNTAIN, TerrainClass.classify(15, 125, false, 0.0, "minecraft:meadow"));
		assertEquals(TerrainClass.COAST, TerrainClass.classify(5, 64, true, 0.05, "minecraft:beach"));
		assertEquals(TerrainClass.WETLAND, TerrainClass.classify(3, 63, true, 0.25, "minecraft:swamp"));

		// Downhill slopes monotonically toward SOUTH (+Z)
		SampleGrid slopeGrid = new SampleGrid(0, 0, 20, 2);
		for (int x = -36; x <= 36; x += 2) {
			for (int z = -36; z <= 36; z += 2) {
				int h = 75 - (z / 3);
				slopeGrid.put(new SurfaceSample(x, z, h, "minecraft:grass_block", "minecraft:plains", 0, false, false));
			}
		}
		List<Plot> plots = SiteScorer.findTopPlots(slopeGrid, 15, 13, 1, 3, StructureLocator.empty(false));
		assertEquals(1, plots.size());
		assertEquals(Facing.SOUTH, plots.getFirst().recommendedFacing());
	}
}
