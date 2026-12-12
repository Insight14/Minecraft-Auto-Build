package dev.you.aibuilder.mc;

import dev.you.aibuilder.AiBuilderMod;
import dev.you.aibuilder.net.AiBuilderPackets;
import dev.you.aibuilder.net.AiBuilderPackets.PlotInfo;
import dev.you.aibuilder.scout.Plot;
import dev.you.aibuilder.scout.SiteSampler;
import dev.you.aibuilder.scout.SiteScorer;
import dev.you.aibuilder.scout.StructureLocator;
import dev.you.aibuilder.scout.StructureLocator.NearbyStructure;
import dev.you.aibuilder.scout.SurfaceSample;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

/**
 * Chunked per-tick site scanner, structure proximity lookup, and plot marker beacon manager.
 */
public final class ScoutManager {
	private static final int BEACON_DURATION_TICKS = 300;

	private static final class ActiveScan {
		final UUID requesterId; // null if triggered from server console
		final CommandSourceStack consoleSource;
		final ServerLevel level;
		final BlockPos center;
		final SiteSampler sampler;
		final StructureLocator structures;

		ActiveScan(UUID requesterId, CommandSourceStack consoleSource, ServerLevel level,
				BlockPos center, SiteSampler sampler, StructureLocator structures) {
			this.requesterId = requesterId;
			this.consoleSource = consoleSource;
			this.level = level;
			this.center = center;
			this.sampler = sampler;
			this.structures = structures;
		}
	}

	private record ActiveBeacon(ServerLevel level, List<Plot> plots, int remainingTicks) {
	}

	public record ScoutedContext(List<Plot> plots, StructureLocator structures) {
	}

	private final List<ActiveScan> activeScans = new ArrayList<>();
	private final Map<UUID, ScoutedContext> lastScoutByPlayer = new HashMap<>();
	private final Map<UUID, ActiveBeacon> activeBeacons = new HashMap<>();
	private final Map<Long, Map<Long, SurfaceSample>> chunkCache = new HashMap<>();
	private final ExecutorService workerPool;

	public ScoutManager(ExecutorService workerPool) {
		this.workerPool = workerPool;
	}

	public void startScout(CommandSourceStack source, ServerLevel level, ServerPlayer player, int radius) {
		int clampedRadius = Math.max(24, Math.min(SiteSampler.MAX_RADIUS, radius));
		BlockPos center = player != null ? player.blockPosition() : BlockPos.containing(source.getPosition());
		StructureLocator locator = buildStructureLocator(level, center);
		SiteSampler sampler = new SiteSampler(center.getX(), center.getZ(), clampedRadius, SiteSampler.DEFAULT_STEP);

		UUID playerId = player != null ? player.getUUID() : null;
		activeScans.removeIf(scan -> (playerId != null && playerId.equals(scan.requesterId)));
		activeScans.add(new ActiveScan(playerId, player == null ? source : null, level, center, sampler, locator));

		source.sendSuccess(
				() -> Component.literal("Scouting terrain within " + clampedRadius + " blocks..."),
				false);
	}

	public void onEndWorldTick(ServerLevel level) {
		Iterator<ActiveScan> it = activeScans.iterator();
		while (it.hasNext()) {
			ActiveScan scan = it.next();
			if (scan.level != level) {
				continue;
			}
			boolean done = scan.sampler.scanSlice(
					(x, z) -> readCachedColumn(level, x, z),
					SiteSampler.DEFAULT_COLUMNS_PER_TICK);
			if (done) {
				it.remove();
				finishScanOffThread(scan);
			}
			break; // process at most one scan slice per world tick to keep tick budget < 2 ms
		}

		// Pulse particle columns for top scouted plots
		Iterator<Map.Entry<UUID, ActiveBeacon>> beaconIt = activeBeacons.entrySet().iterator();
		while (beaconIt.hasNext()) {
			Map.Entry<UUID, ActiveBeacon> entry = beaconIt.next();
			ActiveBeacon beacon = entry.getValue();
			if (beacon.level != level) {
				continue;
			}
			if (beacon.remainingTicks <= 0) {
				beaconIt.remove();
				continue;
			}
			if (beacon.remainingTicks % 10 == 0) {
				ServerPlayer recipient = level.getServer().getPlayerList().getPlayer(entry.getKey());
				if (recipient != null) {
					spawnPlotParticles(level, recipient, beacon.plots);
				}
			}
			entry.setValue(new ActiveBeacon(level, beacon.plots, beacon.remainingTicks - 1));
		}
	}

