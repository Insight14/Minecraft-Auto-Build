package dev.you.aibuilder.plan;

/**
 * A single building story with wall, corner, and floor slab block ids.
 */
public record Floor(int height, String wallBlock, String cornerBlock, String floorBlock) {
}
