package dev.you.aibuilder.mc;

import dev.you.aibuilder.AiBuilderMod;
import dev.you.aibuilder.compile.Blueprint;
import dev.you.aibuilder.compile.Facing;
import dev.you.aibuilder.compile.PlanCompiler;
import dev.you.aibuilder.compile.Step;
import dev.you.aibuilder.net.AiBuilderPackets;
import dev.you.aibuilder.place.BatchId;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.DebugHouse;
import dev.you.aibuilder.place.PendingPreviewStore;
import dev.you.aibuilder.place.PendingPreviewStore.PendingPreview;
import dev.you.aibuilder.place.PendingPreviewStore.StepSummary;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.place.PlacementQueue;
import dev.you.aibuilder.place.PlacementQueue.StepInput;
import dev.you.aibuilder.place.UndoStack;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.Footprint;
import dev.you.aibuilder.plan.Opening;
import dev.you.aibuilder.plan.PlanSchema;
import dev.you.aibuilder.plan.PlanValidator;
import dev.you.aibuilder.plan.Roof;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.Set;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Coordinates per-dimension {@link PlacementQueue}s, the shared {@link UndoStack},
 * pending previews, and live build progress notifications.
 */
public final class PlacementManager {
	private record ActiveBuild(String planId, BatchId batchId, String dimensionId, UUID playerId) {
	}

	public record LastBuildContext(
			String planId,
			BuildPlan plan,
			String biomeId,
			BlockCoord origin,
			Facing facing,
			long designSeed,
			List<Placement> relativePlacements,
			boolean previewOnly) {
	}

	private final UndoStack undoStack = new UndoStack();
	private final PendingPreviewStore pendingPreviews = new PendingPreviewStore();
	private final Map<String, PlacementQueue> queuesByDimension = new HashMap<>();
	private final Map<ServerLevel, ServerWorldBlockAccess> worldAdapters = new HashMap<>();
	private final Map<String, ActiveBuild> activeBuildsByPlanId = new HashMap<>();
	private final Map<UUID, LastBuildContext> lastBuildByPlayer = new HashMap<>();
	private final AtomicLong planSequence = new AtomicLong(1L);
	private int configuredBlocksPerTick = PlacementQueue.DEFAULT_BLOCKS_PER_TICK;

	public void setBlocksPerTick(int blocksPerTick) {
		this.configuredBlocksPerTick = Math.max(1, blocksPerTick);
		for (PlacementQueue q : queuesByDimension.values()) {
			q.setBlocksPerTick(this.configuredBlocksPerTick);
		}
	}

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

	private static final Set<String> DISALLOWED_SUGGESTION_BLOCKS = Set.of(
			"minecraft:bedrock",
			"minecraft:command_block",
			"minecraft:chain_command_block",
			"minecraft:repeating_command_block",
			"minecraft:structure_block",
			"minecraft:jigsaw",
			"minecraft:barrier",
			"minecraft:end_portal_frame",
			"minecraft:spawner"
	);
	private static final double MAX_SUGGESTION_REACH_BLOCKS = 48.0;

