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
 * Custom payload packet definitions and codecs for client-server preview/confirm/cancel flow.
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
		PayloadTypeRegistry.playC2S().register(ConfirmBuildPayload.TYPE, ConfirmBuildPayload.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(CancelBuildPayload.TYPE, CancelBuildPayload.STREAM_CODEC);
	}

	public record PlanPreviewPayload(
			String planId,
			BlockCoord origin,
			List<Placement> relativePlacements,
			List<StepSummary> steps) implements CustomPacketPayload {
		public static final Type<PlanPreviewPayload> TYPE =
				new Type<>(ResourceLocation.fromNamespaceAndPath(AiBuilderMod.MOD_ID, "plan_preview"));

		public static final StreamCodec<RegistryFriendlyByteBuf, PlanPreviewPayload> STREAM_CODEC =
				CustomPacketPayload.codec(PlanPreviewPayload::write, PlanPreviewPayload::read);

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
			return new PlanPreviewPayload(planId, origin, List.copyOf(placements), List.copyOf(steps));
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
}
