package dev.you.aibuilder;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.you.aibuilder.compile.Blueprint;
import dev.you.aibuilder.compile.Facing;
import dev.you.aibuilder.compile.Palettes;
import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.compile.PlanCompiler;
import dev.you.aibuilder.config.AiBuilderConfig;
import dev.you.aibuilder.llm.LlmLog;
import dev.you.aibuilder.llm.OllamaBackend;
import dev.you.aibuilder.llm.PlanPipeline;
import dev.you.aibuilder.llm.PlanPipeline.UniquePlanResult;
import dev.you.aibuilder.llm.SiteContext;
import dev.you.aibuilder.llm.SiteContext.PaletteSummary;
import dev.you.aibuilder.llm.SiteContext.PlotSummary;
import dev.you.aibuilder.mc.ChatbotManager;
import dev.you.aibuilder.mc.PlacementManager;
import dev.you.aibuilder.mc.ScoutManager;
import dev.you.aibuilder.mc.ScoutManager.ScoutedContext;
import dev.you.aibuilder.net.AiBuilderPackets;
import dev.you.aibuilder.place.BatchId;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.DebugHouse;
import dev.you.aibuilder.place.PendingPreviewStore.PendingPreview;
import dev.you.aibuilder.place.UndoStack;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.BuildVariation;
import dev.you.aibuilder.plan.PlanValidator;
import dev.you.aibuilder.plan.TemplateLibrary;
import dev.you.aibuilder.scout.Plot;
import dev.you.aibuilder.scout.SiteSampler;
import dev.you.aibuilder.scout.StructureLocator;
import dev.you.aibuilder.scout.TerrainAdapter;
import dev.you.aibuilder.seed.SeedQueryValidator;
import dev.you.aibuilder.seed.SeedResult;
import dev.you.aibuilder.seed.SeedSearch;
import dev.you.aibuilder.seed.SeedSearchPipeline;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class AiBuilderMod implements ModInitializer {
	public static final String MOD_ID = "aibuilder";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static final PlacementManager PLACEMENT_MANAGER = new PlacementManager();
	private static final LlmLog LLM_LOG = new LlmLog();
	private static final OllamaBackend OLLAMA_BACKEND = new OllamaBackend();

	private static ExecutorService llmExecutor = newLlmExecutor();
	private static final ScoutManager SCOUT_MANAGER = new ScoutManager(newLlmExecutor());
	private static final java.util.Map<java.util.UUID, SeedSearch> ACTIVE_SEED_SEARCHES = new java.util.concurrent.ConcurrentHashMap<>();
	private static volatile boolean debugEnabled = false;
	private static volatile String lastDebugPlanJson = null;
	private static volatile String lastDebugValidation = null;
	private static volatile AiBuilderConfig config = AiBuilderConfig.defaults();

	@Override
	public void onInitialize() {
		AiBuilderPackets.registerTypes();
		verifyPaletteBlocks();
		try {
			config = AiBuilderConfig.loadOrCreate(AiBuilderConfig.DEFAULT_PATH);
			applyConfig(config);
		} catch (Exception e) {
			LOGGER.warn("Failed to load config on startup, using defaults: {}", e.getMessage());
		}

		ServerPlayNetworking.registerGlobalReceiver(
				AiBuilderPackets.PlanRequestPayload.TYPE,
				(payload, context) -> handlePlanRequestPacket(context.player(), payload));
		ServerPlayNetworking.registerGlobalReceiver(
				AiBuilderPackets.ConfirmBuildPayload.TYPE,
				(payload, context) -> PLACEMENT_MANAGER.handleConfirmBuild(context.player(), payload.planId()));
		ServerPlayNetworking.registerGlobalReceiver(
				AiBuilderPackets.CancelBuildPayload.TYPE,
				(payload, context) -> PLACEMENT_MANAGER.handleCancelBuild(context.player(), payload.planId()));
		ServerPlayNetworking.registerGlobalReceiver(
				AiBuilderPackets.RecompilePlanPayload.TYPE,
				(payload, context) -> PLACEMENT_MANAGER.handleRecompilePlan(
						context.player(), payload,
						new PlanValidator(blockRegistry(), Palettes.allKnownBlocks(), config.build().maxBlocksPerPlan())));
		ServerPlayNetworking.registerGlobalReceiver(
				AiBuilderPackets.UndoRequestPayload.TYPE,
				(payload, context) -> handleUndoPacket(context.player()));
		ServerPlayNetworking.registerGlobalReceiver(
				AiBuilderPackets.ScoutRequestPayload.TYPE,
				(payload, context) -> {
					ServerPlayer player = context.player();
					int radius = Math.min(config.scout().maxRadius(), Math.max(24, payload.radius()));
					SCOUT_MANAGER.startScout(player.createCommandSourceStack(), player.serverLevel(), player, radius);
				});
		ServerPlayNetworking.registerGlobalReceiver(
				AiBuilderPackets.SeedSearchRequestPayload.TYPE,
				(payload, context) -> {
					ServerPlayer player = context.player();
					startAsyncSeedSearch(player.createCommandSourceStack(), player, payload.queryText(), payload.count());
				});
		ServerPlayNetworking.registerGlobalReceiver(
				AiBuilderPackets.SuggestionAcceptPayload.TYPE,
				(payload, context) -> PLACEMENT_MANAGER.handleAcceptSuggestion(context.player(), payload));
		ServerPlayNetworking.registerGlobalReceiver(
				AiBuilderPackets.ChatbotRequestPayload.TYPE,
				(payload, context) -> {
					ensureLlmExecutor();
					ChatbotManager.handleChatMessage(
							context.server(),
							context.player(),
							payload.message(),
							OLLAMA_BACKEND,
							PLACEMENT_MANAGER,
							new PlanValidator(blockRegistry(), Palettes.allKnownBlocks(), config.build().maxBlocksPerPlan()),
							LLM_LOG,
							llmExecutor);
				});
		ServerPlayNetworking.registerGlobalReceiver(
				AiBuilderPackets.InventoryActionPayload.TYPE,
				(payload, context) -> handleInventoryAction(context.player(), payload.action()));

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
				ServerPlayNetworking.send(handler.getPlayer(), toConfigSyncPayload(config)));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			java.util.UUID pid = handler.getPlayer().getUUID();
			PLACEMENT_MANAGER.clearPlayerPreview(pid);
			SCOUT_MANAGER.clearPlayer(pid);
			SeedSearch active = ACTIVE_SEED_SEARCHES.remove(pid);
			if (active != null) active.cancel();
		});
		ServerTickEvents.END_WORLD_TICK.register(level -> {
			PLACEMENT_MANAGER.onEndWorldTick(level);
			SCOUT_MANAGER.onEndWorldTick(level);
		});
		ServerLifecycleEvents.SERVER_STARTING.register(server -> ensureLlmExecutor());
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			PLACEMENT_MANAGER.reset();
			SCOUT_MANAGER.reset();
			ACTIVE_SEED_SEARCHES.values().forEach(SeedSearch::cancel);
			ACTIVE_SEED_SEARCHES.clear();
			shutdownLlmExecutor();
		});

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
				dispatcher.register(Commands.literal("ai")
						.requires(AiBuilderMod::canUseBuilder)
						.then(Commands.literal("test").executes(AiBuilderMod::handleTestCommand))
						.then(Commands.literal("preview").executes(AiBuilderMod::handlePreviewCommand))
						.then(Commands.literal("compile")
								.then(Commands.argument("template", StringArgumentType.word())
										.executes(AiBuilderMod::handleCompileCommand)))
						.then(Commands.literal("scout")
								.executes(ctx -> {
									CommandSourceStack src = ctx.getSource();
									SCOUT_MANAGER.startScout(src, src.getLevel(), src.getPlayer(), config.scout().defaultRadius());
									return Command.SINGLE_SUCCESS;
								})
								.then(Commands.argument("radius", IntegerArgumentType.integer(24, SiteSampler.MAX_RADIUS))
										.executes(ctx -> {
											CommandSourceStack src = ctx.getSource();
											int r = Math.min(config.scout().maxRadius(), IntegerArgumentType.getInteger(ctx, "radius"));
											SCOUT_MANAGER.startScout(src, src.getLevel(), src.getPlayer(), r);
											return Command.SINGLE_SUCCESS;
										})))
						.then(Commands.literal("build")
								.then(Commands.argument("description", StringArgumentType.greedyString())
										.executes(AiBuilderMod::handleBuildCommand)))
						.then(Commands.literal("seeds")
								.then(Commands.argument("query", StringArgumentType.greedyString())
										.executes(AiBuilderMod::handleSeedsCommand)))
						.then(Commands.literal("debug").executes(AiBuilderMod::handleDebugCommand))
						.then(Commands.literal("undo").executes(AiBuilderMod::handleUndoCommand))
						.then(Commands.literal("kit").executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayer();
							if (p != null) {
								handleInventoryAction(p, "give_used_blocks");
							}
							return Command.SINGLE_SUCCESS;
						}))
						.then(Commands.literal("clearinv").executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayer();
							if (p != null) {
								handleInventoryAction(p, "clear_inventory");
							}
							return Command.SINGLE_SUCCESS;
						}))
						.then(Commands.literal("config")
								.then(Commands.literal("reload").executes(AiBuilderMod::handleConfigReloadCommand)))));
		LOGGER.info("Minecraft AI Builder initialized (common/server).");
	}

	private static ExecutorService newLlmExecutor() {
		AtomicInteger idx = new AtomicInteger(1);
		return Executors.newFixedThreadPool(2, r -> {
			Thread t = new Thread(r, "aibuilder-llm-" + idx.getAndIncrement());
			t.setDaemon(true);
			return t;
		});
	}

	private static synchronized void ensureLlmExecutor() {
		if (llmExecutor == null || llmExecutor.isShutdown()) {
			llmExecutor = newLlmExecutor();
		}
	}

	private static synchronized void shutdownLlmExecutor() {
		if (llmExecutor != null) {
			llmExecutor.shutdownNow();
			llmExecutor = null;
		}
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

	private static void handlePlanRequestPacket(ServerPlayer player, AiBuilderPackets.PlanRequestPayload payload) {
		if (payload.description() == null || payload.description().isBlank()) {
			player.sendSystemMessage(Component.literal("Please enter a build description."));
			return;
		}
		Plot selectedPlot = SCOUT_MANAGER.getPlotForPlayer(player.getUUID(), payload.plotId()).orElse(null);
		StructureLocator locator = SCOUT_MANAGER.getContextForPlayer(player.getUUID())
				.map(ScoutedContext::structures)
				.orElse(null);
		startAsyncBuild(
				player.createCommandSourceStack(),
				player.serverLevel(),
				player,
				payload.description(),
				selectedPlot,
				locator,
				payload.hintWidth() >= 5 ? payload.hintWidth() : 15,
				payload.hintDepth() >= 5 ? payload.hintDepth() : 13);
	}

	private static void handleUndoPacket(ServerPlayer player) {
		Optional<UndoStack.UndoResult> result = PLACEMENT_MANAGER.undoLast(player.server);
		if (result.isEmpty()) {
			player.sendSystemMessage(Component.literal("Nothing to undo."));
			return;
		}
		UndoStack.UndoResult undoResult = result.get();
		player.sendSystemMessage(Component.literal(String.format(
				"Undid %s: restored %d blocks.", undoResult.id().id(), undoResult.restoredCount())));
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
			String note = "Compiled template '" + plan.name() + "' (" + blueprint.totalBlocks() + " blocks)";
			PendingPreview preview = PLACEMENT_MANAGER.sendBlueprintPreview(
					player, origin, facing, biomeId, plan, blueprint, note);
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

	private static int handleBuildCommand(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		String description = StringArgumentType.getString(ctx, "description");
		ServerPlayer player = source.getPlayer();
		Plot bestPlot = null;
		StructureLocator locator = null;
		if (player != null) {
			Optional<ScoutedContext> scouted = SCOUT_MANAGER.getContextForPlayer(player.getUUID());
			if (scouted.isPresent() && !scouted.get().plots().isEmpty()) {
				bestPlot = scouted.get().plots().getFirst();
				locator = scouted.get().structures();
			}
		}
		startAsyncBuild(
				source,
				source.getLevel(),
				player,
				description,
				bestPlot,
				locator,
				config.scout().plotWidth(),
				config.scout().plotDepth());
		return Command.SINGLE_SUCCESS;
	}

	private static int handleSeedsCommand(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		String query = StringArgumentType.getString(ctx, "query");
		startAsyncSeedSearch(source, source.getPlayer(), query, config.seed().searchCount());
		return Command.SINGLE_SUCCESS;
	}

	private static void startAsyncSeedSearch(
			CommandSourceStack source,
			ServerPlayer player,
			String queryText,
			long count) {
		if (queryText == null || queryText.isBlank()) {
			source.sendFailure(Component.literal("Please provide a seed description."));
			return;
		}
		MinecraftServer server = source.getServer();
		java.util.UUID key = player != null ? player.getUUID() : new java.util.UUID(0L, 0L);
		SeedSearch prev = ACTIVE_SEED_SEARCHES.remove(key);
		if (prev != null) {
			prev.cancel();
		}
		if ("cancel".equalsIgnoreCase(queryText.trim())) {
			source.sendSuccess(() -> Component.literal("Cancelled active seed search."), false);
			if (player != null) {
				ServerPlayNetworking.send(player, new AiBuilderPackets.SeedResultPayload(
						SeedQueryValidator.PINNED_MC_VERSION, "Seed search cancelled.", true, List.of()));
			}
			return;
		}

		SeedSearch search = resolveConfiguredSeedSearch();
		ACTIVE_SEED_SEARCHES.put(key, search);
		long effectiveCount = count > 0 ? Math.min(20_000_000L, count) : config.seed().searchCount();
		String startMsg = "Searching " + effectiveCount + " MC " + SeedQueryValidator.PINNED_MC_VERSION + " seeds for '" + queryText + "'...";
		source.sendSuccess(() -> Component.literal(startMsg), false);
		if (player != null) {
			ServerPlayNetworking.send(player, new AiBuilderPackets.SeedResultPayload(
					SeedQueryValidator.PINNED_MC_VERSION, startMsg, false, List.of()));
		}

		SeedSearchPipeline pipeline = new SeedSearchPipeline(
				OLLAMA_BACKEND, search, LLM_LOG, OLLAMA_BACKEND.config().model());
		ensureLlmExecutor();
		llmExecutor.submit(() -> {
			try {
				SeedSearchPipeline.SearchOutcome outcome = pipeline.run(
						queryText, 1L, effectiveCount, 4, 5, null);
				server.execute(() -> {
					ACTIVE_SEED_SEARCHES.remove(key, search);
					List<AiBuilderPackets.SeedEntryDto> dtos = outcome.topResults().stream()
							.map(r -> new AiBuilderPackets.SeedEntryDto(
									r.seed(), r.score(), r.mcVersion(),
									r.spawn().x(), r.spawn().z(),
									r.hitsSummary(), r.pitch()))
							.toList();
					if (player != null && !player.hasDisconnected()) {
						ServerPlayNetworking.send(player, new AiBuilderPackets.SeedResultPayload(
								SeedQueryValidator.PINNED_MC_VERSION, outcome.note(), true, dtos));
						player.sendSystemMessage(Component.literal(outcome.note()));
						for (SeedResult r : outcome.topResults()) {
							player.sendSystemMessage(Component.literal(String.format(
									" Seed %d (MC %s, score %.2f) | spawn(%d,%d) | %s — %s",
									r.seed(), r.mcVersion(), r.score(),
									r.spawn().x(), r.spawn().z(), r.hitsSummary(), r.pitch())));
						}
					} else if (player == null) {
						source.sendSuccess(() -> Component.literal(outcome.note()), false);
						for (SeedResult r : outcome.topResults()) {
							source.sendSuccess(() -> Component.literal(String.format(
									" Seed %d (MC %s, score %.2f) | spawn(%d,%d) | %s — %s",
									r.seed(), r.mcVersion(), r.score(),
									r.spawn().x(), r.spawn().z(), r.hitsSummary(), r.pitch())), false);
						}
					}
				});
			} catch (Exception e) {
				server.execute(() -> {
					ACTIVE_SEED_SEARCHES.remove(key, search);
					String err = "Seed search failed: " + e.getMessage();
					source.sendFailure(Component.literal(err));
					if (player != null && !player.hasDisconnected()) {
						ServerPlayNetworking.send(player, new AiBuilderPackets.SeedResultPayload(
								SeedQueryValidator.PINNED_MC_VERSION, err, true, List.of()));
					}
				});
			}
		});
	}

	private static void startAsyncBuild(
			CommandSourceStack source,
			ServerLevel level,
			ServerPlayer player,
			String description,
			Plot selectedPlot,
			StructureLocator locator,
			int plotWidth,
			int plotDepth) {
		MinecraftServer server = level.getServer();
		BlockPos refPos = player != null ? player.blockPosition() : BlockPos.containing(source.getPosition());
		Direction playerDir = player != null ? player.getDirection() : Direction.SOUTH;
		BlockPos plotCenter = selectedPlot != null
				? new BlockPos(
						selectedPlot.origin().x() + selectedPlot.width() / 2,
						selectedPlot.origin().y(),
						selectedPlot.origin().z() + selectedPlot.depth() / 2)
				: refPos.relative(playerDir, 10);

		String biomeId = selectedPlot != null
				? selectedPlot.biomeId()
				: level.getBiome(plotCenter).unwrapKey().map(k -> k.location().toString()).orElse("minecraft:plains");
		SiteContext site = selectedPlot != null
				? TerrainAdapter.toSiteContext(selectedPlot, locator, level.isDay() ? "day" : "night", description)
				: sampleQuickSiteContext(level, plotCenter, biomeId, description, plotWidth, plotDepth);
		Facing facing = selectedPlot != null
				? selectedPlot.recommendedFacing()
				: Facing.fromName(playerDir.getName());
		int baseY = selectedPlot != null
				? selectedPlot.origin().y()
				: Math.max(level.getMinBuildHeight() + 1,
						player != null ? refPos.getY() - 1 : level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, plotCenter.getX(), plotCenter.getZ()) - 1);

		String statusMsg = "Planning '" + description + "' with local LLM (" + OLLAMA_BACKEND.config().model() + ")...";
		source.sendSuccess(() -> Component.literal(statusMsg), false);
		if (player != null) {
			ServerPlayNetworking.send(player, new AiBuilderPackets.BuildProgressPayload(
					"", "PLANNING_STATUS", -1, 0, 0, statusMsg));
		}

		PlanValidator validator = new PlanValidator(
				blockRegistry(), Palettes.allKnownBlocks(), config.build().maxBlocksPerPlan());
		PlanPipeline pipeline = new PlanPipeline(OLLAMA_BACKEND, validator, LLM_LOG, OLLAMA_BACKEND.config().model());
		long executionSeed = BuildVariation.nextExecutionSeed();
		double minUniqueness = config.build().minUniquenessRatio();
		int[] siteHeights = selectedPlot != null ? selectedPlot.relativeHeights() : null;
		ensureLlmExecutor();
		llmExecutor.submit(() -> {
			UniquePlanResult result = pipeline.generateUnique(
					description, site, biomeId, siteHeights, executionSeed, minUniqueness);
			server.execute(() -> {
				lastDebugPlanJson = result.rawJson();
				lastDebugValidation = result.validation().valid()
						? "VALID (warnings: " + result.validation().warnings() + ")"
						: "INVALID: " + result.validation().formatErrors();

				BuildPlan plan = TerrainAdapter.adaptPlan(result.plan(), selectedPlot);
				Blueprint blueprint = PlanCompiler.compile(plan, biomeId, siteHeights, result.designSeed());
				BlockCoord origin;
				if (selectedPlot != null) {
					origin = selectedPlot.origin();
				} else {
					int rotW = (facing == Facing.EAST || facing == Facing.WEST) ? plan.footprint().depth() : plan.footprint().width();
					int rotD = (facing == Facing.EAST || facing == Facing.WEST) ? plan.footprint().width() : plan.footprint().depth();
					origin = new BlockCoord(plotCenter.getX() - rotW / 2, baseY, plotCenter.getZ() - rotD / 2);
				}

				if (player != null && !player.hasDisconnected()) {
					player.sendSystemMessage(Component.literal(result.summaryMessage()));
					if (debugEnabled) {
						player.sendSystemMessage(Component.literal("[Debug] Validation: " + lastDebugValidation));
						player.sendSystemMessage(Component.literal("[Debug] Plan JSON: " + lastDebugPlanJson));
					}
					PLACEMENT_MANAGER.sendBlueprintPreview(
							player, origin, facing, biomeId, plan, blueprint, result.summaryMessage(), result.designSeed());
				} else if (player == null) {
					BatchId batchId = PLACEMENT_MANAGER.enqueueBlueprint(level, origin, facing, "ai_build", blueprint);
					source.sendSuccess(
							() -> Component.literal(result.summaryMessage() + " Queued " + blueprint.totalBlocks() + " blocks [" + batchId.id() + "]."),
							false);
					if (debugEnabled) {
						LOGGER.info("[Debug] Validation: {}", lastDebugValidation);
						LOGGER.info("[Debug] Plan JSON: {}", lastDebugPlanJson);
					}
				}
			});
		});
	}

	private static int handleDebugCommand(CommandContext<CommandSourceStack> ctx) {
		debugEnabled = !debugEnabled;
		CommandSourceStack source = ctx.getSource();
		source.sendSuccess(() -> Component.literal("AI Builder debug mode: " + (debugEnabled ? "ON" : "OFF")), false);
		if (lastDebugPlanJson != null) {
			source.sendSuccess(() -> Component.literal("Last validation: " + lastDebugValidation), false);
			source.sendSuccess(() -> Component.literal("Last plan JSON:\n" + lastDebugPlanJson), false);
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

	private static SiteContext sampleQuickSiteContext(
			ServerLevel level, BlockPos center, String biomeId, String userRequest, int plotWidth, int plotDepth) {
		int minH = Integer.MAX_VALUE;
		int maxH = Integer.MIN_VALUE;
		int sumH = 0;
		int samples = 0;
		for (int dx = -6; dx <= 6; dx += 6) {
			for (int dz = -6; dz <= 6; dz += 6) {
				int x = center.getX() + dx;
				int z = center.getZ() + dz;
				if (level.isLoaded(new BlockPos(x, center.getY(), z))) {
					int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
					minH = Math.min(minH, h);
					maxH = Math.max(maxH, h);
					sumH += h;
					samples++;
				}
			}
		}
		int slope = samples > 0 ? (maxH - minH) : 0;
		int meanH = samples > 0 ? (sumH / samples) : center.getY();
		String terrain;
		if (biomeId.contains("swamp") || biomeId.contains("mangrove")) {
			terrain = "wetland";
		} else if (meanH >= 120 || slope > 18) {
			terrain = "mountain";
		} else if (slope > 7) {
			terrain = "gentle_hill";
		} else {
			terrain = "plains";
		}

		BiomePalette palette = Palettes.forBiome(biomeId, null);
		PaletteSummary paletteSummary = new PaletteSummary(
				List.of(stripNs(palette.walls()), stripNs(palette.corners())),
				stripNs(palette.roof()),
				stripNs(palette.foundation()));
		return new SiteContext(
				stripNs(biomeId),
				terrain,
				new PlotSummary(plotWidth, plotDepth, slope),
				List.of(),
				level.isDay() ? "day" : "night",
				paletteSummary,
				userRequest);
	}

	private static String stripNs(String id) {
		int colon = id.indexOf(':');
		return colon >= 0 ? id.substring(colon + 1) : id;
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

	private static void handleInventoryAction(ServerPlayer player, String action) {
		if (player == null || action == null) {
			return;
		}
		if ("give_used_blocks".equalsIgnoreCase(action)) {
			int stacks = PLACEMENT_MANAGER.giveUsedBlocksToPlayer(player);
			if (stacks > 0) {
				player.sendSystemMessage(Component.literal(
						"Added " + stacks + " stack(s) of used build blocks to your inventory."));
			} else {
				player.sendSystemMessage(Component.literal(
						"No active or completed AI build found yet to copy blocks from."));
			}
		} else if ("clear_inventory".equalsIgnoreCase(action)) {
			PLACEMENT_MANAGER.clearPlayerInventory(player);
			player.sendSystemMessage(Component.literal("Cleared your inventory."));
		}
	}

	private static int handleConfigReloadCommand(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		try {
			AiBuilderConfig loaded = AiBuilderConfig.loadOrCreate(AiBuilderConfig.DEFAULT_PATH);
			config = loaded;
			applyConfig(loaded);
			AiBuilderPackets.ConfigSyncPayload syncPayload = toConfigSyncPayload(loaded);
			for (ServerPlayer player : source.getServer().getPlayerList().getPlayers()) {
				ServerPlayNetworking.send(player, syncPayload);
			}
			source.sendSuccess(() -> Component.literal(String.format(
					"Reloaded config/aibuilder.json (model=%s, blocksPerTick=%d, minUniqueness=%.0f%%, autocomplete=%s).",
					loaded.ollama().model(),
					loaded.build().blocksPerTick(),
					loaded.build().minUniquenessRatio() * 100.0,
					loaded.autocomplete().enabled() ? "ON" : "OFF")), false);
			return Command.SINGLE_SUCCESS;
		} catch (Exception e) {
			LOGGER.warn("Failed to reload config/aibuilder.json: {}", e.getMessage());
			source.sendFailure(Component.literal("Failed to reload config/aibuilder.json: " + e.getMessage()));
			return 0;
		}
	}

	private static void applyConfig(AiBuilderConfig cfg) {
		OLLAMA_BACKEND.updateConfig(cfg.toOllamaConfig());
		PLACEMENT_MANAGER.setBlocksPerTick(cfg.build().blocksPerTick());
	}

	private static SeedSearch resolveConfiguredSeedSearch() {
		String configured = config.seed().cliPath();
		if (configured == null || configured.isBlank()
				|| SeedSearch.DEFAULT_CLI_RELATIVE.equals(configured)) {
			return new SeedSearch();
		}
		return new SeedSearch(java.nio.file.Path.of(configured));
	}

	private static AiBuilderPackets.ConfigSyncPayload toConfigSyncPayload(AiBuilderConfig cfg) {
		return new AiBuilderPackets.ConfigSyncPayload(
				cfg.ollama().url(),
				cfg.ollama().model(),
				cfg.ollama().planTimeoutSec(),
				cfg.ollama().intentTimeoutSec(),
				cfg.ollama().temperature(),
				cfg.ollama().numCtx(),
				cfg.autocomplete().enabled(),
				cfg.autocomplete().minConfidence(),
				cfg.autocomplete().debounceMs(),
				cfg.autocomplete().idleIntentMs(),
				cfg.autocomplete().caps().column(),
				cfg.autocomplete().caps().row(),
				cfg.autocomplete().caps().layer(),
				cfg.autocomplete().caps().section(),
				cfg.render().ghostAlpha(),
				cfg.render().maxDistance());
	}
}