	public void handleAcceptSuggestion(ServerPlayer player, AiBuilderPackets.SuggestionAcceptPayload payload) {
		if (player == null || player.isSpectator()) {
			return;
		}
		int scopeCap = switch (payload.scopeName() == null ? "" : payload.scopeName().toUpperCase()) {
			case "COLUMN" -> 16;
			case "ROW" -> 24;
			case "LAYER" -> 64;
			default -> 160;
		};
		ServerLevel level = player.serverLevel();
		HolderLookup<Block> blockLookup = level.registryAccess().lookupOrThrow(Registries.BLOCK);
		double maxDistSq = MAX_SUGGESTION_REACH_BLOCKS * MAX_SUGGESTION_REACH_BLOCKS;

		List<Placement> accepted = new ArrayList<>();
		for (Placement p : payload.placements()) {
			if (accepted.size() >= scopeCap) {
				break;
			}
			BlockCoord coord = p.pos();
			BlockPos mcPos = new BlockPos(coord.x(), coord.y(), coord.z());
			if (level.isOutsideBuildHeight(mcPos) || !level.isLoaded(mcPos)) {
				continue;
			}
			double distSq = mcPos.distToCenterSqr(player.getX(), player.getY(), player.getZ());
			if (distSq > maxDistSq) {
				continue;
			}
			BlockState existing = level.getBlockState(mcPos);
			if (!existing.isAir() && !existing.canBeReplaced()) {
				continue;
			}
			try {
				BlockState parsed = BlockStateParser.parseForBlock(blockLookup, p.stateSpec(), false).blockState();
				if (parsed.isAir()) {
					continue;
				}
				String blockKey = BuiltInRegistries.BLOCK.getKey(parsed.getBlock()).toString();
				if (DISALLOWED_SUGGESTION_BLOCKS.contains(blockKey)) {
					continue;
				}
			} catch (Exception e) {
				continue;
			}
			accepted.add(p);
		}

		if (accepted.isEmpty()) {
			return;
		}
		String dimensionId = dimensionId(level);
		BatchId batchId = BatchId.next("autocomplete");
		queueFor(dimensionId).enqueue(batchId, dimensionId, accepted);
	}

	public PendingPreview sendDebugHousePreview(ServerPlayer player, BlockCoord origin) {
		ServerLevel level = player.serverLevel();
		String dimensionId = dimensionId(level);
		String planId = "plan-" + planSequence.getAndIncrement();
		List<Placement> relative = DebugHouse.generate(new BlockCoord(0, 0, 0));
		List<StepSummary> steps = List.of(new StepSummary("Debug cottage", relative.size()));
		List<StepInput> stepInputs = List.of(new StepInput("Debug cottage", relative));
		PendingPreview preview = new PendingPreview(
				planId, dimensionId, origin, "north", "minecraft:plains", "", "Debug house ready",
				relative, steps, stepInputs);
		pendingPreviews.put(player.getUUID(), preview);
		ServerPlayNetworking.send(player, new AiBuilderPackets.PlanPreviewPayload(
				planId, origin, relative, steps, "", preview.statusNote()));
		return preview;
	}

	public PendingPreview sendBlueprintPreview(
			ServerPlayer player,
			BlockCoord origin,
			Facing facing,
			String biomeId,
			BuildPlan plan,
			Blueprint blueprint,
			String statusNote) {
		return sendBlueprintPreview(player, origin, facing, biomeId, plan, blueprint, statusNote, 0L);
	}

	public PendingPreview sendBlueprintPreview(
			ServerPlayer player,
			BlockCoord origin,
			Facing facing,
			String biomeId,
			BuildPlan plan,
			Blueprint blueprint,
			String statusNote,
			long designSeed) {
		ServerLevel level = player.serverLevel();
		String dimensionId = dimensionId(level);
		String planId = "plan-" + planSequence.getAndIncrement();
		PendingPreview pp = publishBlueprintPreview(player, planId, dimensionId, origin, facing, biomeId, plan, blueprint, statusNote);
		if (plan != null) {
			lastBuildByPlayer.put(player.getUUID(), new LastBuildContext(
					planId, plan, biomeId, origin, facing, designSeed, pp.relativePlacements(), true));
		}
		return pp;
	}

	public PendingPreview sendBlueprintPreview(ServerPlayer player, BlockCoord origin, Facing facing, Blueprint blueprint) {
		return sendBlueprintPreview(player, origin, facing, "minecraft:plains", null, blueprint, "Preview ready");
	}