	public Optional<Plot> getPlotForPlayer(UUID playerId, String plotId) {
		ScoutedContext ctx = lastScoutByPlayer.get(playerId);
		if (ctx == null || plotId == null || plotId.isBlank()) {
			return Optional.empty();
		}
		for (Plot p : ctx.plots()) {
			if (p.id().equals(plotId)) {
				return Optional.of(p);
			}
		}
		return Optional.empty();
	}

	public Optional<ScoutedContext> getContextForPlayer(UUID playerId) {
		return Optional.ofNullable(lastScoutByPlayer.get(playerId));
	}

	public void invalidateChunkAt(int blockX, int blockZ) {
		long chunkKey = pack(blockX >> 4, blockZ >> 4);
		chunkCache.remove(chunkKey);
	}

	public void clearPlayer(UUID playerId) {
		lastScoutByPlayer.remove(playerId);
		activeBeacons.remove(playerId);
		activeScans.removeIf(s -> playerId.equals(s.requesterId));
	}

	public void reset() {
		activeScans.clear();
		lastScoutByPlayer.clear();
		activeBeacons.clear();
		chunkCache.clear();
	}

	private void finishScanOffThread(ActiveScan scan) {
		MinecraftServer server = scan.level.getServer();
		workerPool.submit(() -> {
			List<Plot> plots = SiteScorer.findTopPlots(
					scan.sampler.grid(),
					SiteScorer.DEFAULT_PLOT_WIDTH,
					SiteScorer.DEFAULT_PLOT_DEPTH,
					SiteScorer.DEFAULT_TOP_N,
					SiteScorer.DEFAULT_LEVEL_LIMIT,
					scan.structures);

			server.execute(() -> {
				String note = scan.structures.isSeedKnown()
						? "Found " + plots.size() + " top build plots."
						: "Found " + plots.size() + " plots (multiplayer seed unknown; structure bonuses skipped).";

				if (scan.requesterId != null) {
					lastScoutByPlayer.put(scan.requesterId, new ScoutedContext(plots, scan.structures));
					if (!plots.isEmpty()) {
						activeBeacons.put(scan.requesterId, new ActiveBeacon(scan.level, plots, BEACON_DURATION_TICKS));
					}
					ServerPlayer player = server.getPlayerList().getPlayer(scan.requesterId);
					if (player != null) {
						List<PlotInfo> dtos = new ArrayList<>(plots.size());
						for (Plot p : plots) {
							dtos.add(new PlotInfo(
									p.id(),
									p.rank(),
									p.origin(),
									p.width(),
									p.depth(),
									p.score(),
									p.terrain().id(),
									p.biomeId(),
									p.recommendedFacing().name().toLowerCase(),
									p.needsStilts(),
									p.suggestedStyle(),
									p.summary()));
						}
						ServerPlayNetworking.send(player, new AiBuilderPackets.ScoutResultPayload(
								scan.structures.isSeedKnown(), note, dtos));
						player.sendSystemMessage(Component.literal(note));
						for (Plot p : plots) {
							player.sendSystemMessage(Component.literal(String.format(
									" #%d [%d,%d,%d] %s (facing %s%s)",
									p.rank(),
									p.origin().x(), p.origin().y(), p.origin().z(),
									p.summary(),
									p.recommendedFacing().name().toLowerCase(),
									p.needsStilts() ? ", stilts" : "")));
						}
					}
				} else if (scan.consoleSource != null) {
					scan.consoleSource.sendSuccess(() -> Component.literal(note), false);
					for (Plot p : plots) {
						scan.consoleSource.sendSuccess(() -> Component.literal(String.format(
								" #%d [%d,%d,%d] %s",
								p.rank(), p.origin().x(), p.origin().y(), p.origin().z(), p.summary())), false);
					}
				}
			});
		});
	}

	private SurfaceSample readCachedColumn(ServerLevel level, int x, int z) {
		long chunkKey = pack(x >> 4, z >> 4);
		long coordKey = pack(x, z);
		Map<Long, SurfaceSample> perChunk = chunkCache.get(chunkKey);
		if (perChunk != null) {
			SurfaceSample cached = perChunk.get(coordKey);
			if (cached != null) {
				return cached;
			}
		}

		BlockPos probe = new BlockPos(x, level.getSeaLevel(), z);
		if (!level.isLoaded(probe)) {
			return null;
		}
		int solidY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);

