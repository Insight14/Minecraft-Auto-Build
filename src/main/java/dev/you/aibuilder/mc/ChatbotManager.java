package dev.you.aibuilder.mc;

import dev.you.aibuilder.AiBuilderMod;
import dev.you.aibuilder.compile.Blueprint;
import dev.you.aibuilder.compile.Palettes;
import dev.you.aibuilder.compile.PlanCompiler;
import dev.you.aibuilder.llm.ChatbotPlanner;
import dev.you.aibuilder.llm.ChatbotPlanner.ChatAction;
import dev.you.aibuilder.llm.ChatbotPlanner.RegionWorld;
import dev.you.aibuilder.llm.LlmLog;
import dev.you.aibuilder.llm.OllamaBackend;
import dev.you.aibuilder.llm.PlannerException;
import dev.you.aibuilder.mc.PlacementManager.LastBuildContext;
import dev.you.aibuilder.net.AiBuilderPackets.ChatbotResponsePayload;
import dev.you.aibuilder.place.BatchId;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.place.UndoStack;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.BuildVariation;
import dev.you.aibuilder.plan.PlanValidator;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;

/**
 * Coordinates the interactive in-game AI Builder chatbot: modifies either the player's
 * AI-generated build or any nearby user-built structure cleanly with full {@link UndoStack} support.
 */
public final class ChatbotManager {
	private static final int MAX_REGION_CHANGES = 1500;

	private ChatbotManager() {
	}

	public static void handleChatMessage(
			MinecraftServer server,
			ServerPlayer player,
			String rawMessage,
			OllamaBackend backend,
			PlacementManager placementManager,
			PlanValidator validator,
			LlmLog llmLog,
			ExecutorService executor) {
		if (player == null || rawMessage == null || rawMessage.isBlank()) {
			return;
		}
		String message = rawMessage.trim();
		ServerLevel level = player.serverLevel();
		BlockCoord playerCoord = new BlockCoord(player.getBlockX(), player.getBlockY(), player.getBlockZ());
		String facing = player.getDirection().getName();
		Optional<LastBuildContext> lastBuild = placementManager.lastBuildForPlayer(player.getUUID());
		boolean hasAi = lastBuild.isPresent();
		String buildName = hasAi ? lastBuild.get().plan().name() : "";
		List<String> nearbyTop = scanTopNearbyBlocks(level, playerCoord, 8);

		executor.submit(() -> {
			long startNs = System.nanoTime();
			ChatAction action;
			boolean usedLlm = true;
			try {
				action = backend.planChatbotAction(message, hasAi, buildName, facing, nearbyTop);
			} catch (PlannerException e) {
				usedLlm = false;
				action = ChatbotPlanner.parseDeterministicFallback(message, hasAi, facing);
			}
			final ChatAction chosen = action;
			final long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
			if (llmLog != null) {
				llmLog.log("chatbot", usedLlm ? backend.config().model() : "fallback",
						elapsedMs, chosen.action(), message);
			}

			// If modifying AI build, compute refined BuildPlan off-thread BEFORE returning to server thread
			BuildPlan refinedPlan = null;
			String refineError = null;
			if ("MODIFY_AI_PLAN".equalsIgnoreCase(chosen.action()) && hasAi) {
				LastBuildContext ctx = lastBuild.get();
				try {
					BuildPlan candidate = backend.refinePlan(ctx.plan(), message);
					candidate = BuildVariation.enforcePromptIntent(message, candidate, null, ctx.designSeed());
					PlanValidator.ValidationResult val = validator.validate(candidate);
					if (val.valid()) {
						refinedPlan = candidate;
					} else {
						refineError = "Updated plan failed validation: " + val.formatErrors();
					}
				} catch (PlannerException e) {
					refineError = "Could not modify AI plan via Ollama (" + e.getMessage() + ")";
				}
			}

			final BuildPlan finalRefined = refinedPlan;
			final String finalRefineError = refineError;
			server.execute(() -> applyOnMainThread(
					server, player, level, playerCoord, facing, message, chosen, finalRefined, finalRefineError, placementManager));
		});
	}