	private PendingPreview publishBlueprintPreview(
			ServerPlayer player,
			String planId,
			String dimensionId,
			BlockCoord origin,
			Facing facing,
			String biomeId,
			BuildPlan plan,
			Blueprint blueprint,
			String statusNote) {
		List<Placement> relative = blueprint.allRelativePlacements(facing);
		List<StepSummary> steps = blueprint.stepSummaries();
		List<StepInput> stepInputs = new ArrayList<>(blueprint.steps().size());
		for (Step step : blueprint.steps()) {
			List<Placement> rotated = new ArrayList<>(step.placements().size());
			for (Placement p : step.placements()) {
				rotated.add(new Placement(
						facing.rotateLocal(p.pos(), blueprint.width(), blueprint.depth()),
						facing.rotateStateSpec(p.stateSpec())));
			}
			stepInputs.add(new StepInput(step.label(), rotated));
		}
		String planJson = plan != null ? PlanSchema.toJson(plan) : "";
		PendingPreview preview = new PendingPreview(
				planId,
				dimensionId,
				origin,
				facing.name().toLowerCase(),
				biomeId,
				planJson,
				statusNote,
				relative,
				steps,
				stepInputs);
		pendingPreviews.put(player.getUUID(), preview);
		ServerPlayNetworking.send(player, new AiBuilderPackets.PlanPreviewPayload(
				planId, origin, relative, steps, planJson, statusNote));
		return preview;
	}