		BlockPos topPos = new BlockPos(x, Math.max(level.getMinBuildHeight(), surfaceY - 1), z);
		BlockPos solidPos = new BlockPos(x, Math.max(level.getMinBuildHeight(), solidY - 1), z);
		BlockState topState = level.getBlockState(topPos);
		BlockState solidState = level.getBlockState(solidPos);

		FluidState fluid = level.getFluidState(topPos);
		if (fluid.isEmpty()) {
			fluid = level.getFluidState(solidPos);
		}
		boolean isLava = fluid.is(FluidTags.LAVA) || topState.is(Blocks.LAVA) || solidState.is(Blocks.LAVA);
		int fluidDepth = (!fluid.isEmpty() && fluid.is(FluidTags.WATER)) ? Math.max(1, surfaceY - solidY + 1) : 0;
		boolean hasLeafOrLog = topState.is(BlockTags.LEAVES) || topState.is(BlockTags.LOGS)
				|| solidState.is(BlockTags.LOGS) || solidState.is(BlockTags.LEAVES);

		String biomeId = level.getBiome(solidPos).unwrapKey()
				.map(k -> k.location().toString())
				.orElse("minecraft:plains");
		String surfaceBlock = BuiltInRegistries.BLOCK.getKey(solidState.getBlock()).toString();

		SurfaceSample sample = new SurfaceSample(x, z, solidY, surfaceBlock, biomeId, fluidDepth, isLava, hasLeafOrLog);
		chunkCache.computeIfAbsent(chunkKey, ignored -> new HashMap<>()).put(coordKey, sample);
		return sample;
	}

	private static StructureLocator buildStructureLocator(ServerLevel level, BlockPos center) {
		MinecraftServer server = level.getServer();
		boolean seedKnown = server.isSingleplayer();
		List<NearbyStructure> found = new ArrayList<>();

		if (seedKnown) {
			try {
				BlockPos village = level.findNearestMapStructure(StructureTags.VILLAGE, center, 10, false);
				if (village != null) {
					found.add(new NearbyStructure("village", village.getX(), village.getZ(), 28));
				}
				BlockPos portal = level.findNearestMapStructure(StructureTags.RUINED_PORTAL, center, 8, false);
				if (portal != null) {
					found.add(new NearbyStructure("portal", portal.getX(), portal.getZ(), 6));
				}
			} catch (Exception e) {
				AiBuilderMod.LOGGER.debug("Structure lookup skipped: {}", e.getMessage());
			}
		}

		// Quick loaded-block probe for player-built Nether portals within 32 blocks
		BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
		outer:
		for (int dx = -32; dx <= 32; dx += 4) {
			for (int dz = -32; dz <= 32; dz += 4) {
				for (int dy = -8; dy <= 16; dy += 4) {
					m.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
					if (level.isLoaded(m) && level.getBlockState(m).is(Blocks.NETHER_PORTAL)) {
						found.add(new NearbyStructure("portal", m.getX(), m.getZ(), 4));
						break outer;
					}
				}
			}
		}
		return new StructureLocator(found, seedKnown);
	}

	private static void spawnPlotParticles(ServerLevel level, ServerPlayer player, List<Plot> plots) {
		for (Plot plot : plots) {
			int ox = plot.origin().x();
			int oy = plot.origin().y() + 1;
			int oz = plot.origin().z();
			int cx = ox + plot.width() / 2;
			int cz = oz + plot.depth() / 2;
			var particle = plot.rank() == 1 ? ParticleTypes.HAPPY_VILLAGER : ParticleTypes.END_ROD;
			for (int h = 0; h < 6; h += 2) {
				level.sendParticles(player, particle, false, cx + 0.5, oy + h, cz + 0.5, 2, 0.2, 0.4, 0.2, 0.01);
			}
			level.sendParticles(player, ParticleTypes.END_ROD, false, ox + 0.5, oy + 1, oz + 0.5, 1, 0.0, 0.5, 0.0, 0.01);
			level.sendParticles(player, ParticleTypes.END_ROD, false, ox + plot.width() - 0.5, oy + 1, oz + plot.depth() - 0.5, 1, 0.0, 0.5, 0.0, 0.01);
		}
	}

	private static long pack(int x, int z) {
		return (((long) x) << 32) | (z & 0xFFFFFFFFL);
	}
}