	private static void applyOnMainThread(
			MinecraftServer server,
			ServerPlayer player,
			ServerLevel level,
			BlockCoord playerCoord,
			String facing,
			String rawMessage,
			ChatAction action,
			BuildPlan refinedPlan,
			String refineError,
			PlacementManager placementManager) {
		if (player.hasDisconnected()) {
			return;
		}
		String act = action.action() == null ? "ANSWER_ONLY" : action.action().toUpperCase();
		RegionWorld regionWorld = new ServerRegionWorld(level);

		switch (act) {
			case "UNDO" -> {
				Optional<UndoStack.UndoResult> res = placementManager.undoLast(server);
				if (res.isPresent()) {
					sendReply(player, "Undid " + res.get().id().id() + " (restored " + res.get().restoredCount() + " blocks).", "UNDONE", true);
				} else {
					sendReply(player, "Nothing left to undo.", "EMPTY", false);
				}
			}
			case "GIVE_USED_BLOCKS" -> {
				int stacks = placementManager.giveUsedBlocksToPlayer(player);
				if (stacks > 0) {
					sendReply(player, "Added " + stacks + " stack(s) of used build blocks to your inventory.", "KIT", true);
				} else {
					sendReply(player, "No active or completed AI build found yet to extract blocks from.", "NO_BUILD", false);
				}
			}
			case "MODIFY_AI_PLAN" -> {
				Optional<LastBuildContext> ctxOpt = placementManager.lastBuildForPlayer(player.getUUID());
				if (ctxOpt.isEmpty()) {
					sendReply(player, "No AI build found yet to edit. Use Agent UI (K) or /ai build first.", "NO_BUILD", false);
					return;
				}
				if (refinedPlan == null) {
					sendReply(player, refineError != null ? refineError : "Could not adjust the build cleanly.", "FAILED", false);
					return;
				}
				LastBuildContext ctx = ctxOpt.get();
				Blueprint compiled = PlanCompiler.compile(refinedPlan, ctx.biomeId(), null, ctx.designSeed());
				placementManager.applyChatbotPlanUpdate(player, ctx, refinedPlan, compiled);
				sendReply(player,
						action.reply() + " (" + compiled.totalBlocks() + " blocks; press U to undo)",
						"AI_UPDATED",
						true);
			}
			case "REPLACE_BLOCK" -> {
				String from = action.fromBlock();
				String to = action.toBlock();
				if (from == null || from.isBlank() || to == null || to.isBlank()) {
					ChatAction parsed = ChatbotPlanner.parseDeterministicFallback(rawMessage, false, facing);
					from = parsed.fromBlock();
					to = parsed.toBlock();
				}
				if (from == null || to == null) {
					sendReply(player, "Please specify both blocks, e.g. 'replace oak_planks with spruce_planks'.", "NEED_INFO", false);
					return;
				}
				List<Placement> changes = ChatbotPlanner.computeReplaceBlock(
						regionWorld, playerCoord, action.radius(), from, to, MAX_REGION_CHANGES);
				if (changes.isEmpty()) {
					sendReply(player, "Found no '" + from + "' blocks within " + action.radius() + " blocks of you.", "NO_MATCH", false);
					return;
				}
				BatchId id = placementManager.enqueueDirectEdit(level, "chat_replace", changes);
				sendReply(player,
						"Replaced " + changes.size() + " blocks (" + from + " -> " + to + ") [" + id.id() + "]. Press U to undo.",
						"REPLACED",
						true);
			}
			case "CLEAR_BLOCKS" -> {
				List<Placement> changes = ChatbotPlanner.computeClearFoliage(
						regionWorld, playerCoord, action.radius(), action.targetFilter(), MAX_REGION_CHANGES);
				if (changes.isEmpty()) {
					sendReply(player, "Nothing matching found to clear within " + action.radius() + " blocks.", "NO_MATCH", false);
					return;
				}
				BatchId id = placementManager.enqueueDirectEdit(level, "chat_clear", changes);
				sendReply(player, "Cleared " + changes.size() + " blocks [" + id.id() + "]. Press U to undo.", "CLEARED", true);
			}
			case "ADD_LANTERNS" -> {
				List<Placement> changes = ChatbotPlanner.computeLanternRing(regionWorld, playerCoord, action.radius());
				if (changes.isEmpty()) {
					sendReply(player, "Could not find solid ledges nearby to place lanterns.", "NO_SPOT", false);
					return;
				}
				BatchId id = placementManager.enqueueDirectEdit(level, "chat_lanterns", changes);
				sendReply(player, "Placed " + changes.size() + " lanterns nearby [" + id.id() + "].", "LANTERNS", true);
			}
			case "ADD_FENCE_PERIMETER" -> {
				List<Placement> changes = ChatbotPlanner.computePerimeterFences(regionWorld, playerCoord, action.radius(), action.toBlock());
				if (changes.isEmpty()) {
					sendReply(player, "No empty perimeter blocks over solid ground found nearby.", "NO_SPOT", false);
					return;
				}
				BatchId id = placementManager.enqueueDirectEdit(level, "chat_fences", changes);
				sendReply(player, "Added " + changes.size() + " fence/lantern blocks around you [" + id.id() + "].", "FENCES", true);
			}
			case "ADD_STAIRS_UP" -> {
				String dir = action.direction() == null ? facing : action.direction();
				List<Placement> changes = ChatbotPlanner.computeStairsForward(regionWorld, playerCoord, dir, 6, action.toBlock());
				BatchId id = placementManager.enqueueDirectEdit(level, "chat_stairs", changes);
				sendReply(player, "Built staircase facing " + dir + " (" + changes.size() + " changes) [" + id.id() + "].", "STAIRS", true);
			}
			case "ADD_DOORWAY" -> {
				String dir = action.direction() == null ? facing : action.direction();
				List<Placement> changes = ChatbotPlanner.computeDoorwayAhead(regionWorld, playerCoord, dir, action.toBlock());
				if (changes.isEmpty()) {
					sendReply(player, "Stand facing a wall (within 4 blocks) to punch a doorway.", "NO_WALL", false);
					return;
				}
				BatchId id = placementManager.enqueueDirectEdit(level, "chat_door", changes);
				sendReply(player, "Added doorway facing " + dir + " [" + id.id() + "].", "DOOR", true);
			}
			default -> sendReply(player, action.reply(), "INFO", true);
		}
	}

