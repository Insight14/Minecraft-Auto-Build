package dev.you.aibuilder.track;

import dev.you.aibuilder.place.BlockCoord;

/**
 * A single block placed manually by the player on the client.
 */
public record PlacedBlock(BlockCoord pos, String stateSpec, long timestampMs) {
}
