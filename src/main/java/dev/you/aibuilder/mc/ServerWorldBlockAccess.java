package dev.you.aibuilder.mc;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.you.aibuilder.AiBuilderMod;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.WorldBlockAccess;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

/**
 * Thin adapter connecting pure-Java {@link WorldBlockAccess} to a Minecraft {@link ServerLevel}.
 */
public final class ServerWorldBlockAccess implements WorldBlockAccess {
	public static final int PLACE_FLAGS =
			Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
	private static final int MAX_CACHE_SIZE = 4096;

	private final ServerLevel level;
	private final HolderLookup<Block> blockLookup;
	private final Map<String, BlockState> parseCache = new HashMap<>();

	public ServerWorldBlockAccess(ServerLevel level) {
		this.level = level;
		this.blockLookup = level.registryAccess().lookupOrThrow(Registries.BLOCK);
	}

	@Override
	public boolean isLoaded(BlockCoord pos) {
		return level.isLoaded(toBlockPos(pos));
	}

	@Override
	public String getBlockState(BlockCoord pos) {
		BlockState state = level.getBlockState(toBlockPos(pos));
		return BlockStateParser.serialize(state);
	}

	@Override
	public boolean setBlockState(BlockCoord pos, String stateSpec) {
		BlockPos mcPos = toBlockPos(pos);
		if (level.isOutsideBuildHeight(mcPos)) {
			return false;
		}
		BlockState state = resolveState(stateSpec);
		if (state == null) {
			return false;
		}
		return level.setBlock(mcPos, state, PLACE_FLAGS);
	}

	private BlockState resolveState(String stateSpec) {
		BlockState cached = parseCache.get(stateSpec);
		if (cached != null) {
			return cached;
		}
		try {
			BlockState parsed = BlockStateParser.parseForBlock(blockLookup, stateSpec, false).blockState();
			if (parseCache.size() >= MAX_CACHE_SIZE) {
				parseCache.clear();
			}
			parseCache.put(stateSpec, parsed);
			return parsed;
		} catch (CommandSyntaxException e) {
			AiBuilderMod.LOGGER.warn("Failed to parse block state '{}': {}", stateSpec, e.getMessage());
			return null;
		}
	}

	private static BlockPos toBlockPos(BlockCoord pos) {
		return new BlockPos(pos.x(), pos.y(), pos.z());
	}
}
