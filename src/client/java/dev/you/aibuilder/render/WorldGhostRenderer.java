package dev.you.aibuilder.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.you.aibuilder.AiBuilderMod;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.render.GhostCuller.BucketData;
import net.fabricmc.fabric.api.client.rendering.v1.InvalidateRenderStateCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Batched, frustum- and distance-culled VBO ghost renderer isolated inside {@code render/}.
 */
public final class WorldGhostRenderer implements GhostRenderer {
	private static final int DEFAULT_MAX_DISTANCE = 64;
	private static final int BUILD_BUFFER_BYTES = 262144;
	private static final int RECHECK_INTERVAL_TICKS = 10;

	private record BuiltBucket(int originX, int originY, int originZ, AABB aabb, VertexBuffer vbo) {
		void close() {
			vbo.close();
		}
	}

	private volatile GhostSet currentSet = GhostSet.EMPTY;
	private volatile long builtRevision = -1L;
	private volatile boolean dirty = false;
	private volatile int maxDistance = DEFAULT_MAX_DISTANCE;

	private final List<BuiltBucket> buckets = new ArrayList<>();
	private final Map<String, BlockState> stateCache = new HashMap<>();
	private final Map<BlockCoord, Boolean> lastReplaceState = new HashMap<>();
	private long lastRecheckTick = Long.MIN_VALUE;

	public void register() {
		WorldRenderEvents.AFTER_TRANSLUCENT.register(this::render);
		InvalidateRenderStateCallback.EVENT.register(this::invalidateBuffers);
	}

	public void setMaxDistance(int maxDistance) {
		this.maxDistance = Math.max(16, maxDistance);
	}

	@Override
	public void setGhosts(GhostSet ghosts) {
		this.currentSet = ghosts == null ? GhostSet.EMPTY : ghosts;
		this.dirty = true;
		if (this.currentSet.isEmpty()) {
			scheduleClearBuffers();
		}
	}

	@Override
	public GhostSet getGhosts() {
		return currentSet;
	}

	@Override
	public void clear() {
		setGhosts(GhostSet.EMPTY);
	}

	private void invalidateBuffers() {
		this.dirty = true;
		this.builtRevision = -1L;
		this.stateCache.clear();
		releaseBuckets();
	}

	private void scheduleClearBuffers() {
		if (RenderSystem.isOnRenderThread()) {
			releaseBuckets();
			builtRevision = currentSet.revision();
			dirty = false;
		} else {
			RenderSystem.recordRenderCall(() -> {
				if (currentSet.isEmpty()) {
					releaseBuckets();
					builtRevision = currentSet.revision();
					dirty = false;
				}
			});
		}
	}

	private void releaseBuckets() {
		for (BuiltBucket bucket : buckets) {
			bucket.close();
		}
		buckets.clear();
		lastReplaceState.clear();
	}