	public void handleRecompilePlan(
			ServerPlayer player,
			AiBuilderPackets.RecompilePlanPayload payload,
			PlanValidator validator) {
		Optional<PendingPreview> currentOpt = pendingPreviews.get(player.getUUID());
		if (currentOpt.isEmpty() || currentOpt.get().planJson().isBlank()) {
			player.sendSystemMessage(Component.literal("No editable BuildPlan preview active."));
			return;
		}
		PendingPreview current = currentOpt.get();
		if (!payload.planId().isEmpty() && !current.planId().equals(payload.planId())) {
			player.sendSystemMessage(Component.literal("Preview expired; please regenerate."));
			return;
		}

		BuildPlan base = PlanSchema.fromJson(current.planJson());
		int w = Math.max(PlanValidator.MIN_FOOTPRINT, Math.min(PlanValidator.MAX_FOOTPRINT, payload.width()));
		int d = Math.max(PlanValidator.MIN_FOOTPRINT, Math.min(PlanValidator.MAX_FOOTPRINT, payload.depth()));
		String roofStyle = (payload.roofStyle() == null || payload.roofStyle().isBlank())
				? base.roof().style()
				: payload.roofStyle().toLowerCase();
		String buildStyle = (payload.buildStyle() == null || payload.buildStyle().isBlank())
				? base.style()
				: payload.buildStyle().toLowerCase();

		String ridgeAxis = base.roof().ridgeAxis();
		if ("gable".equals(roofStyle)) {
			ridgeAxis = w > d ? "x" : "z";
		}
		Roof updatedRoof = new Roof(roofStyle, base.roof().block(), base.roof().overhang(), ridgeAxis);

		List<Opening> adjustedOpenings = new ArrayList<>();
		boolean hasDoor = false;
		for (Opening o : base.openings()) {
			int wallLen = ("north".equalsIgnoreCase(o.wall()) || "south".equalsIgnoreCase(o.wall())) ? w : d;
			int maxCount = Math.max(1, wallLen / 3);
			if ("door".equalsIgnoreCase(o.type())) {
				adjustedOpenings.add(new Opening("door", o.wall(), Math.max(1, Math.min(o.count(), maxCount))));
				hasDoor = true;
			} else if ("window".equalsIgnoreCase(o.type()) && wallLen >= 5 && wallLen / 3 >= 1) {
				int count = Math.min(o.count(), wallLen / 3);
				if (count > 0) {
					adjustedOpenings.add(new Opening("window", o.wall(), count));
				}
			}
		}
		if (!hasDoor) {
			adjustedOpenings.addFirst(new Opening("door", "south", 1));
		}

		int maxInterior = Math.max(1, ((w - 2) * (d - 2)) / 2);
		List<String> adjustedInterior = base.interior().size() <= maxInterior
				? base.interior()
				: base.interior().subList(0, maxInterior);

		BuildPlan edited = new BuildPlan(
				base.name(),
				buildStyle,
				new Footprint(w, d),
				base.foundation(),
				base.floors(),
				updatedRoof,
				List.copyOf(adjustedOpenings),
				List.copyOf(adjustedInterior));

		PlanValidator.ValidationResult val = validator.validate(edited);
		if (!val.valid()) {
			player.sendSystemMessage(Component.literal("Edit validation failed: " + val.formatErrors()));
			return;
		}

		Facing facing = Facing.fromName(current.facingName());
		Blueprint recompiled = PlanCompiler.compile(edited, current.biomeId());
		String note = String.format("Recompiled (%dx%d, %s roof, %s style, %d blocks)",
				w, d, roofStyle, buildStyle, recompiled.totalBlocks());
		publishBlueprintPreview(
				player,
				current.planId(),
				current.dimensionId(),
				current.origin(),
				facing,
				current.biomeId(),
				edited,
				recompiled,
				note);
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
		List<StepInput> stepInputs = preview.absoluteStepInputs();
		int totalBlocks = stepInputs.stream().mapToInt(s -> s.placements().size()).sum();
		BatchId batchId = BatchId.next(preview.planId());
		ActiveBuild activeBuild = new ActiveBuild(preview.planId(), batchId, preview.dimensionId(), player.getUUID());
		activeBuildsByPlanId.put(preview.planId(), activeBuild);

		MinecraftServer server = player.server;
		UUID playerId = player.getUUID();
		queueFor(preview.dimensionId()).enqueueSteps(batchId, preview.dimensionId(), stepInputs,
				(eventType, stepIndex, blocksPlaced, blocksTotal, statusText) -> {
					if (eventType == PlacementQueue.ProgressEventType.BUILD_DONE
							|| eventType == PlacementQueue.ProgressEventType.BUILD_CANCELLED) {
						activeBuildsByPlanId.remove(preview.planId());
					}
					ServerPlayer recipient = server.getPlayerList().getPlayer(playerId);
					if (recipient != null) {
						ServerPlayNetworking.send(recipient, new AiBuilderPackets.BuildProgressPayload(
								preview.planId(), eventType.name(), stepIndex, blocksPlaced, blocksTotal, statusText));
					}
				});

		ServerPlayNetworking.send(player, new AiBuilderPackets.ClearPreviewPayload(preview.planId()));
		LastBuildContext prev = lastBuildByPlayer.get(player.getUUID());
		if (prev != null) {
			lastBuildByPlayer.put(player.getUUID(), new LastBuildContext(
					preview.planId(), prev.plan(), prev.biomeId(), prev.origin(),
					prev.facing(), prev.designSeed(), preview.relativePlacements(), false));
		}
		player.sendSystemMessage(Component.literal(String.format(
				"Confirmed %s (%d blocks queued as %s).",
				preview.planId(), totalBlocks, batchId.id())));
	}

	public Optional<LastBuildContext> lastBuildForPlayer(UUID playerId) {
		return Optional.ofNullable(lastBuildByPlayer.get(playerId));
	}

	public BatchId enqueueDirectEdit(ServerLevel level, String label, List<Placement> placements) {
		String dimensionId = dimensionId(level);
		BatchId batchId = BatchId.next(label);
		queueFor(dimensionId).enqueue(batchId, dimensionId, placements);
		return batchId;
	}

