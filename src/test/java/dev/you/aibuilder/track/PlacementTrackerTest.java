package dev.you.aibuilder.track;

import dev.you.aibuilder.llm.RecentBlocks;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.track.PlacementTracker.StructureBounds;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementTrackerTest {
	@Test
	void capsWindowAt64AndExcludesAir() {
		PlacementTracker tracker = new PlacementTracker();
		for (int i = 0; i < 80; i++) {
			tracker.onLocalPlacement(new BlockCoord(i, 64, 0), "minecraft:oak_planks", 1000L + i);
		}
		tracker.onLocalPlacement(new BlockCoord(99, 64, 0), "minecraft:air", 2000L);

		assertEquals(64, tracker.size());
		assertEquals(16, tracker.placementsSnapshot().getFirst().pos().x());
		assertEquals(79, tracker.placementsSnapshot().getLast().pos().x());
	}

	@Test
	void tracksAndPrunesStructureBoundsOverFiveMinuteWindow() {
		PlacementTracker tracker = new PlacementTracker(64, 300_000L);
		tracker.onLocalPlacement(new BlockCoord(0, 64, 0), "minecraft:stone_bricks", 1_000L);
		tracker.onLocalPlacement(new BlockCoord(8, 70, 6), "minecraft:stone_bricks", 200_000L);

		StructureBounds initial = tracker.activeStructureBounds(250_000L).orElseThrow();
		assertEquals(0, initial.minX());
		assertEquals(8, initial.maxX());
		assertEquals(7, initial.depth());

		// After the first block ages past 5 minutes, bounds tighten to the newer block only.
		Optional<StructureBounds> pruned = tracker.activeStructureBounds(350_000L);
		assertTrue(pruned.isPresent());
		assertEquals(8, pruned.get().minX());
		assertEquals(8, pruned.get().maxX());

		tracker.onLocalRemoval(new BlockCoord(8, 70, 6));
		assertTrue(tracker.activeStructureBounds(350_000L).isEmpty());
	}

	@Test
	void encodesCompact3DSnapshotAndLegend() {
		PlacementTracker tracker = new PlacementTracker();
		tracker.onLocalPlacement(new BlockCoord(0, 64, 0), "minecraft:oak_planks", 1000L);
		tracker.onLocalPlacement(new BlockCoord(1, 64, 0), "minecraft:oak_planks", 1001L);
		tracker.onLocalPlacement(new BlockCoord(1, 65, 0), "minecraft:glass", 1002L);

		RecentBlocks snap = tracker.snapshot(1002L);
		assertEquals(2, snap.sizeX());
		assertEquals(2, snap.sizeY());
		assertEquals(1, snap.sizeZ());
		assertTrue(snap.legend().contains("A=minecraft:oak_planks"));
		assertTrue(snap.legend().contains("B=minecraft:glass"));
		assertTrue(snap.encodedLayers().contains("AA"));
		assertTrue(snap.encodedLayers().contains(".B"));
	}
}
