package dev.you.aibuilder.mc;

import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.track.WorldQuery;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Thin client-side adapter connecting pure-Java {@link WorldQuery} to {@link ClientLevel}.
 */
public final class ClientWorldQuery implements WorldQuery {
	private final ClientLevel level;

	public ClientWorldQuery(ClientLevel level) {
		this.level = level;
	}

	@Override
	public boolean isEmptyOrReplaceable(BlockCoord pos) {
		BlockPos mcPos = toBlockPos(pos);
		if (level.isOutsideBuildHeight(mcPos) || !level.isLoaded(mcPos)) {
			return false;
		}
		BlockState state = level.getBlockState(mcPos);
		return state.isAir() || state.canBeReplaced();
	}

	@Override
	public boolean isSolidOrOccupied(BlockCoord pos) {
		BlockPos mcPos = toBlockPos(pos);
		if (level.isOutsideBuildHeight(mcPos) || !level.isLoaded(mcPos)) {
			return false;
		}
		BlockState state = level.getBlockState(mcPos);
		return !state.isAir() && !state.canBeReplaced();
	}

	@Override
	public String getBlockState(BlockCoord pos) {
		BlockPos mcPos = toBlockPos(pos);
		if (level.isOutsideBuildHeight(mcPos) || !level.isLoaded(mcPos)) {
			return "minecraft:air";
		}
		return BlockStateParser.serialize(level.getBlockState(mcPos));
	}

	@Override
	public int minBuildY() {
		return level.getMinBuildHeight();
	}

	@Override
	public int maxBuildY() {
		return level.getMaxBuildHeight() - 1;
	}

	private static BlockPos toBlockPos(BlockCoord pos) {
		return new BlockPos(pos.x(), pos.y(), pos.z());
	}
}
