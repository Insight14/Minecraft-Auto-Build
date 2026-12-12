package dev.you.aibuilder.llm;

/**
 * Compact 3D grid encoding of recently placed blocks for Tier 2 intent inference.
 */
public record RecentBlocks(int sizeX, int sizeY, int sizeZ, String encodedLayers, String legend) {
}
