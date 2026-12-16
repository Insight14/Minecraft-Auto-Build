package dev.you.aibuilder;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.you.aibuilder.config.AiBuilderConfig;
import dev.you.aibuilder.llm.BuildIntent;
import dev.you.aibuilder.llm.OllamaBackend;
import dev.you.aibuilder.mc.ClientWorldQuery;
import dev.you.aibuilder.net.AiBuilderPackets.BuildProgressPayload;
import dev.you.aibuilder.net.AiBuilderPackets.CancelBuildPayload;
import dev.you.aibuilder.net.AiBuilderPackets.ChatbotRequestPayload;
import dev.you.aibuilder.net.AiBuilderPackets.ChatbotResponsePayload;
import dev.you.aibuilder.net.AiBuilderPackets.ClearPreviewPayload;
import dev.you.aibuilder.net.AiBuilderPackets.ConfigSyncPayload;
import dev.you.aibuilder.net.AiBuilderPackets.ConfirmBuildPayload;
import dev.you.aibuilder.net.AiBuilderPackets.InventoryActionPayload;
import dev.you.aibuilder.net.AiBuilderPackets.PlanPreviewPayload;
import dev.you.aibuilder.net.AiBuilderPackets.PlanRequestPayload;
import dev.you.aibuilder.net.AiBuilderPackets.PlotInfo;
import dev.you.aibuilder.net.AiBuilderPackets.RecompilePlanPayload;
import dev.you.aibuilder.net.AiBuilderPackets.ScoutRequestPayload;
import dev.you.aibuilder.net.AiBuilderPackets.ScoutResultPayload;
import dev.you.aibuilder.net.AiBuilderPackets.SeedResultPayload;
import dev.you.aibuilder.net.AiBuilderPackets.SeedSearchRequestPayload;
import dev.you.aibuilder.net.AiBuilderPackets.SuggestionAcceptPayload;
import dev.you.aibuilder.net.AiBuilderPackets.UndoRequestPayload;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.render.GhostBounds;
import dev.you.aibuilder.render.GhostEntry;
import dev.you.aibuilder.render.GhostOwner;
import dev.you.aibuilder.render.GhostRenderer;
import dev.you.aibuilder.render.GhostSet;
import dev.you.aibuilder.render.GhostTint;
import dev.you.aibuilder.render.WorldGhostRenderer;
import dev.you.aibuilder.track.IntentInferer;
import dev.you.aibuilder.track.PlacementTracker;
import dev.you.aibuilder.track.ScopeLevel;
import dev.you.aibuilder.track.Suggestion;
import dev.you.aibuilder.track.SuggestionEngine;
import dev.you.aibuilder.ui.AgentScreen;
import dev.you.aibuilder.ui.AgentSessionState;
import dev.you.aibuilder.ui.ChatbotScreen;
import dev.you.aibuilder.ui.ProgressHud;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

public class AiBuilderClient implements ClientModInitializer {
	private record PendingPlacementWatch(BlockPos pos, String priorState, long expiresAtMs) {
	}

	private static final float DEFAULT_GHOST_ALPHA = 0.42F;
	private static final String KEY_CATEGORY = "category.aibuilder";
	private static final long WATCH_TIMEOUT_MS = 250L;

	private static final WorldGhostRenderer WORLD_GHOST_RENDERER = new WorldGhostRenderer();
	private static final AgentSessionState SESSION_STATE = new AgentSessionState();
	private static final ProgressHud PROGRESS_HUD = new ProgressHud(SESSION_STATE);
	private static final PlacementTracker PLACEMENT_TRACKER = new PlacementTracker();
	private static final SuggestionEngine SUGGESTION_ENGINE = new SuggestionEngine(PLACEMENT_TRACKER);
	private static final OllamaBackend CLIENT_OLLAMA_BACKEND = new OllamaBackend();
	private static final IntentInferer INTENT_INFERER = new IntentInferer(CLIENT_OLLAMA_BACKEND);
	private static final List<PendingPlacementWatch> PENDING_WATCHES = new ArrayList<>();

	private static String renderedSuggestionId = null;
	private static volatile float configuredGhostAlpha = DEFAULT_GHOST_ALPHA;

	private static KeyMapping openAgentKey;
	private static KeyMapping undoKey;
	private static KeyMapping acceptSuggestionKey;
	private static KeyMapping dismissSuggestionKey;
	private static KeyMapping shrinkScopeKey;
	private static KeyMapping growScopeKey;
	private static KeyMapping toggleAutocompleteKey;

