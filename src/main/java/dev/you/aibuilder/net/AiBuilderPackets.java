package dev.you.aibuilder.net;

import dev.you.aibuilder.AiBuilderMod;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.PendingPreviewStore.StepSummary;
import dev.you.aibuilder.place.Placement;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Custom payload packet definitions and codecs for client-server Agent UI, preview, confirm, cancel, and progress.
 */
public final class AiBuilderPackets {
	private static boolean registered = false;

	private AiBuilderPackets() {
	}

	public static void registerTypes() {
		if (registered) {
			return;
		}
		registered = true;
		PayloadTypeRegistry.playS2C().register(PlanPreviewPayload.TYPE, PlanPreviewPayload.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(ClearPreviewPayload.TYPE, ClearPreviewPayload.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(BuildProgressPayload.TYPE, BuildProgressPayload.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(ScoutResultPayload.TYPE, ScoutResultPayload.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(SeedResultPayload.TYPE, SeedResultPayload.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(ConfigSyncPayload.TYPE, ConfigSyncPayload.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(ChatbotResponsePayload.TYPE, ChatbotResponsePayload.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(PlanRequestPayload.TYPE, PlanRequestPayload.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(ConfirmBuildPayload.TYPE, ConfirmBuildPayload.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(CancelBuildPayload.TYPE, CancelBuildPayload.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(RecompilePlanPayload.TYPE, RecompilePlanPayload.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(UndoRequestPayload.TYPE, UndoRequestPayload.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(ScoutRequestPayload.TYPE, ScoutRequestPayload.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(SeedSearchRequestPayload.TYPE, SeedSearchRequestPayload.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(SuggestionAcceptPayload.TYPE, SuggestionAcceptPayload.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(ChatbotRequestPayload.TYPE, ChatbotRequestPayload.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(InventoryActionPayload.TYPE, InventoryActionPayload.STREAM_CODEC);
	}

	public record PlanRequestPayload(
			String description,
			String plotId,
			int radius,
			int hintWidth,
			int hintDepth) implements CustomPacketPayload {
		public static final Type<PlanRequestPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "plan_request"));

		public static final StreamCodec<RegistryFriendlyByteBuf, PlanRequestPayload> STREAM_CODEC =
				CustomPacketPayload.codec(PlanRequestPayload::write, PlanRequestPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(description);
			buf.writeUtf(plotId);
			buf.writeVarInt(radius);
			buf.writeVarInt(hintWidth);
			buf.writeVarInt(hintDepth);
		}

		private static PlanRequestPayload read(RegistryFriendlyByteBuf buf) {
			return new PlanRequestPayload(
					buf.readUtf(),
					buf.readUtf(),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readVarInt());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record PlanPreviewPayload(
			String planId,
			BlockCoord origin,
			List<Placement> relativePlacements,
			List<StepSummary> steps,
			String planJson,
			String statusNote) implements CustomPacketPayload {
		public static final Type<PlanPreviewPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "plan_preview"));

		public static final StreamCodec<RegistryFriendlyByteBuf, PlanPreviewPayload> STREAM_CODEC =
				CustomPacketPayload.codec(PlanPreviewPayload::write, PlanPreviewPayload::read);

		public PlanPreviewPayload(String planId, BlockCoord origin, List<Placement> relativePlacements, List<StepSummary> steps) {
			this(planId, origin, relativePlacements, steps, "", "");
		}

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(planId);
			buf.writeInt(origin.x());
			buf.writeInt(origin.y());
			buf.writeInt(origin.z());
			buf.writeVarInt(relativePlacements.size());
			for (Placement p : relativePlacements) {
				buf.writeInt(p.pos().x());
				buf.writeInt(p.pos().y());
				buf.writeInt(p.pos().z());
				buf.writeUtf(p.stateSpec());
			}
			buf.writeVarInt(steps.size());
			for (StepSummary step : steps) {
				buf.writeUtf(step.label());
				buf.writeVarInt(step.blockCount());
			}
			buf.writeUtf(planJson);
			buf.writeUtf(statusNote);
		}

		private static PlanPreviewPayload read(RegistryFriendlyByteBuf buf) {
			String planId = buf.readUtf();
			BlockCoord origin = new BlockCoord(buf.readInt(), buf.readInt(), buf.readInt());
			int placementCount = buf.readVarInt();
			List<Placement> placements = new ArrayList<>(placementCount);
			for (int i = 0; i < placementCount; i++) {
				BlockCoord rel = new BlockCoord(buf.readInt(), buf.readInt(), buf.readInt());
				String stateSpec = buf.readUtf();
				placements.add(new Placement(rel, stateSpec));
			}
			int stepCount = buf.readVarInt();
			List<StepSummary> steps = new ArrayList<>(stepCount);
			for (int i = 0; i < stepCount; i++) {
				steps.add(new StepSummary(buf.readUtf(), buf.readVarInt()));
			}
			String planJson = buf.readUtf();
			String statusNote = buf.readUtf();
			return new PlanPreviewPayload(planId, origin, List.copyOf(placements), List.copyOf(steps), planJson, statusNote);
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record BuildProgressPayload(
			String planId,
			String eventType,
			int stepIndex,
			int blocksPlaced,
			int blocksTotal,
			String statusText) implements CustomPacketPayload {
		public static final Type<BuildProgressPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "build_progress"));

		public static final StreamCodec<RegistryFriendlyByteBuf, BuildProgressPayload> STREAM_CODEC =
				CustomPacketPayload.codec(BuildProgressPayload::write, BuildProgressPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(planId);
			buf.writeUtf(eventType);
			buf.writeVarInt(stepIndex);
			buf.writeVarInt(blocksPlaced);
			buf.writeVarInt(blocksTotal);
			buf.writeUtf(statusText);
		}

		private static BuildProgressPayload read(RegistryFriendlyByteBuf buf) {
			return new BuildProgressPayload(
					buf.readUtf(),
					buf.readUtf(),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readUtf());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record RecompilePlanPayload(
			String planId,
			int width,
			int depth,
			String roofStyle,
			String buildStyle) implements CustomPacketPayload {
		public static final Type<RecompilePlanPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "recompile_plan"));

		public static final StreamCodec<RegistryFriendlyByteBuf, RecompilePlanPayload> STREAM_CODEC =
				CustomPacketPayload.codec(RecompilePlanPayload::write, RecompilePlanPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(planId);
			buf.writeVarInt(width);
			buf.writeVarInt(depth);
			buf.writeUtf(roofStyle);
			buf.writeUtf(buildStyle);
		}

		private static RecompilePlanPayload read(RegistryFriendlyByteBuf buf) {
			return new RecompilePlanPayload(
					buf.readUtf(),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readUtf(),
					buf.readUtf());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record ClearPreviewPayload(String planId) implements CustomPacketPayload {
		public static final Type<ClearPreviewPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "clear_preview"));

		public static final StreamCodec<RegistryFriendlyByteBuf, ClearPreviewPayload> STREAM_CODEC =
				CustomPacketPayload.codec(ClearPreviewPayload::write, ClearPreviewPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(planId);
		}

		private static ClearPreviewPayload read(RegistryFriendlyByteBuf buf) {
			return new ClearPreviewPayload(buf.readUtf());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record ConfirmBuildPayload(String planId) implements CustomPacketPayload {
		public static final Type<ConfirmBuildPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "confirm_build"));

		public static final StreamCodec<RegistryFriendlyByteBuf, ConfirmBuildPayload> STREAM_CODEC =
				CustomPacketPayload.codec(ConfirmBuildPayload::write, ConfirmBuildPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(planId);
		}

		private static ConfirmBuildPayload read(RegistryFriendlyByteBuf buf) {
			return new ConfirmBuildPayload(buf.readUtf());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record CancelBuildPayload(String planId) implements CustomPacketPayload {
		public static final Type<CancelBuildPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "cancel_build"));

		public static final StreamCodec<RegistryFriendlyByteBuf, CancelBuildPayload> STREAM_CODEC =
				CustomPacketPayload.codec(CancelBuildPayload::write, CancelBuildPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(planId);
		}

		private static CancelBuildPayload read(RegistryFriendlyByteBuf buf) {
			return new CancelBuildPayload(buf.readUtf());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record UndoRequestPayload(String batchId) implements CustomPacketPayload {
		public static final Type<UndoRequestPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "undo_request"));

		public static final StreamCodec<RegistryFriendlyByteBuf, UndoRequestPayload> STREAM_CODEC =
				CustomPacketPayload.codec(UndoRequestPayload::write, UndoRequestPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(batchId);
		}

		private static UndoRequestPayload read(RegistryFriendlyByteBuf buf) {
			return new UndoRequestPayload(buf.readUtf());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record ScoutRequestPayload(int radius) implements CustomPacketPayload {
		public static final Type<ScoutRequestPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "scout_request"));

		public static final StreamCodec<RegistryFriendlyByteBuf, ScoutRequestPayload> STREAM_CODEC =
				CustomPacketPayload.codec(ScoutRequestPayload::write, ScoutRequestPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeVarInt(radius);
		}

		private static ScoutRequestPayload read(RegistryFriendlyByteBuf buf) {
			return new ScoutRequestPayload(buf.readVarInt());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record PlotInfo(
			String id,
			int rank,
			BlockCoord origin,
			int width,
			int depth,
			int score,
			String terrain,
			String biome,
			String facing,
			boolean needsStilts,
			String suggestedStyle,
			String summary) {
	}

	public record ScoutResultPayload(
			boolean seedKnown,
			String note,
			List<PlotInfo> plots) implements CustomPacketPayload {
		public static final Type<ScoutResultPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "scout_result"));

		public static final StreamCodec<RegistryFriendlyByteBuf, ScoutResultPayload> STREAM_CODEC =
				CustomPacketPayload.codec(ScoutResultPayload::write, ScoutResultPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeBoolean(seedKnown);
			buf.writeUtf(note);
			buf.writeVarInt(plots.size());
			for (PlotInfo p : plots) {
				buf.writeUtf(p.id());
				buf.writeVarInt(p.rank());
				buf.writeInt(p.origin().x());
				buf.writeInt(p.origin().y());
				buf.writeInt(p.origin().z());
				buf.writeVarInt(p.width());
				buf.writeVarInt(p.depth());
				buf.writeVarInt(p.score());
				buf.writeUtf(p.terrain());
				buf.writeUtf(p.biome());
				buf.writeUtf(p.facing());
				buf.writeBoolean(p.needsStilts());
				buf.writeUtf(p.suggestedStyle());
				buf.writeUtf(p.summary());
			}
		}

		private static ScoutResultPayload read(RegistryFriendlyByteBuf buf) {
			boolean seedKnown = buf.readBoolean();
			String note = buf.readUtf();
			int count = buf.readVarInt();
			List<PlotInfo> plots = new ArrayList<>(count);
			for (int i = 0; i < count; i++) {
				plots.add(new PlotInfo(
						buf.readUtf(),
						buf.readVarInt(),
						new BlockCoord(buf.readInt(), buf.readInt(), buf.readInt()),
						buf.readVarInt(),
						buf.readVarInt(),
						buf.readVarInt(),
						buf.readUtf(),
						buf.readUtf(),
						buf.readUtf(),
						buf.readBoolean(),
						buf.readUtf(),
						buf.readUtf()));
			}
			return new ScoutResultPayload(seedKnown, note, List.copyOf(plots));
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record SeedSearchRequestPayload(String queryText, long count) implements CustomPacketPayload {
		public static final Type<SeedSearchRequestPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "seed_search_request"));

		public static final StreamCodec<RegistryFriendlyByteBuf, SeedSearchRequestPayload> STREAM_CODEC =
				CustomPacketPayload.codec(SeedSearchRequestPayload::write, SeedSearchRequestPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(queryText);
			buf.writeVarLong(count);
		}

		private static SeedSearchRequestPayload read(RegistryFriendlyByteBuf buf) {
			return new SeedSearchRequestPayload(buf.readUtf(), buf.readVarLong());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record SeedEntryDto(
			long seed,
			double score,
			String mcVersion,
			int spawnX,
			int spawnZ,
			String hitsSummary,
			String pitch) {
	}

	public record SeedResultPayload(
			String mcVersion,
			String statusText,
			boolean done,
			List<SeedEntryDto> results) implements CustomPacketPayload {
		public static final Type<SeedResultPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "seed_result"));

		public static final StreamCodec<RegistryFriendlyByteBuf, SeedResultPayload> STREAM_CODEC =
				CustomPacketPayload.codec(SeedResultPayload::write, SeedResultPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(mcVersion);
			buf.writeUtf(statusText);
			buf.writeBoolean(done);
			buf.writeVarInt(results.size());
			for (SeedEntryDto e : results) {
				buf.writeLong(e.seed());
				buf.writeDouble(e.score());
				buf.writeUtf(e.mcVersion());
				buf.writeInt(e.spawnX());
				buf.writeInt(e.spawnZ());
				buf.writeUtf(e.hitsSummary());
				buf.writeUtf(e.pitch());
			}
		}

		private static SeedResultPayload read(RegistryFriendlyByteBuf buf) {
			String mcVersion = buf.readUtf();
			String statusText = buf.readUtf();
			boolean done = buf.readBoolean();
			int count = buf.readVarInt();
			List<SeedEntryDto> list = new ArrayList<>(count);
			for (int i = 0; i < count; i++) {
				list.add(new SeedEntryDto(
						buf.readLong(),
						buf.readDouble(),
						buf.readUtf(),
						buf.readInt(),
						buf.readInt(),
						buf.readUtf(),
						buf.readUtf()));
			}
			return new SeedResultPayload(mcVersion, statusText, done, List.copyOf(list));
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record SuggestionAcceptPayload(
			String suggestionId,
			String scopeName,
			List<Placement> placements) implements CustomPacketPayload {
		private static final int MAX_WIRE_PLACEMENTS = 256;

		public static final Type<SuggestionAcceptPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "suggestion_accept"));

		public static final StreamCodec<RegistryFriendlyByteBuf, SuggestionAcceptPayload> STREAM_CODEC =
				CustomPacketPayload.codec(SuggestionAcceptPayload::write, SuggestionAcceptPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(suggestionId);
			buf.writeUtf(scopeName);
			int count = Math.min(MAX_WIRE_PLACEMENTS, placements.size());
			buf.writeVarInt(count);
			for (int i = 0; i < count; i++) {
				Placement p = placements.get(i);
				buf.writeInt(p.pos().x());
				buf.writeInt(p.pos().y());
				buf.writeInt(p.pos().z());
				buf.writeUtf(p.stateSpec());
			}
		}

		private static SuggestionAcceptPayload read(RegistryFriendlyByteBuf buf) {
			String suggestionId = buf.readUtf();
			String scopeName = buf.readUtf();
			int count = Math.max(0, Math.min(MAX_WIRE_PLACEMENTS, buf.readVarInt()));
			List<Placement> list = new ArrayList<>(count);
			for (int i = 0; i < count; i++) {
				int x = buf.readInt();
				int y = buf.readInt();
				int z = buf.readInt();
				String stateSpec = buf.readUtf();
				list.add(new Placement(new BlockCoord(x, y, z), stateSpec));
			}
			return new SuggestionAcceptPayload(suggestionId, scopeName, List.copyOf(list));
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record ConfigSyncPayload(
			String ollamaUrl,
			String ollamaModel,
			int planTimeoutSec,
			int intentTimeoutSec,
			double temperature,
			int numCtx,
			boolean autoEnabled,
			double autoMinConfidence,
			int autoDebounceMs,
			int autoIdleIntentMs,
			int capColumn,
			int capRow,
			int capLayer,
			int capSection,
			float ghostAlpha,
			int maxRenderDistance) implements CustomPacketPayload {
		public static final Type<ConfigSyncPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "config_sync"));

		public static final StreamCodec<RegistryFriendlyByteBuf, ConfigSyncPayload> STREAM_CODEC =
				CustomPacketPayload.codec(ConfigSyncPayload::write, ConfigSyncPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(ollamaUrl);
			buf.writeUtf(ollamaModel);
			buf.writeVarInt(planTimeoutSec);
			buf.writeVarInt(intentTimeoutSec);
			buf.writeDouble(temperature);
			buf.writeVarInt(numCtx);
			buf.writeBoolean(autoEnabled);
			buf.writeDouble(autoMinConfidence);
			buf.writeVarInt(autoDebounceMs);
			buf.writeVarInt(autoIdleIntentMs);
			buf.writeVarInt(capColumn);
			buf.writeVarInt(capRow);
			buf.writeVarInt(capLayer);
			buf.writeVarInt(capSection);
			buf.writeFloat(ghostAlpha);
			buf.writeVarInt(maxRenderDistance);
		}

		private static ConfigSyncPayload read(RegistryFriendlyByteBuf buf) {
			return new ConfigSyncPayload(
					buf.readUtf(),
					buf.readUtf(),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readDouble(),
					buf.readVarInt(),
					buf.readBoolean(),
					buf.readDouble(),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readFloat(),
					buf.readVarInt());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record ChatbotRequestPayload(String message) implements CustomPacketPayload {
		public static final Type<ChatbotRequestPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "chatbot_request"));

		public static final StreamCodec<RegistryFriendlyByteBuf, ChatbotRequestPayload> STREAM_CODEC =
				CustomPacketPayload.codec(ChatbotRequestPayload::write, ChatbotRequestPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(message);
		}

		private static ChatbotRequestPayload read(RegistryFriendlyByteBuf buf) {
			return new ChatbotRequestPayload(buf.readUtf());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record ChatbotResponsePayload(String reply, String statusTag, boolean success) implements CustomPacketPayload {
		public static final Type<ChatbotResponsePayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "chatbot_response"));

		public static final StreamCodec<RegistryFriendlyByteBuf, ChatbotResponsePayload> STREAM_CODEC =
				CustomPacketPayload.codec(ChatbotResponsePayload::write, ChatbotResponsePayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(reply);
			buf.writeUtf(statusTag);
			buf.writeBoolean(success);
		}

		private static ChatbotResponsePayload read(RegistryFriendlyByteBuf buf) {
			return new ChatbotResponsePayload(buf.readUtf(), buf.readUtf(), buf.readBoolean());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record InventoryActionPayload(String action) implements CustomPacketPayload {
		public static final Type<InventoryActionPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "inventory_action"));

		public static final StreamCodec<RegistryFriendlyByteBuf, InventoryActionPayload> STREAM_CODEC =
				CustomPacketPayload.codec(InventoryActionPayload::write, InventoryActionPayload::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(action);
		}

		private static InventoryActionPayload read(RegistryFriendlyByteBuf buf) {
			return new InventoryActionPayload(buf.readUtf());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}
}
