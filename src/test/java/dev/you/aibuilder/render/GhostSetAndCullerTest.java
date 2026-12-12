package dev.you.aibuilder.render;

import dev.you.aibuilder.place.BlockCoord;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GhostSetAndCullerTest {
	@Test
	void computesBoundsAndPartitionsSpatialBuckets() {
		GhostEntry a = new GhostEntry(new BlockCoord(1, 64, 1), "minecraft:oak_planks", GhostOwner.PREVIEW, 0.42F);
		GhostEntry b = new GhostEntry(new BlockCoord(20, 66, 20), "minecraft:cobblestone", GhostOwner.PREVIEW, 0.42F);

		GhostSet set = GhostSet.of(List.of(a, b), GhostTint.GREEN);
		assertFalse(set.isEmpty());
		assertEquals(2, set.size());
		assertEquals(new GhostBounds(1, 64, 1, 20, 66, 20), set.outlineBounds());

		List<GhostCuller.BucketData> buckets = GhostCuller.partition(set);
		assertEquals(2, buckets.size());

		// Inside bucket bounds has zero distance
		assertEquals(0.0, GhostCuller.distanceSquaredToBounds(1.5, 64.5, 1.5, buckets.getFirst().bounds()));
		// Far camera (> 64 blocks) exceeds 64^2
		double farDistSq = GhostCuller.distanceSquaredToBounds(200.0, 64.0, 200.0, buckets.getFirst().bounds());
		assertTrue(farDistSq > 64.0 * 64.0);
	}

	@Test
	void emptySetReportsEmpty() {
		assertTrue(GhostSet.EMPTY.isEmpty());
		assertTrue(GhostSet.of(List.of(), GhostTint.GREEN).isEmpty());
	}
}
