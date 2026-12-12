package dev.you.aibuilder.render;

import dev.you.aibuilder.place.BlockCoord;

import java.util.Objects;

/**
 * Single ghost block specification in world coordinates.
 */
public record GhostEntry(BlockCoord pos, String stateSpec, GhostOwner owner, float alpha) {
	public GhostEntry {
		Objects.requireNonNull(pos, "pos");
		Objects.requireNonNull(stateSpec, "stateSpec");
		Objects.requireNonNull(owner, "owner");
		if (alpha <= 0.0F || alpha > 1.0F) {
			throw new IllegalArgumentException("alpha must be in (0, 1]: " + alpha);
		}
	}
}