	public static GhostRenderer ghostRenderer() {
		return WORLD_GHOST_RENDERER;
	}

	public static AgentSessionState sessionState() {
		return SESSION_STATE;
	}

	public static SuggestionEngine suggestionEngine() {
		return SUGGESTION_ENGINE;
	}

	public static IntentInferer intentInferer() {
		return INTENT_INFERER;
	}

	@Override
	public void onInitializeClient() {
		WORLD_GHOST_RENDERER.register();
		PROGRESS_HUD.register();
		try {
			AiBuilderConfig cfg = AiBuilderConfig.loadOrCreate(AiBuilderConfig.DEFAULT_PATH);
			applyClientConfig(
					cfg.toOllamaConfig(),
					cfg.autocomplete().enabled(),
					cfg.autocomplete().minConfidence(),
					cfg.autocomplete().debounceMs(),
					cfg.autocomplete().idleIntentMs(),
					new ScopeLevel.ScopeCaps(
							cfg.autocomplete().caps().column(),
							cfg.autocomplete().caps().row(),
							cfg.autocomplete().caps().layer(),
							cfg.autocomplete().caps().section()),
					cfg.render().ghostAlpha(),
					cfg.render().maxDistance());
		} catch (Exception e) {
			AiBuilderMod.LOGGER.warn("Client config load skipped: {}", e.getMessage());
		}

		openAgentKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.aibuilder.open_agent", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, KEY_CATEGORY));
		undoKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.aibuilder.undo", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U, KEY_CATEGORY));
		acceptSuggestionKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.aibuilder.accept_suggestion", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_P, KEY_CATEGORY));
		dismissSuggestionKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.aibuilder.dismiss_suggestion", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_O, KEY_CATEGORY));
		shrinkScopeKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.aibuilder.shrink_scope", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_BRACKET, KEY_CATEGORY));
		growScopeKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.aibuilder.grow_scope", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_BRACKET, KEY_CATEGORY));
		toggleAutocompleteKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.aibuilder.toggle_autocomplete", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, KEY_CATEGORY));

		UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
			if (!world.isClientSide || player.isSpectator()) {
				return InteractionResult.PASS;
			}
			Minecraft mc = Minecraft.getInstance();
			if (mc.player != player || !(player.getItemInHand(hand).getItem() instanceof BlockItem)) {
				return InteractionResult.PASS;
			}
			long expires = System.currentTimeMillis() + WATCH_TIMEOUT_MS;
			BlockPos hitPos = hitResult.getBlockPos();
			BlockPos adjPos = hitPos.relative(hitResult.getDirection());
			registerPlacementWatch(world, hitPos, expires);
			registerPlacementWatch(world, adjPos, expires);
			return InteractionResult.PASS;
		});

		AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) -> {
			if (world.isClientSide && Minecraft.getInstance().player == player && !player.isSpectator()) {
				SUGGESTION_ENGINE.onBreakStarted(new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
				INTENT_INFERER.onStructureChanged();
				clearSuggestionGhostIfOwned();
				SESSION_STATE.updateAutocomplete(
						SUGGESTION_ENGINE.isEnabled(),
						SUGGESTION_ENGINE.maxScope().displayName(),
						"",
						"",
						false);
			}
			return InteractionResult.PASS;
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			long nowMs = System.currentTimeMillis();
			flushPendingWatches(client, nowMs);

			while (openAgentKey.consumeClick()) {
				if (client.screen == null) {
					client.setScreen(new AgentScreen(SESSION_STATE));
				}
			}
			while (undoKey.consumeClick()) {
				if (client.player != null) {
					sendUndoRequest();
				}
			}
			while (acceptSuggestionKey.consumeClick()) {
				if (client.player != null) {
					acceptCurrentSuggestion();
				}
			}
			while (dismissSuggestionKey.consumeClick()) {
				if (client.player != null) {
					dismissCurrentSuggestion();
				}
			}
			while (shrinkScopeKey.consumeClick()) {
				if (client.level != null) {
					ScopeLevel next = SUGGESTION_ENGINE.shrinkScope(new ClientWorldQuery(client.level), nowMs);
					syncSuggestionGhostAndHud(SUGGESTION_ENGINE.activeSuggestion().orElse(null), true);
					if (client.player != null) {
						client.player.displayClientMessage(Component.literal("Autocomplete scope: " + next.displayName()), true);
					}
				}
			}
			while (growScopeKey.consumeClick()) {
				if (client.level != null) {
					ScopeLevel next = SUGGESTION_ENGINE.growScope(new ClientWorldQuery(client.level), nowMs);
					syncSuggestionGhostAndHud(SUGGESTION_ENGINE.activeSuggestion().orElse(null), true);
					if (client.player != null) {
						client.player.displayClientMessage(Component.literal("Autocomplete scope: " + next.displayName()), true);
					}
				}
			}
			while (toggleAutocompleteKey.consumeClick()) {
				boolean on = SUGGESTION_ENGINE.toggleEnabled();
				if (!on) {
					clearSuggestionGhostIfOwned();
				}
				syncSuggestionGhostAndHud(SUGGESTION_ENGINE.activeSuggestion().orElse(null), true);
				if (client.player != null) {
					client.player.displayClientMessage(Component.literal("Autocomplete: " + (on ? "ON" : "OFF")), true);
				}
			}

			if (client.level != null && client.player != null
					&& !SESSION_STATE.isPreviewReady()
					&& client.screen == null) {
				Vec3 pos = client.player.getEyePosition();
				Vec3 look = client.player.getLookAngle();
				Optional<Suggestion> suggestionOpt = SUGGESTION_ENGINE.tick(
						nowMs,
						new ClientWorldQuery(client.level),
						pos.x, pos.y, pos.z,
						look.x, look.y, look.z);
				syncSuggestionGhostAndHud(suggestionOpt.orElse(null), false);

				if (SUGGESTION_ENGINE.isEnabled()) {
					INTENT_INFERER.maybeTrigger(nowMs, PLACEMENT_TRACKER, suggestionOpt, intent ->
							client.execute(() -> handleInferredIntent(client, intent)));
				}
			}
		});

		ClientPlayNetworking.registerGlobalReceiver(PlanPreviewPayload.TYPE, (payload, context) ->
				context.client().execute(() -> handlePlanPreview(payload)));

		ClientPlayNetworking.registerGlobalReceiver(ClearPreviewPayload.TYPE, (payload, context) ->
				context.client().execute(() -> clearActivePreview(payload.planId())));

		ClientPlayNetworking.registerGlobalReceiver(BuildProgressPayload.TYPE, (payload, context) ->
				context.client().execute(() -> SESSION_STATE.onProgressEvent(
						payload.planId(),
						payload.eventType(),
						payload.stepIndex(),
						payload.blocksPlaced(),
						payload.blocksTotal(),
						payload.statusText())));

		ClientPlayNetworking.registerGlobalReceiver(ScoutResultPayload.TYPE, (payload, context) ->
				context.client().execute(() -> handleScoutResult(payload)));

		ClientPlayNetworking.registerGlobalReceiver(SeedResultPayload.TYPE, (payload, context) ->
				context.client().execute(() -> SESSION_STATE.onSeedSearchResult(
						payload.statusText(), payload.done(), payload.results())));

		ClientPlayNetworking.registerGlobalReceiver(ChatbotResponsePayload.TYPE, (payload, context) ->
				context.client().execute(() -> SESSION_STATE.onChatResponseReceived(payload.reply())));

		ClientPlayNetworking.registerGlobalReceiver(ConfigSyncPayload.TYPE, (payload, context) ->
				context.client().execute(() -> applyClientConfig(
						new OllamaBackend.Config(
								payload.ollamaUrl(),
								payload.ollamaModel(),
								payload.planTimeoutSec(),
								payload.intentTimeoutSec(),
								payload.temperature(),
								payload.numCtx()),
						payload.autoEnabled(),
						payload.autoMinConfidence(),
						payload.autoDebounceMs(),
						payload.autoIdleIntentMs(),
						new ScopeLevel.ScopeCaps(
								payload.capColumn(),
								payload.capRow(),
								payload.capLayer(),
								payload.capSection()),
						payload.ghostAlpha(),
						payload.maxRenderDistance())));

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			PENDING_WATCHES.clear();
			renderedSuggestionId = null;
			SUGGESTION_ENGINE.reset();
			INTENT_INFERER.reset();
			SESSION_STATE.reset();
			WORLD_GHOST_RENDERER.clear();
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			dispatcher.register(ClientCommandManager.literal("aiui")
					.executes(ctx -> {
						Minecraft.getInstance().execute(() ->
								Minecraft.getInstance().setScreen(new AgentScreen(SESSION_STATE)));
						return Command.SINGLE_SUCCESS;
					}));
			dispatcher.register(ClientCommandManager.literal("chatbot")
					.executes(ctx -> {
						Minecraft.getInstance().execute(() ->
								Minecraft.getInstance().setScreen(new ChatbotScreen(SESSION_STATE)));
						return Command.SINGLE_SUCCESS;
					})
					.then(ClientCommandManager.argument("message", StringArgumentType.greedyString())
							.executes(ctx -> {
								String msg = StringArgumentType.getString(ctx, "message");
								sendChatMessage(msg);
								return Command.SINGLE_SUCCESS;
							})));
			dispatcher.register(ClientCommandManager.literal("aiconfirm")
					.executes(ctx -> {
						if (!confirmActivePreview()) {
							ctx.getSource().sendError(Component.literal("No active preview to confirm."));
							return 0;
						}
						return Command.SINGLE_SUCCESS;
					}));
			dispatcher.register(ClientCommandManager.literal("aicancel")
					.executes(ctx -> {
						if (!cancelActiveOrPreview()) {
							ctx.getSource().sendError(Component.literal("No active preview or build to cancel."));
							return 0;
						}
						return Command.SINGLE_SUCCESS;
					}));
		});

		AiBuilderMod.LOGGER.info("Minecraft AI Builder initialized (client).");
	}

	public static void requestPlan(String description) {
		requestPlan(description, SESSION_STATE.targetWidth(), SESSION_STATE.targetDepth());
	}

	public static void requestPlan(String description, int hintWidth, int hintDepth) {
		SESSION_STATE.onPlanningStarted(description, "Planning '" + description + "'...");
		ClientPlayNetworking.send(new PlanRequestPayload(description, SESSION_STATE.selectedPlotId(), 96, hintWidth, hintDepth));
	}

	public static void sendChatMessage(String message) {
		if (message == null || message.isBlank()) {
			return;
		}
		SESSION_STATE.onChatMessageSent(message);
		ClientPlayNetworking.send(new ChatbotRequestPayload(message));
	}

	public static void sendInventoryAction(String action) {
		ClientPlayNetworking.send(new InventoryActionPayload(action));
	}

	public static void requestScout(int radius) {
		SESSION_STATE.onScoutStarted(radius);
		ClientPlayNetworking.send(new ScoutRequestPayload(radius));
	}

	public static void requestSeedSearch(String query) {
		SESSION_STATE.onSeedSearchStarted(query);
		ClientPlayNetworking.send(new SeedSearchRequestPayload(query, 200_000L));
	}

	private static void handleScoutResult(ScoutResultPayload payload) {
		SESSION_STATE.onScoutResult(payload.note(), payload.plots());
		List<GhostBounds> boxes = new ArrayList<>(payload.plots().size());
		for (PlotInfo p : payload.plots()) {
			boxes.add(new GhostBounds(
					p.origin().x(),
					p.origin().y(),
					p.origin().z(),
					p.origin().x() + p.width() - 1,
					p.origin().y() + 4,
					p.origin().z() + p.depth() - 1));
		}
		if (!boxes.isEmpty() && !SESSION_STATE.isPreviewReady()) {
			WORLD_GHOST_RENDERER.setGhosts(GhostSet.outlines(boxes, GhostTint.BLUE));
		}
	}

	public static void recompilePreview(String planId, int width, int depth, String roofStyle, String buildStyle) {
		ClientPlayNetworking.send(new RecompilePlanPayload(planId, width, depth, roofStyle, buildStyle));
	}

	public static boolean confirmActivePreview() {
		String planId = SESSION_STATE.activePlanId();
		if (planId == null || !SESSION_STATE.isPreviewReady()) {
			return false;
		}
		SESSION_STATE.onConfirmSent();
		WORLD_GHOST_RENDERER.clear();
		ClientPlayNetworking.send(new ConfirmBuildPayload(planId));
		return true;
	}

	public static boolean cancelActiveOrPreview() {
		String planId = SESSION_STATE.activePlanId();
		if (planId == null && !SESSION_STATE.isBuilding()) {
			return false;
		}
		WORLD_GHOST_RENDERER.clear();
		ClientPlayNetworking.send(new CancelBuildPayload(planId == null ? "" : planId));
		return true;
	}

	public static void sendUndoRequest() {
		ClientPlayNetworking.send(new UndoRequestPayload("last"));
	}

	private static void handlePlanPreview(PlanPreviewPayload payload) {
		if (payload.relativePlacements().isEmpty()) {
			clearActivePreview(payload.planId());
			return;
		}
		BlockCoord origin = payload.origin();
		List<GhostEntry> entries = new ArrayList<>(payload.relativePlacements().size());
		for (Placement p : payload.relativePlacements()) {
			BlockCoord worldPos = p.pos().offset(origin.x(), origin.y(), origin.z());
			entries.add(new GhostEntry(worldPos, p.stateSpec(), GhostOwner.PREVIEW, configuredGhostAlpha));
		}
		SESSION_STATE.onPreviewReceived(
				payload.planId(),
				payload.steps(),
				payload.planJson(),
				payload.statusNote(),
				entries.size());
		WORLD_GHOST_RENDERER.setGhosts(GhostSet.of(entries, GhostTint.GREEN));

		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null && !(mc.screen instanceof AgentScreen)) {
			MutableComponent confirmBtn = Component.literal(" [Confirm Build]")
					.withStyle(style -> style
							.withColor(ChatFormatting.GREEN)
							.withBold(true)
							.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/aiconfirm")));
			MutableComponent cancelBtn = Component.literal(" [Cancel]")
					.withStyle(style -> style
							.withColor(ChatFormatting.RED)
							.withBold(true)
							.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/aicancel")));
			MutableComponent msg = Component.literal(String.format(
					"Ghost preview %s ready (%d blocks).",
					payload.planId(), entries.size()))
					.append(confirmBtn)
					.append(cancelBtn);
			mc.player.displayClientMessage(msg, false);
		}
	}

	private static void clearActivePreview(String planId) {
		SESSION_STATE.onPreviewCleared(planId);
		WORLD_GHOST_RENDERER.clear();
	}

	private static void registerPlacementWatch(net.minecraft.world.level.Level world, BlockPos pos, long expiresAtMs) {
		if (world.isOutsideBuildHeight(pos)) {
			return;
		}
		String prior = BlockStateParser.serialize(world.getBlockState(pos));
		PENDING_WATCHES.add(new PendingPlacementWatch(pos.immutable(), prior, expiresAtMs));
	}

	private static void flushPendingWatches(Minecraft client, long nowMs) {
		ClientLevel level = client.level;
		if (level == null || PENDING_WATCHES.isEmpty()) {
			if (level == null) {
				PENDING_WATCHES.clear();
			}
			return;
		}
		Iterator<PendingPlacementWatch> it = PENDING_WATCHES.iterator();
		while (it.hasNext()) {
			PendingPlacementWatch w = it.next();
			if (nowMs > w.expiresAtMs()) {
				it.remove();
				continue;
			}
			if (level.isOutsideBuildHeight(w.pos()) || !level.isLoaded(w.pos())) {
				continue;
			}
			BlockState nowState = level.getBlockState(w.pos());
			if (nowState.isAir()) {
				continue;
			}
			String serialized = BlockStateParser.serialize(nowState);
			if (!serialized.equals(w.priorState())) {
				SUGGESTION_ENGINE.onLocalPlacement(
						new BlockCoord(w.pos().getX(), w.pos().getY(), w.pos().getZ()),
						serialized,
						nowMs);
				INTENT_INFERER.onStructureChanged();
				clearSuggestionGhostIfOwned();
				it.remove();
			}
		}
	}

	private static void handleInferredIntent(Minecraft client, BuildIntent intent) {
		if (client.level == null || client.player == null
				|| !SUGGESTION_ENGINE.isEnabled()
				|| SESSION_STATE.isPreviewReady()
				|| client.screen != null) {
			return;
		}
		long nowMs = System.currentTimeMillis();
		var bounds = PLACEMENT_TRACKER.activeStructureBounds(nowMs).orElse(null);
		SUGGESTION_ENGINE.setActiveIntent(intent, bounds, PLACEMENT_TRACKER.size());
		Optional<Suggestion> improved = SUGGESTION_ENGINE.evaluateNow(new ClientWorldQuery(client.level), nowMs);
		syncSuggestionGhostAndHud(improved.orElse(null), improved.isPresent());
	}

	private static void acceptCurrentSuggestion() {
		Optional<Suggestion> opt = SUGGESTION_ENGINE.consumeForAccept();
		if (opt.isEmpty()) {
			return;
		}
		Suggestion s = opt.get();
		clearSuggestionGhostIfOwned();
		SESSION_STATE.updateAutocomplete(
				SUGGESTION_ENGINE.isEnabled(),
				SUGGESTION_ENGINE.maxScope().displayName(),
				"",
				"",
				false);
		ClientPlayNetworking.send(new SuggestionAcceptPayload(s.id(), s.scope().name(), s.blocks()));
	}

	private static void dismissCurrentSuggestion() {
		SUGGESTION_ENGINE.dismiss();
		clearSuggestionGhostIfOwned();
		SESSION_STATE.updateAutocomplete(
				SUGGESTION_ENGINE.isEnabled(),
				SUGGESTION_ENGINE.maxScope().displayName(),
				"",
				"",
				false);
	}

	private static void syncSuggestionGhostAndHud(Suggestion suggestion, boolean touchNoticeTimestamp) {
		String label = suggestion == null ? "" : suggestion.label();
		String intentLabel = SUGGESTION_ENGINE.activeIntent()
				.filter(i -> i.kind() != null && !"other".equals(i.kind()))
				.map(i -> "AI: " + i.kind())
				.orElse("");
		SESSION_STATE.updateAutocomplete(
				SUGGESTION_ENGINE.isEnabled(),
				SUGGESTION_ENGINE.maxScope().displayName(),
				label,
				intentLabel,
				touchNoticeTimestamp);
		if (suggestion == null) {
			clearSuggestionGhostIfOwned();
			return;
		}
		if (suggestion.id().equals(renderedSuggestionId)) {
			return;
		}
		List<GhostEntry> entries = new ArrayList<>(suggestion.blocks().size());
		for (Placement p : suggestion.blocks()) {
			entries.add(new GhostEntry(p.pos(), p.stateSpec(), GhostOwner.SUGGESTION, configuredGhostAlpha));
		}
		WORLD_GHOST_RENDERER.setGhosts(GhostSet.of(entries, GhostTint.GREEN));
		renderedSuggestionId = suggestion.id();
	}

	private static void applyClientConfig(
			OllamaBackend.Config ollamaConfig,
			boolean autoEnabled,
			double autoMinConfidence,
			int autoDebounceMs,
			int autoIdleIntentMs,
			ScopeLevel.ScopeCaps caps,
			float ghostAlpha,
			int maxRenderDistance) {
		CLIENT_OLLAMA_BACKEND.updateConfig(ollamaConfig);
		SUGGESTION_ENGINE.configure(autoEnabled, autoMinConfidence, autoDebounceMs, caps);
		INTENT_INFERER.configure(autoIdleIntentMs, IntentInferer.DEFAULT_MIN_PLACEMENTS, IntentInferer.DEFAULT_HIGH_TIER1_CONFIDENCE);
		configuredGhostAlpha = Math.max(0.10F, Math.min(0.95F, ghostAlpha));
		WORLD_GHOST_RENDERER.setMaxDistance(maxRenderDistance);
		SESSION_STATE.updateAutocomplete(
				SUGGESTION_ENGINE.isEnabled(),
				SUGGESTION_ENGINE.maxScope().displayName(),
				SUGGESTION_ENGINE.activeSuggestion().map(Suggestion::label).orElse(""),
				SUGGESTION_ENGINE.activeIntent()
						.filter(i -> i.kind() != null && !"other".equals(i.kind()))
						.map(i -> "AI: " + i.kind())
						.orElse(""),
				false);
	}

	private static void clearSuggestionGhostIfOwned() {
		renderedSuggestionId = null;
		GhostSet current = WORLD_GHOST_RENDERER.getGhosts();
		if (current.isEmpty()) {
			return;
		}
		boolean ownsSuggestion = current.entries().values().stream()
				.anyMatch(e -> e.owner() == GhostOwner.SUGGESTION);
		if (ownsSuggestion) {
			WORLD_GHOST_RENDERER.clear();
		}
	}

	private static boolean isScoutGhostActive() {
		GhostSet current = WORLD_GHOST_RENDERER.getGhosts();
		return !current.isEmpty() && current.entries().isEmpty() && current.outlineTint() == GhostTint.BLUE;
	}
}
