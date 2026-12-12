package dev.you.aibuilder.mc;

import dev.you.aibuilder.AiBuilderMod;
import dev.you.aibuilder.compile.Blueprint;
import dev.you.aibuilder.compile.Facing;
import dev.you.aibuilder.net.AiBuilderPackets;
import dev.you.aibuilder.place.BatchId;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.DebugHouse;
import dev.you.aibuilder.place.PendingPreviewStore;
import dev.you.aibuilder.place.PendingPreviewStore.PendingPreview;
import dev.you.aibuilder.place.PendingPreviewStore.StepSummary;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.place.PlacementQueue;
import dev.you.aibuilder.place.UndoStack;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Coordinates per-dimension {@link PlacementQueue}s, the shared {@link UndoStack}, and pending previews.
 */
public final class PlacementManager {
	private final UndoStack undoStack = new UndoStack();
	private final PendingPreviewStore pendingPreviews = new PendingPreviewStore();
	private final Map<String, PlacementQueue> queuesByDimension = new HashMap<>();
	private final Map<ServerLevel, ServerWorldBlockAccess> worldAdapters = new HashMap<>();
	private final AtomicLong planSequence = new AtomicLong(1L);

	public BatchId enqueueDebugHouse(ServerLevel level, BlockCoord origin) {
		String dimensionId = dimensionId(level);
		BatchId batchId = BatchId.next("debug_house");
		List<Placement> placements = DebugHouse.generate(origin);
		queueFor(dimensionId).enqueue(batchId, dimensionId, placements);
		return batchId;
	}

	public BatchId enqueueBlueprint(ServerLevel level, BlockCoord origin, Facing facing, String label, Blueprint blueprint) {
		String dimensionId = dimensionId(level);
		BatchId batchId = BatchId.next(label);
		List<Placement> placements = blueprint.toWorldPlacements(origin, facing);
		queueFor(dimensionId).enqueue(batchId, dimensionId, placements);
		return batchId;
	}

	public PendingPreview sendBlueprintPreview(ServerPlayer player, BlockCoord origin, Facing facing, Blueprint blueprint) {
		ServerLevel level = player.serverLevel();
		String dimensionId = dimensionId(level);
		String planId = "plan-" + planSequence.getAndIncrement();
		List<Placement> relative = blueprint.allRelativePlacements(facing);
		List<StepSummary> steps = blueprint.stepSummaries();
		PendingPreview preview = new PendingPreview(planId, dimensionId, origin, relative, steps);
		pendingPreviews.put(player.getUUID(), preview);
		ServerPlayNetworking.send(player, new AiBuilderPackets.PlanPreviewPayload(planId, origin, relative, steps));
		return preview;
	}

	public PendingPreview sendDebugHousePreview(ServerPlayer player, BlockCoord origin) {
		ServerLevel level = player.serverLevel();
		String dimensionId = dimensionId(level);
		String planId = "plan-" + planSequence.getAndIncrement();
		List<Placement> relative = DebugHouse.generate(new BlockCoord(0, 0, 0));
		List<StepSummary> steps = List.of(new StepSummary("Debug cottage", relative.size()));
		PendingPreview preview = new PendingPreview(planId, dimensionId, origin, relative, steps);
		pendingPreviews.put(player.getUUID(), preview);
		ServerPlayNetworking.send(player, new AiBuilderPackets.PlanPreviewPayload(planId, origin, relative, steps));
		return preview;
	}

	public void handleConfirmBuild(ServerPlayer player, String planId) {
		Optional<PendingPreview> opt = pendingPreviews.takeMatching(player.getUUID(), planId);
		if (opt.isEmpty()) {
			player.sendSystemMessage(Component.literal("No matching preview to confirm (" + planId + ")."));
			ServerPlayNetworking.send(player, new AiBuilderPackets.ClearPreviewPayload(planId));
			return;
		}
		PendingPreview preview = opt.get();
		ServerLevel targetLevel = resolveLevel(player.server, preview.dimensionId());
		if (targetLevel == null) {
			player.sendSystemMessage(Component.literal("Target dimension is no longer loaded."));
			ServerPlayNetworking.send(player, new AiBuilderPackets.ClearPreviewPayload(preview.planId()));
			return;
		}
		List<Placement> absolute = preview.absolutePlacements();
		BatchId batchId = BatchId.next(preview.planId());
		queueFor(preview.dimensionId()).enqueue(batchId, preview.dimensionId(), absolute);
		ServerPlayNetworking.send(player, new AiBuilderPackets.ClearPreviewPayload(preview.planId()));
		player.sendSystemMessage(Component.literal(String.format(
				"Confirmed %s (%d blocks queued as %s).",
				preview.planId(), absolute.size(), batchId.id())));
	}

	public void handleCancelBuild(ServerPlayer player, String planId) {
		Optional<PendingPreview> opt = pendingPreviews.takeMatching(player.getUUID(), planId);
		ServerPlayNetworking.send(player, new AiBuilderPackets.ClearPreviewPayload(planId));
		if (opt.isPresent()) {
			player.sendSystemMessage(Component.literal("Cancelled preview " + opt.get().planId() + "."));
		}
	}

	public void clearPlayerPreview(UUID playerId) {
		pendingPreviews.clearPlayer(playerId);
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
		pendingPreviews.clearAll();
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
