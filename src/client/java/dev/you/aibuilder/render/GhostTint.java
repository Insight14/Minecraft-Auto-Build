package dev.you.aibuilder.render;

/**
 * Visual tint categories for ghost blocks and bounding outlines.
 */
public enum GhostTint {
	GREEN(0.25F, 0.95F, 0.35F),
	RED_ORANGE(0.95F, 0.32F, 0.15F),
	BLUE(0.25F, 0.60F, 0.98F);

	private final float r;
	private final float g;
	private final float b;

	GhostTint(float r, float g, float b) {
		this.r = r;
		this.g = g;
		this.b = b;
	}

	public float r() {
		return r;
	}

	public float g() {
		return g;
	}

	public float b() {
		return b;
	}
}
