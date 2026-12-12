package dev.you.aibuilder.render;

/**
 * Small rendering abstraction isolating Minecraft/OpenGL ghost rendering internals inside {@code render/}.
 */
public interface GhostRenderer {
	void setGhosts(GhostSet ghosts);

	GhostSet getGhosts();

	void clear();
}
