package dev.you.aibuilder.place;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UndoStackTest {
	@Test
	void replaysBatchInReverseOrder() {
		UndoStack stack = new UndoStack();
		BatchId id = BatchId.next("test");
		BlockCoord a = new BlockCoord(0, 64, 0);
		BlockCoord b = new BlockCoord(0, 65, 0);

		stack.record(id, "minecraft:overworld", a, "minecraft:grass_block");
		stack.record(id, "minecraft:overworld", b, "minecraft:air");
		stack.record(id, "minecraft:overworld", b, "minecraft:oak_planks");

		List<String> order = new ArrayList<>();
		Map<BlockCoord, String> worldState = new HashMap<>();
		WorldBlockAccess world = new WorldBlockAccess() {
			@Override
			public boolean isLoaded(BlockCoord pos) {
				return true;
			}

			@Override
			public String getBlockState(BlockCoord pos) {
				return worldState.getOrDefault(pos, "minecraft:air");
			}

			@Override
			public boolean setBlockState(BlockCoord pos, String stateSpec) {
				order.add(pos.y() + ":" + stateSpec);
				worldState.put(pos, stateSpec);
				return true;
			}
		};

		UndoStack.UndoBatch popped = stack.popLast().orElseThrow();
		UndoStack.UndoResult result = UndoStack.replay(popped, world);

		assertEquals(3, result.restoredCount());
		assertEquals(0, result.skippedUnloadedCount());
		assertEquals(List.of("65:minecraft:oak_planks", "65:minecraft:air", "64:minecraft:grass_block"), order);
		assertEquals("minecraft:grass_block", worldState.get(a));
		assertEquals("minecraft:air", worldState.get(b));
		assertTrue(stack.popLast().isEmpty());
	}

	@Test
	void capsHistoryAtConfiguredLimit() {
		UndoStack stack = new UndoStack(3);
		BatchId b1 = BatchId.next("1");
		BatchId b2 = BatchId.next("2");
		BatchId b3 = BatchId.next("3");
		BatchId b4 = BatchId.next("4");

		stack.record(b1, "minecraft:overworld", new BlockCoord(1, 0, 0), "minecraft:air");
		stack.record(b2, "minecraft:overworld", new BlockCoord(2, 0, 0), "minecraft:air");
		stack.record(b3, "minecraft:overworld", new BlockCoord(3, 0, 0), "minecraft:air");
		stack.record(b4, "minecraft:overworld", new BlockCoord(4, 0, 0), "minecraft:air");

		assertEquals(3, stack.size());
		assertEquals(b4, stack.popLast().orElseThrow().id());
		assertEquals(b3, stack.popLast().orElseThrow().id());
		assertEquals(b2, stack.popLast().orElseThrow().id());
		assertTrue(stack.popLast().isEmpty());
	}
}