	public void applyChatbotPlanUpdate(
			ServerPlayer player,
			LastBuildContext prev,
			BuildPlan updatedPlan,
			Blueprint compiled) {
		ServerLevel level = player.serverLevel();
		if (prev.previewOnly()) {
			publishBlueprintPreview(
					player,
					prev.planId(),
					dimensionId(level),
					prev.origin(),
					prev.facing(),
					prev.biomeId(),
					updatedPlan,
					compiled,
					"Chatbot updated preview (" + compiled.totalBlocks() + " blocks)");
			lastBuildByPlayer.put(player.getUUID(), new LastBuildContext(
					prev.planId(), updatedPlan, prev.biomeId(), prev.origin(), prev.facing(),
					prev.designSeed(), compiled.allRelativePlacements(prev.facing()), true));
			return;
		}
		// Replace the already-placed AI build cleanly: undo previous batch if available, then enqueue updated blueprint
		undoLast(player.server);
		BatchId batchId = enqueueBlueprint(level, prev.origin(), prev.facing(), "chatbot_update", compiled);
		lastBuildByPlayer.put(player.getUUID(), new LastBuildContext(
				batchId.id(), updatedPlan, prev.biomeId(), prev.origin(), prev.facing(),
				prev.designSeed(), compiled.allRelativePlacements(prev.facing()), false));
	}

	public int giveUsedBlocksToPlayer(ServerPlayer player) {
		LastBuildContext ctx = lastBuildByPlayer.get(player.getUUID());
		if (ctx == null || ctx.relativePlacements().isEmpty()) {
			return 0;
		}
		Map<Item, Integer> itemCounts = new LinkedHashMap<>();
		for (Placement p : ctx.relativePlacements()) {
			String raw = p.stateSpec();
			if (raw == null || raw.isBlank()) continue;
			int br = raw.indexOf('[');
			String baseId = br >= 0 ? raw.substring(0, br) : raw;
			ResourceLocation loc = ResourceLocation.tryParse(PlanValidator.normalizeBlockId(baseId));
			if (loc == null || !BuiltInRegistries.BLOCK.containsKey(loc)) continue;
			Block blk = BuiltInRegistries.BLOCK.get(loc);
			Item item = blk.asItem();
			if (item == Items.AIR) continue;
			itemCounts.merge(item, 1, Integer::sum);
		}
		int givenStacks = 0;
		for (Map.Entry<Item, Integer> entry : itemCounts.entrySet()) {
			Item item = entry.getKey();
			int maxStack = Math.max(1, item.getDefaultMaxStackSize());
			int qty = Math.min(maxStack, entry.getValue());
			if (player.getInventory().add(new ItemStack(item, qty))) {
				givenStacks++;
			}
		}
		return givenStacks;
	}

	public void clearPlayerInventory(ServerPlayer player) {
		player.getInventory().clearContent();
		player.containerMenu.broadcastChanges();
	}

	public void handleCancelBuild(ServerPlayer player, String planId) {
		Optional<PendingPreview> opt = pendingPreviews.takeMatching(player.getUUID(), planId);
		ServerPlayNetworking.send(player, new AiBuilderPackets.ClearPreviewPayload(planId));
		if (opt.isPresent()) {
			player.sendSystemMessage(Component.literal("Cancelled preview " + opt.get().planId() + "."));
		}
		ActiveBuild active = (planId == null || planId.isEmpty())
				? findActiveBuildForPlayer(player.getUUID())
				: activeBuildsByPlanId.get(planId);
		if (active != null && active.playerId().equals(player.getUUID())) {
			PlacementQueue queue = queuesByDimension.get(active.dimensionId());
			if (queue != null) {
				int removed = queue.cancelBatch(active.batchId());
				player.sendSystemMessage(Component.literal(
						"Cancelled build " + active.planId() + " (" + removed + " remaining blocks aborted)."));
			}
			activeBuildsByPlanId.remove(active.planId());
		}
	}

	private ActiveBuild findActiveBuildForPlayer(UUID playerId) {
		for (ActiveBuild b : activeBuildsByPlanId.values()) {
			if (b.playerId().equals(playerId)) {
				return b;
			}
		}
		return null;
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
		activeBuildsByPlanId.clear();
		lastBuildByPlayer.clear();
		pendingPreviews.clearAll();
		undoStack.clear();
	}

	private PlacementQueue queueFor(String dimensionId) {
		return queuesByDimension.computeIfAbsent(dimensionId,
				ignored -> new PlacementQueue(undoStack, configuredBlocksPerTick));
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