	private void render(WorldRenderContext context) {
		GhostSet set = this.currentSet;
		if (set.isEmpty()) {
			if (!buckets.isEmpty()) {
				releaseBuckets();
			}
			return;
		}

		ClientLevel level = context.world();
		if (level == null) {
			return;
		}

		checkWorldTintChanges(level, set);
		if (dirty || builtRevision != set.revision()) {
			rebuildBuckets(level, set);
			builtRevision = set.revision();
			dirty = false;
		}

		Vec3 cam = context.camera().getPosition();
		double camX = cam.x;
		double camY = cam.y;
		double camZ = cam.z;
		double maxDistSq = (double) maxDistance * maxDistance;
		Frustum frustum = context.frustum();

		if (!buckets.isEmpty()) {
			RenderType translucent = RenderType.translucentMovingBlock();
			translucent.setupRenderState();
			ShaderInstance shader = RenderSystem.getShader();
			if (shader != null) {
				RenderSystem.enableBlend();
				RenderSystem.defaultBlendFunc();
				RenderSystem.depthMask(false);
				RenderSystem.enablePolygonOffset();
				RenderSystem.polygonOffset(-1.0F, -1.0F);

				Matrix4f basePosition = context.positionMatrix();
				Matrix4f projection = context.projectionMatrix();
				Matrix4f modelView = new Matrix4f();

				for (BuiltBucket bucket : buckets) {
					if (distanceSqToAabb(camX, camY, camZ, bucket.aabb()) > maxDistSq) {
						continue;
					}
					if (frustum != null && !frustum.isVisible(bucket.aabb())) {
						continue;
					}
					modelView.set(basePosition).translate(
							(float) (bucket.originX() - camX),
							(float) (bucket.originY() - camY),
							(float) (bucket.originZ() - camZ));
					bucket.vbo().bind();
					bucket.vbo().drawWithShader(modelView, projection, shader);
				}

				VertexBuffer.unbind();
				RenderSystem.polygonOffset(0.0F, 0.0F);
				RenderSystem.disablePolygonOffset();
				RenderSystem.depthMask(true);
				RenderSystem.disableBlend();
			}
			translucent.clearRenderState();
		}

		GhostBounds outline = set.outlineBounds();
		if (outline != null && distanceSqToBounds(camX, camY, camZ, outline) <= maxDistSq) {
			renderOutlineBox(outline, set.outlineTint(), camX, camY, camZ);
		}
	}

	private void checkWorldTintChanges(ClientLevel level, GhostSet set) {
		long gameTime = level.getGameTime();
		if (dirty || builtRevision != set.revision() || gameTime - lastRecheckTick < RECHECK_INTERVAL_TICKS) {
			return;
		}
		lastRecheckTick = gameTime;
		BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
		for (GhostEntry entry : set.entries().values()) {
			BlockCoord pos = entry.pos();
			mutable.set(pos.x(), pos.y(), pos.z());
			BlockState existing = level.getBlockState(mutable);
			boolean replacesExisting = !existing.isAir() && !existing.canBeReplaced();
			Boolean prev = lastReplaceState.get(pos);
			if (prev == null || prev.booleanValue() != replacesExisting) {
				dirty = true;
				return;
			}
		}
	}

	private void rebuildBuckets(ClientLevel level, GhostSet set) {
		releaseBuckets();
		if (set.entries().isEmpty()) {
			return;
		}

		Minecraft mc = Minecraft.getInstance();
		BlockRenderDispatcher blockRenderer = mc.getBlockRenderer();
		HolderLookup<Block> blockLookup = level.holderLookup(Registries.BLOCK);
		RandomSource random = RandomSource.create(42L);
		PoseStack poseStack = new PoseStack();
		BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();

		List<BucketData> partitioned = GhostCuller.partition(set);
		for (BucketData bucketData : partitioned) {
			int originX = bucketData.key().originX();
			int originY = bucketData.key().originY();
			int originZ = bucketData.key().originZ();

			try (ByteBufferBuilder byteBuffer = new ByteBufferBuilder(BUILD_BUFFER_BYTES)) {
				BufferBuilder builder = new BufferBuilder(byteBuffer, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
				int emittedQuads = 0;

				for (GhostEntry entry : bucketData.entries()) {
					BlockCoord coord = entry.pos();
					mutablePos.set(coord.x(), coord.y(), coord.z());
					BlockState existing = level.getBlockState(mutablePos);
					boolean replacesExisting = !existing.isAir() && !existing.canBeReplaced();
					lastReplaceState.put(coord, replacesExisting);

					BlockState targetState = resolveState(blockLookup, entry.stateSpec());
					if (targetState == null) {
						continue;
					}
					if (targetState.isAir()) {
						if (existing.isAir()) {
							continue;
						}
						targetState = Blocks.WHITE_STAINED_GLASS.defaultBlockState();
						replacesExisting = true;
					}

					GhostTint tint = replacesExisting ? GhostTint.RED_ORANGE : GhostTint.GREEN;
					BlockState modelState = targetState.getRenderShape() == RenderShape.MODEL
							? targetState
							: Blocks.OAK_PLANKS.defaultBlockState();
					BakedModel model = blockRenderer.getBlockModel(modelState);

					poseStack.pushPose();
					poseStack.translate(coord.x() - originX + 0.5F, coord.y() - originY + 0.5F, coord.z() - originZ + 0.5F);
					poseStack.scale(1.002F, 1.002F, 1.002F);
					poseStack.translate(-0.5F, -0.5F, -0.5F);

					PoseStack.Pose pose = poseStack.last();
					for (Direction dir : Direction.values()) {
						random.setSeed(42L);
						List<BakedQuad> quads = model.getQuads(modelState, dir, random);
						emittedQuads += emitQuads(pose, builder, quads, tint, entry.alpha());
					}
					random.setSeed(42L);
					List<BakedQuad> unculled = model.getQuads(modelState, null, random);
					emittedQuads += emitQuads(pose, builder, unculled, tint, entry.alpha());

					poseStack.popPose();
				}

				if (emittedQuads > 0) {
					MeshData meshData = builder.build();
					if (meshData != null) {
						VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
						vbo.bind();
						vbo.upload(meshData);
						VertexBuffer.unbind();

						GhostBounds b = bucketData.bounds();
						AABB aabb = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX() + 1.0, b.maxY() + 1.0, b.maxZ() + 1.0);
						buckets.add(new BuiltBucket(originX, originY, originZ, aabb, vbo));
					}
				}
			}
		}
	}

