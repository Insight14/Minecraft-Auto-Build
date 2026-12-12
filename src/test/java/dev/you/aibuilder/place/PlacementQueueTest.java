package dev.you.aibuilder.place;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementQueueTest {
	private static final class MockWorld implements WorldBlockAccess {
		final Map<BlockCoord, String> blocks = new HashMap<>();
		final Set<BlockCoord> unloaded = new HashSet<>();

		@Override
		public boolean isLoaded(BlockCoord pos) {
			return !unloaded.contains(pos);
		}

		@Override
		public String getBlockState(BlockCoord pos) {
			return blocks.getOrDefault(pos, "minecraft:air");
		}

		@Override
		public boolean setBlockState(BlockCoord pos, String stateSpec) {
			if (!isLoaded(pos)) {
				return false;
			}
			if ("minecraft:air".equals(stateSpec)) {
				blocks.remove(pos);
			} else {
				blocks.put(pos, stateSpec);
			}
			return true;
		}
	}

	@Test
	void placesOverMultipleTicksAndRestoresExactTerrainOnUndo() {
		MockWorld world = new MockWorld();
		// Populate varied initial terrain (dirt, grass_block, flowers, stone)
		for (int x = -5; x <= 12; x++) {
			for (int z = -5; z <= 12; z++) {
				world.blocks.put(new BlockCoord(x, 63, z), "minecraft:grass_block[snowy=false]");
				world.blocks.put(new BlockCoord(x, 62, z), "minecraft:dirt");
				if ((x + z) % 3 == 0) {
					world.blocks.put(new BlockCoord(x, 64, z), "minecraft:short_grass");
				}
			}
		}
		Map<BlockCoord, String> initialSnapshot = new HashMap<>(world.blocks);

		UndoStack undoStack = new UndoStack();
		PlacementQueue queue = new PlacementQueue(undoStack, 40);
		BatchId batchId = BatchId.next("debug_house");
		List<Placement> house = DebugHouse.generate(new BlockCoord(0, 63, 0));
		queue.enqueue(batchId, "minecraft:overworld", house);

		int ticks = 0;
		boolean completed = false;
		while (queue.pendingCount() > 0) {
			PlacementQueue.TickResult res = queue.onServerTick(world);
			ticks++;
			assertTrue(res.placedCount() <= 40);
			if (res.completedBatches().contains(batchId)) {
				completed = true;
			}
		}

		assertTrue(completed);
		assertTrue(ticks > 1, "House should build over multiple ticks");
		assertEquals("minecraft:cobblestone", world.getBlockState(new BlockCoord(0, 63, 0)));
		assertEquals("minecraft:oak_door[facing=south,half=lower,hinge=left,open=false,powered=false]",
				world.getBlockState(new BlockCoord(3, 64, 0)));

		UndoStack.UndoBatch batch = undoStack.popLast().orElseThrow();
		UndoStack.UndoResult undoResult = UndoStack.replay(batch, world);
		assertEquals(batch.entries().size(), undoResult.restoredCount());
		assertEquals(initialSnapshot, world.blocks);
	}

	@Test
	void pausesOnUnloadedChunkAndResumesInOrder() {
		MockWorld world = new MockWorld();
		UndoStack undoStack = new UndoStack();
		PlacementQueue queue = new PlacementQueue(undoStack, 2);

		BlockCoord p1 = new BlockCoord(0, 64, 0);
		BlockCoord p2 = new BlockCoord(100, 64, 100);
		BlockCoord p3 = new BlockCoord(100, 65, 100);
		world.unloaded.add(p2);

		BatchId id = BatchId.next("pause_test");
		queue.enqueue(id, List.of(
				new Placement(p1, "minecraft:stone"),
				new Placement(p2, "minecraft:oak_planks"),
				new Placement(p3, "minecraft:torch")));

		PlacementQueue.TickResult tick1 = queue.onServerTick(world);
		assertEquals(1, tick1.placedCount());
		assertTrue(tick1.pausedUnloaded());
		assertEquals(2, queue.pendingCount());
		assertEquals("minecraft:air", world.getBlockState(p3));

		// While chunk stays unloaded, nothing advances
		PlacementQueue.TickResult tick2 = queue.onServerTick(world);
		assertEquals(0, tick2.placedCount());
		assertTrue(tick2.pausedUnloaded());
		assertEquals(2, queue.pendingCount());

		// Reload chunk and resume
		world.unloaded.remove(p2);
		PlacementQueue.TickResult tick3 = queue.onServerTick(world);
		assertEquals(2, tick3.placedCount());
		assertFalse(tick3.pausedUnloaded());
		assertEquals(0, queue.pendingCount());
		assertEquals(List.of(id), tick3.completedBatches());
		assertEquals("minecraft:oak_planks", world.getBlockState(p2));
		assertEquals("minecraft:torch", world.getBlockState(p3));
	}

	@Test
	void fastBuildIncreasesPerTickBudgetAndCancelStopsRemainingPlacements() {
		MockWorld world = new MockWorld();
		UndoStack undoStack = new UndoStack();
		PlacementQueue queue = new PlacementQueue(undoStack, 5);
		queue.setFastBuild(true);

		BatchId id = BatchId.next("fast");
		List<Placement> line = new java.util.ArrayList<>();
		for (int i = 0; i < 60; i++) {
			line.add(new Placement(new BlockCoord(i, 64, 0), "minecraft:stone"));
		}
		queue.enqueue(id, line);

		PlacementQueue.TickResult tick1 = queue.onServerTick(world);
		assertEquals(60, tick1.placedCount());
		assertEquals(0, queue.pendingCount());

		BatchId id2 = BatchId.next("cancel");
		queue.enqueue(id2, line);
		int removed = queue.cancelBatch(id2);
		assertEquals(60, removed);
		assertEquals(0, queue.pendingCount());
	}

	@Test
	void emitsStepProgressEventsAndCancelEventMidBuild() {
		MockWorld world = new MockWorld();
		UndoStack undoStack = new UndoStack();
		PlacementQueue queue = new PlacementQueue(undoStack, 2);

		List<String> events = new java.util.ArrayList<>();
		BatchId id = BatchId.next("stepped");
		List<PlacementQueue.StepInput> steps = List.of(
				new PlacementQueue.StepInput("Foundation", List.of(
						new Placement(new BlockCoord(0, 64, 0), "minecraft:cobblestone"),
						new Placement(new BlockCoord(1, 64, 0), "minecraft:cobblestone"))),
				new PlacementQueue.StepInput("Walls", List.of(
						new Placement(new BlockCoord(0, 65, 0), "minecraft:oak_planks"),
						new Placement(new BlockCoord(1, 65, 0), "minecraft:oak_planks"),
						new Placement(new BlockCoord(2, 65, 0), "minecraft:oak_planks"))));

		queue.enqueueSteps(id, "minecraft:overworld", steps,
				(type, idx, placed, total, status) -> events.add(type.name() + ":" + idx + ":" + placed + "/" + total));

		queue.onServerTick(world); // finishes Foundation (2 blocks)
		assertTrue(events.contains("STEP_STARTED:0:0/5"));
		assertTrue(events.contains("STEP_DONE:0:2/5"));

		queue.onServerTick(world); // starts Walls (places 2 of 3)
		assertTrue(events.contains("STEP_STARTED:1:2/5"));

		int cancelled = queue.cancelBatch(id);
		assertEquals(1, cancelled);
		assertTrue(events.contains("BUILD_CANCELLED:1:4/5"));
	}
}
