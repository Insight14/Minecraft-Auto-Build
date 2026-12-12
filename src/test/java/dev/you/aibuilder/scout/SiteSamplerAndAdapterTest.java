package dev.you.aibuilder.scout;

import dev.you.aibuilder.compile.Blueprint;
import dev.you.aibuilder.compile.Facing;
import dev.you.aibuilder.compile.PlanCompiler;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.TemplateLibrary;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SiteSamplerAndAdapterTest {
	@Test
	void scansInSlicesAndInvalidatesChunkCache() {
		SiteSampler sampler = new SiteSampler(17, -29, 48, 3);
		int slices = 0;
		while (!sampler.isDone()) {
			sampler.scanSlice(
					(x, z) -> new SurfaceSample(x, z, 64, "minecraft:grass_block", "minecraft:plains", 0, false, false),
					60);
			slices++;
		}
		assertTrue(slices > 1);
		assertTrue(sampler.grid().size() > 0);
		assertFalse(SiteScorer.findTopPlots(sampler.grid(), 15, 13, 3, 3, StructureLocator.empty(false)).isEmpty());

		sampler.grid().invalidateChunk(20 >> 4, -23 >> 4);
		assertNull(sampler.grid().getNearest(20, -23));
	}

	@Test
	void adaptsWetlandAndSteepPlotsToStiltsAndCompiles() {
		BuildPlan cottage = TemplateLibrary.get("cottage").orElseThrow();
		Plot wetlandPlot = new Plot(
				"plot-1", 1, new BlockCoord(0, 62, 0), 15, 13, 72,
				TerrainClass.WETLAND, "minecraft:swamp", Facing.SOUTH,
				true, 4, 2, new int[15 * 13], "stilt house", "wetland");

		BuildPlan adapted = TerrainAdapter.adaptPlan(cottage, wetlandPlot);
		assertTrue(adapted.foundation().stilts());
		assertEquals("oak_log", adapted.foundation().block());
		assertTrue(adapted.foundation().depth() >= 4);

		Blueprint bp = PlanCompiler.compile(adapted, wetlandPlot.biomeId(), wetlandPlot.relativeHeights());
		assertTrue(bp.totalBlocks() > 0);
		assertFalse(bp.steps().isEmpty());
	}
}
