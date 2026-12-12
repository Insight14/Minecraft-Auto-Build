package dev.you.aibuilder.place;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PendingPreviewStoreTest {
	@Test
	void storesTranslatesAndConsumesMatchingPreview() {
		PendingPreviewStore store = new PendingPreviewStore();
		UUID player = UUID.randomUUID();
		BlockCoord origin = new BlockCoord(100, 64, -20);
		PendingPreviewStore.PendingPreview preview = new PendingPreviewStore.PendingPreview(
				"plan-1",
				"minecraft:overworld",
				origin,
				List.of(new Placement(new BlockCoord(1, 2, 3), "minecraft:oak_planks")),
				List.of(new PendingPreviewStore.StepSummary("Walls", 1)));

		store.put(player, preview);
		assertTrue(store.takeMatching(player, "plan-other").isEmpty());
		assertTrue(store.get(player).isPresent());

		PendingPreviewStore.PendingPreview confirmed = store.takeMatching(player, "plan-1").orElseThrow();
		assertEquals(new BlockCoord(101, 66, -17), confirmed.absolutePlacements().getFirst().pos());
		assertTrue(store.get(player).isEmpty());
	}
}
