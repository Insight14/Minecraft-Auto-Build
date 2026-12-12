package dev.you.aibuilder;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import dev.you.aibuilder.mc.PlacementManager;
import dev.you.aibuilder.net.AiBuilderPackets;
import dev.you.aibuilder.place.BatchId;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.DebugHouse;
import dev.you.aibuilder.place.PendingPreviewStore.PendingPreview;
import dev.you.aibuilder.place.UndoStack;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

public class AiBuilderMod implements ModInitializer {
	public static final String MOD_ID = "aibuilder";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static final PlacementManager PLACEMENT_MANAGER = new PlacementManager();

	@Override
	public void onInitialize() {
		AiBuilderPackets.registerTypes();

		ServerPlayNetworking.registerGlobalReceiver(
				AiBuilderPackets.ConfirmBuildPayload.TYPE,
				(payload, context) -> PLACEMENT_MANAGER.handleConfirmBuild(context.player(), payload.planId()));
		ServerPlayNetworking.registerGlobalReceiver(
				AiBuilderPackets.CancelBuildPayload.TYPE,
				(payload, context) -> PLACEMENT_MANAGER.handleCancelBuild(context.player(), payload.planId()));

		ServerPlayConnectionEvents.DISCONNECT.register(
				(handler, server) -> PLACEMENT_MANAGER.clearPlayerPreview(handler.getPlayer().getUUID()));
		ServerTickEvents.END_WORLD_TICK.register(PLACEMENT_MANAGER::onEndWorldTick);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> PLACEMENT_MANAGER.reset());

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
				dispatcher.register(Commands.literal("ai")
						.requires(AiBuilderMod::canUseBuilder)
						.then(Commands.literal("test").executes(AiBuilderMod::handleTestCommand))
						.then(Commands.literal("preview").executes(AiBuilderMod::handlePreviewCommand))
						.then(Commands.literal("undo").executes(AiBuilderMod::handleUndoCommand))));
		LOGGER.info("Minecraft AI Builder initialized (common/server).");
	}

	private static boolean canUseBuilder(CommandSourceStack source) {
		if (source.hasPermission(2)) {
			return true;
		}
		ServerPlayer player = source.getPlayer();
		return player != null && source.getServer().isSingleplayerOwner(player.getGameProfile());
	}

	private static int handleTestCommand(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		ServerLevel level = source.getLevel();
		BlockCoord origin = computeDebugHouseOrigin(source, level);
		BatchId batchId = PLACEMENT_MANAGER.enqueueDebugHouse(level, origin);
		int count = DebugHouse.generate(origin).size();
		source.sendSuccess(
				() -> Component.literal(String.format(
						"Queued debug house (%d blocks) at (%d, %d, %d) [%s]",
						count, origin.x(), origin.y(), origin.z(), batchId.id())),
				false);
		return Command.SINGLE_SUCCESS;
	}

	private static int handlePreviewCommand(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		ServerPlayer player = source.getPlayer();
		if (player == null) {
			source.sendFailure(Component.literal("Preview requires a player client; use /ai test for server console placement."));
			return 0;
		}
		ServerLevel level = source.getLevel();
		BlockCoord origin = computeDebugHouseOrigin(source, level);
		PendingPreview preview = PLACEMENT_MANAGER.sendDebugHousePreview(player, origin);
		source.sendSuccess(
				() -> Component.literal(String.format(
						"Sent ghost preview %s (%d blocks) at (%d, %d, %d)",
						preview.planId(), preview.relativePlacements().size(), origin.x(), origin.y(), origin.z())),
				false);
		return Command.SINGLE_SUCCESS;
	}

	private static int handleUndoCommand(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		Optional<UndoStack.UndoResult> result = PLACEMENT_MANAGER.undoLast(source.getServer());
		if (result.isEmpty()) {
			source.sendFailure(Component.literal("Nothing to undo."));
			return 0;
		}
		UndoStack.UndoResult undoResult = result.get();
		source.sendSuccess(
				() -> Component.literal(String.format(
						"Undid %s: restored %d blocks%s.",
						undoResult.id().id(),
						undoResult.restoredCount(),
						undoResult.skippedUnloadedCount() > 0
								? " (" + undoResult.skippedUnloadedCount() + " skipped in unloaded chunks)"
								: "")),
				false);
		return Command.SINGLE_SUCCESS;
	}

	private static BlockCoord computeDebugHouseOrigin(CommandSourceStack source, ServerLevel level) {
		BlockPos basePos = BlockPos.containing(source.getPosition());
		Direction facing = Direction.SOUTH;
		ServerPlayer player = source.getPlayer();
		if (player != null) {
			basePos = player.blockPosition();
			facing = player.getDirection();
		}

		int originY = Math.max(level.getMinBuildHeight() + 1, basePos.getY() - 1);
		int originX = switch (facing) {
			case EAST -> basePos.getX() + 4;
			case WEST -> basePos.getX() - (DebugHouse.WIDTH + 3);
			default -> basePos.getX() - (DebugHouse.WIDTH / 2);
		};
		int originZ = switch (facing) {
			case SOUTH -> basePos.getZ() + 4;
			case NORTH -> basePos.getZ() - (DebugHouse.DEPTH + 3);
			default -> basePos.getZ() - (DebugHouse.DEPTH / 2);
		};
		return new BlockCoord(originX, originY, originZ);
	}
}
