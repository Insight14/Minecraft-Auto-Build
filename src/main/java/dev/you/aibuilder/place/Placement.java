package dev.you.aibuilder.place;

import java.util.Objects;

/**
 * A single block placement target with a canonical block state string (e.g. {@code minecraft:oak_planks}).
 */
public record Placement(BlockCoord pos, String stateSpec) {
	public Placement {
		Objects.requireNonNull(pos, "pos");
		Objects.requireNonNull(stateSpec, "stateSpec");
	}
}
