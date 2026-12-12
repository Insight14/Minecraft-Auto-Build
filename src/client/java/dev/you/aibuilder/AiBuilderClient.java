package dev.you.aibuilder;

import com.mojang.brigadier.Command;
import dev.you.aibuilder.net.AiBuilderPackets.CancelBuildPayload;
import dev.you.aibuilder.net.AiBuilderPackets.ClearPreviewPayload;
import dev.you.aibuilder.net.AiBuilderPackets.ConfirmBuildPayload;
import dev.you.aibuilder.net.AiBuilderPackets.PlanPreviewPayload;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.render.GhostEntry;
import dev.you.aibuilder.render.GhostOwner;
import dev.you.aibuilder.render.GhostRenderer;
import dev.you.aibuilder.render.GhostSet;
import dev.you.aibuilder.render.GhostTint;
import dev.you.aibuilder.render.WorldGhostRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;

public class AiBuilderClient implements ClientModInitializer {
	private static final float DEFAULT_GHOST_ALPHA = 0.42F;

	private static final WorldGhostRenderer WORLD_GHOST_RENDERER = new WorldGhostRenderer();
	private static String activePreviewPlanId;

	public static GhostRenderer ghostRenderer() {
		return WORLD_GHOST_RENDERER;
	}

	@Override
	public void onInitializeClient() {
		WORLD_GHOST_RENDERER.register();

		ClientPlayNetworking.registerGlobalReceiver(PlanPreviewPayload.TYPE, (payload, context) ->
				context.client().execute(() -> handlePlanPreview(payload)));

		ClientPlayNetworking.registerGlobalReceiver(ClearPreviewPayload.TYPE, (payload, context) ->
				context.client().execute(() -> clearActivePreview(payload.planId())));

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			activePreviewPlanId = null;
			WORLD_GHOST_RENDERER.clear();
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			dispatcher.register(ClientCommandManager.literal("aiconfirm")
					.executes(ctx -> {
						if (activePreviewPlanId == null) {
							ctx.getSource().sendError(Component.literal("No active preview to confirm."));
							return 0;
						}
						String planId = activePreviewPlanId;
						activePreviewPlanId = null;
						WORLD_GHOST_RENDERER.clear();
						ClientPlayNetworking.send(new ConfirmBuildPayload(planId));
						return Command.SINGLE_SUCCESS;
					}));
			dispatcher.register(ClientCommandManager.literal("aicancel")
					.executes(ctx -> {
						if (activePreviewPlanId == null) {
							ctx.getSource().sendError(Component.literal("No active preview to cancel."));
							return 0;
						}
						String planId = activePreviewPlanId;
						activePreviewPlanId = null;
						WORLD_GHOST_RENDERER.clear();
						ClientPlayNetworking.send(new CancelBuildPayload(planId));
						return Command.SINGLE_SUCCESS;
					}));
		});

		AiBuilderMod.LOGGER.info("Minecraft AI Builder initialized (client).");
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
		activePreviewPlanId = payload.planId();
		WORLD_GHOST_RENDERER.setGhosts(GhostSet.of(entries, GhostTint.GREEN));

		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) {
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
		if (planId == null || planId.isEmpty() || planId.equals(activePreviewPlanId)) {
			activePreviewPlanId = null;
			WORLD_GHOST_RENDERER.clear();
		}
	}
}
