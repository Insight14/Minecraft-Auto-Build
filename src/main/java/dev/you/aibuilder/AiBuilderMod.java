package dev.you.aibuilder;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.you.aibuilder.compile.Blueprint;
import dev.you.aibuilder.compile.Facing;
import dev.you.aibuilder.compile.Palettes;
import dev.you.aibuilder.compile.PlanCompiler;
import dev.you.aibuilder.mc.PlacementManager;
import dev.you.aibuilder.net.AiBuilderPackets;
import dev.you.aibuilder.place.BatchId;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.DebugHouse;
import dev.you.aibuilder.place.PendingPreviewStore.PendingPreview;
import dev.you.aibuilder.place.UndoStack;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.PlanValidator;
import dev.you.aibuilder.plan.TemplateLibrary;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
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
		verifyPaletteBlocks();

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
						.then(Commands.literal("compile")
								.then(Commands.argument("template", StringArgumentType.word())
										.executes(AiBuilderMod::handleCompileCommand)))
						.then(Commands.literal("undo").executes(AiBuilderMod::handleUndoCommand))));
		LOGGER.info("Minecraft AI Builder initialized (common/server).");
	}

	private static void verifyPaletteBlocks() {
		int missing = 0;
		for (String blockId : Palettes.allKnownBlocks()) {
			ResourceLocation loc = ResourceLocation.tryParse(blockId);
			if (loc == null || !BuiltInRegistries.BLOCK.containsKey(loc)) {
				LOGGER.warn("Palette block id '{}' does not exist in Minecraft 1.21.1 block registry!", blockId);
				missing++;
			}
		}
		if (missing == 0) {
			LOGGER.info("Verified all {} palette block IDs exist in block registry.", Palettes.allKnownBlocks().size());
		}
	}

	public static PlanValidator.BlockRegistry blockRegistry() {
		return blockId -> {
			ResourceLocation loc = ResourceLocation.tryParse(PlanValidator.normalizeBlockId(blockId));
			return loc != null && BuiltInRegistries.BLOCK.containsKey(loc);
		};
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
		BlockCoord origin = computeBuildOrigin(source, level, DebugHouse.WIDTH, DebugHouse.DEPTH);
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
		BlockCoord origin = computeBuildOrigin(source, level, DebugHouse.WIDTH, DebugHouse.DEPTH);
		PendingPreview preview = PLACEMENT_MANAGER.sendDebugHousePreview(player, origin);
		source.sendSuccess(
				() -> Component.literal(String.format(
						"Sent ghost preview %s (%d blocks) at (%d, %d, %d)",
						preview.planId(), preview.relativePlacements().size(), origin.x(), origin.y(), origin.z())),
				false);
		return Command.SINGLE_SUCCESS;
	}

	private static int handleCompileCommand(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		String templateName = StringArgumentType.getString(ctx, "template");
		Optional<BuildPlan> optPlan = TemplateLibrary.get(templateName);
		if (optPlan.isEmpty()) {
			source.sendFailure(Component.literal("Unknown template '" + templateName + "'. Available: "
					+ String.join(", ", TemplateLibrary.TEMPLATE_NAMES)));
			return 0;
		}
		BuildPlan plan = optPlan.get();
		PlanValidator validator = new PlanValidator(blockRegistry(), Palettes.allKnownBlocks());
		PlanValidator.ValidationResult validation = validator.validate(plan);
		if (!validation.valid()) {
			source.sendFailure(Component.literal("Template validation failed: " + validation.formatErrors()));
			return 0;
		}

		ServerLevel level = source.getLevel();
		BlockPos refPos = BlockPos.containing(source.getPosition());
		String biomeId = level.getBiome(refPos).unwrapKey()
				.map(k -> k.location().toString())
				.orElse("minecraft:plains");
		Blueprint blueprint = PlanCompiler.compile(plan, biomeId);
		Facing facing = source.getPlayer() != null ? Facing.fromName(source.getPlayer().getDirection().getName()) : Facing.NORTH;
		int rotW = (facing == Facing.EAST || facing == Facing.WEST) ? plan.footprint().depth() : plan.footprint().width();
		int rotD = (facing == Facing.EAST || facing == Facing.WEST) ? plan.footprint().width() : plan.footprint().depth();
		BlockCoord origin = computeBuildOrigin(source, level, rotW, rotD);

		ServerPlayer player = source.getPlayer();
		if (player != null) {
			PendingPreview preview = PLACEMENT_MANAGER.sendBlueprintPreview(player, origin, facing, blueprint);
			source.sendSuccess(
					() -> Component.literal(String.format(
							"Compiled template '%s' (%d blocks, biome %s) -> preview %s",
							plan.name(), blueprint.totalBlocks(), biomeId, preview.planId())),
					false);
		} else {
			BatchId batchId = PLACEMENT_MANAGER.enqueueBlueprint(level, origin, facing, templateName, blueprint);
			source.sendSuccess(
					() -> Component.literal(String.format(
							"Compiled and queued template '%s' (%d blocks, biome %s) [%s]",
							plan.name(), blueprint.totalBlocks(), biomeId, batchId.id())),
					false);
		}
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

	private static BlockCoord computeBuildOrigin(CommandSourceStack source, ServerLevel level, int width, int depth) {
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
			case WEST -> basePos.getX() - (width + 3);
			default -> basePos.getX() - (width / 2);
		};
		int originZ = switch (facing) {
			case SOUTH -> basePos.getZ() + 4;
			case NORTH -> basePos.getZ() - (depth + 3);
			default -> basePos.getZ() - (depth / 2);
		};
		return new BlockCoord(originX, originY, originZ);
	}
}
