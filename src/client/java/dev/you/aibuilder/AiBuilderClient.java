package dev.you.aibuilder;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.Command;
import dev.you.aibuilder.net.AiBuilderPackets.BuildProgressPayload;
import dev.you.aibuilder.net.AiBuilderPackets.CancelBuildPayload;
import dev.you.aibuilder.net.AiBuilderPackets.ClearPreviewPayload;
import dev.you.aibuilder.net.AiBuilderPackets.ConfirmBuildPayload;
import dev.you.aibuilder.net.AiBuilderPackets.PlanPreviewPayload;
import dev.you.aibuilder.net.AiBuilderPackets.PlanRequestPayload;
import dev.you.aibuilder.net.AiBuilderPackets.PlotInfo;
import dev.you.aibuilder.net.AiBuilderPackets.RecompilePlanPayload;
import dev.you.aibuilder.net.AiBuilderPackets.ScoutRequestPayload;
import dev.you.aibuilder.net.AiBuilderPackets.ScoutResultPayload;
import dev.you.aibuilder.net.AiBuilderPackets.SeedResultPayload;
import dev.you.aibuilder.net.AiBuilderPackets.SeedSearchRequestPayload;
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
import dev.you.aibuilder.ui.AgentScreen;
import dev.you.aibuilder.ui.AgentSessionState;
import dev.you.aibuilder.ui.ProgressHud;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public class AiBuilderClient implements ClientModInitializer {
	private static final float DEFAULT_GHOST_ALPHA = 0.42F;
	private static final String KEY_CATEGORY = "category.aibuilder";

	private static final WorldGhostRenderer WORLD_GHOST_RENDERER = new WorldGhostRenderer();
	private static final AgentSessionState SESSION_STATE = new AgentSessionState();
	private static final ProgressHud PROGRESS_HUD = new ProgressHud(SESSION_STATE);

	private static KeyMapping openAgentKey;
	private static KeyMapping undoKey;

	public static GhostRenderer ghostRenderer() {
		return WORLD_GHOST_RENDERER;
	}

	public static AgentSessionState sessionState() {
		return SESSION_STATE;
	}

	@Override
	public void onInitializeClient() {
		WORLD_GHOST_RENDERER.register();
		PROGRESS_HUD.register();

		openAgentKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.aibuilder.open_agent", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, KEY_CATEGORY));
		undoKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.aibuilder.undo", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U, KEY_CATEGORY));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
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

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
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
		SESSION_STATE.onPlanningStarted(description, "Planning '" + description + "'...");
		ClientPlayNetworking.send(new PlanRequestPayload(description, SESSION_STATE.selectedPlotId(), 96, 15, 13));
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
			entries.add(new GhostEntry(worldPos, p.stateSpec(), GhostOwner.PREVIEW, DEFAULT_GHOST_ALPHA));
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
}
