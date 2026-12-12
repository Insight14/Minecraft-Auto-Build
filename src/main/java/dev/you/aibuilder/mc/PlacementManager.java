package dev.you.aibuilder.mc;

import dev.you.aibuilder.AiBuilderMod;
import dev.you.aibuilder.place.BatchId;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.DebugHouse;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.place.PlacementQueue;
import dev.you.aibuilder.place.UndoStack;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Coordinates per-dimension {@link PlacementQueue}s and the shared {@link UndoStack} on the server.
 */
public final class PlacementManager {
	private final UndoStack undoStack = new UndoStack();
	private final Map<String, PlacementQueue> queuesByDimension = new HashMap<>();
	private final Map<ServerLevel, ServerWorldBlockAccess> worldAdapters = new HashMap<>();

	public BatchId enqueueDebugHouse(ServerLevel level, BlockCoord origin) {
		String dimensionId = dimensionId(level);
		BatchId batchId = BatchId.next("debug_house");
		List<Placement> placements = DebugHouse.generate(origin);
		queueFor(dimensionId).enqueue(batchId, dimensionId, placements);
		return batchId;
	}

	public int queuedCount(ServerLevel level) {
		PlacementQueue queue = queuesByDimension.get(dimensionId(level));
		return queue == null ? 0 : queue.pendingCount();
	}

	public Optional<UndoStack.UndoResult> undoLast(MinecraftServer server) {
		Optional<UndoStack.UndoBatch> popped = undoStack.popLast();
		if (popped.isEmpty()) {
			return Optional.empty();
		}
		UndoStack.UndoBatch batch = popped.get();
		PlacementQueue queue = queuesByDimension.get(batch.dimensionId());
		if (queue != null) {
			queue.cancelBatch(batch.id());
		}
		ServerLevel targetLevel = resolveLevel(server, batch.dimensionId());
		if (targetLevel == null) {
			AiBuilderMod.LOGGER.warn("Cannot undo batch {} because dimension {} is not loaded", batch.id(), batch.dimensionId());
			return Optional.of(new UndoStack.UndoResult(batch.id(), batch.dimensionId(), 0, batch.entries().size()));
		}
		UndoStack.UndoResult result = UndoStack.replay(batch, adapterFor(targetLevel));
		return Optional.of(result);
	}

	public void onEndWorldTick(ServerLevel level) {
		PlacementQueue queue = queuesByDimension.get(dimensionId(level));
		if (queue == null || queue.pendingCount() == 0) {
			return;
		}
		PlacementQueue.TickResult result = queue.onServerTick(adapterFor(level));
		if (!result.completedBatches().isEmpty()) {
			for (BatchId batchId : result.completedBatches()) {
				AiBuilderMod.LOGGER.info("Completed placement batch {} ({}) in {}", batchId.id(), batchId.label(), dimensionId(level));
			}
		}
	}

	public void reset() {
		queuesByDimension.values().forEach(PlacementQueue::clear);
		queuesByDimension.clear();
		worldAdapters.clear();
		undoStack.clear();
	}

	private PlacementQueue queueFor(String dimensionId) {
		return queuesByDimension.computeIfAbsent(dimensionId, ignored -> new PlacementQueue(undoStack));
	}

	private ServerWorldBlockAccess adapterFor(ServerLevel level) {
		return worldAdapters.computeIfAbsent(level, ServerWorldBlockAccess::new);
	}

	private static String dimensionId(ServerLevel level) {
		return level.dimension().location().toString();
	}

	private static ServerLevel resolveLevel(MinecraftServer server, String dimensionId) {
		ResourceLocation location = ResourceLocation.tryParse(dimensionId);
		if (location == null) {
			return null;
		}
		ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, location);
		return server.getLevel(key);
	}
}