	private static int emitQuads(PoseStack.Pose pose, BufferBuilder builder, List<BakedQuad> quads, GhostTint tint, float alpha) {
		int count = 0;
		for (BakedQuad quad : quads) {
			builder.putBulkData(pose, quad, tint.r(), tint.g(), tint.b(), alpha, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
			count++;
		}
		return count;
	}

	private BlockState resolveState(HolderLookup<Block> blockLookup, String stateSpec) {
		BlockState cached = stateCache.get(stateSpec);
		if (cached != null) {
			return cached;
		}
		try {
			BlockState parsed = BlockStateParser.parseForBlock(blockLookup, stateSpec, false).blockState();
			stateCache.put(stateSpec, parsed);
			return parsed;
		} catch (CommandSyntaxException e) {
			AiBuilderMod.LOGGER.warn("Client failed to parse ghost block state '{}': {}", stateSpec, e.getMessage());
			return null;
		}
	}

	private static void renderOutlineBox(GhostBounds b, GhostTint tint, double camX, double camY, double camZ) {
		RenderType lines = RenderType.lines();
		lines.setupRenderState();
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		RenderSystem.lineWidth(2.0F);

		BufferBuilder lineBuf = Tesselator.getInstance().begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
		PoseStack poseStack = new PoseStack();
		LevelRenderer.renderLineBox(
				poseStack,
				lineBuf,
				b.minX() - camX - 0.005,
				b.minY() - camY - 0.005,
				b.minZ() - camZ - 0.005,
				b.maxX() + 1.0 - camX + 0.005,
				b.maxY() + 1.0 - camY + 0.005,
				b.maxZ() + 1.0 - camZ + 0.005,
				tint.r(),
				tint.g(),
				tint.b(),
				0.9F);
		MeshData mesh = lineBuf.build();
		if (mesh != null) {
			BufferUploader.drawWithShader(mesh);
		}

		RenderSystem.disableBlend();
		lines.clearRenderState();
	}

	private static double distanceSqToAabb(double camX, double camY, double camZ, AABB aabb) {
		double dx = clampDist(camX, aabb.minX, aabb.maxX);
		double dy = clampDist(camY, aabb.minY, aabb.maxY);
		double dz = clampDist(camZ, aabb.minZ, aabb.maxZ);
		return dx * dx + dy * dy + dz * dz;
	}

	private static double distanceSqToBounds(double camX, double camY, double camZ, GhostBounds bounds) {
		return GhostCuller.distanceSquaredToBounds(camX, camY, camZ, bounds);
	}

	private static double clampDist(double v, double min, double max) {
		if (v < min) return min - v;
		if (v > max) return v - max;
		return 0.0;
	}
}