	private static void sendReply(ServerPlayer player, String reply, String tag, boolean success) {
		ServerPlayNetworking.send(player, new ChatbotResponsePayload(reply, tag, success));
		player.sendSystemMessage(Component.literal("[AI Builder] " + reply));
	}

	private static List<String> scanTopNearbyBlocks(ServerLevel level, BlockCoord center, int radius) {
		Map<String, Integer> counts = new LinkedHashMap<>();
		BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
		for (int dy = -2; dy <= 5; dy++) {
			for (int dx = -radius; dx <= radius; dx += 2) {
				for (int dz = -radius; dz <= radius; dz += 2) {
					mutable.set(center.x() + dx, center.y() + dy, center.z() + dz);
					if (level.isOutsideBuildHeight(mutable) || !level.isLoaded(mutable)) continue;
					var state = level.getBlockState(mutable);
					if (state.isAir()) continue;
					String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
					if ("minecraft:grass_block".equals(id) || "minecraft:dirt".equals(id) || "minecraft:stone".equals(id)) {
						continue;
					}
					counts.merge(id, 1, Integer::sum);
				}
			}
		}
		return counts.entrySet().stream()
				.sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
				.limit(8)
				.map(e -> e.getKey() + " (" + e.getValue() + ")")
				.toList();
	}

	private static final class ServerRegionWorld implements RegionWorld {
		private final ServerLevel level;
		private final BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();

		ServerRegionWorld(ServerLevel level) {
			this.level = level;
		}

		@Override
		public String getBlockId(BlockCoord pos) {
			mutable.set(pos.x(), pos.y(), pos.z());
			if (level.isOutsideBuildHeight(mutable) || !level.isLoaded(mutable)) {
				return "minecraft:air";
			}
			return BuiltInRegistries.BLOCK.getKey(level.getBlockState(mutable).getBlock()).toString();
		}

		@Override
		public boolean isAir(BlockCoord pos) {
			mutable.set(pos.x(), pos.y(), pos.z());
			if (level.isOutsideBuildHeight(mutable) || !level.isLoaded(mutable)) {
				return false;
			}
			return level.getBlockState(mutable).isAir();
		}
	}
}
