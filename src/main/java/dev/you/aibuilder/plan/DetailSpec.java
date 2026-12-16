package dev.you.aibuilder.plan;

/**
 * Pro-builder architectural detailing toggles controlling wall depth, trims, foliage, and water features.
 */
public record DetailSpec(
		boolean proudFrame,
		boolean windowShutters,
		boolean flowerBoxes,
		boolean chimney,
		boolean weatheredStone,
		boolean skylight,
		boolean pool) {

	public static DetailSpec defaultFor(String style, String archetype) {
		boolean isModern = "modern".equalsIgnoreCase(style) || "modern".equalsIgnoreCase(archetype);
		return new DetailSpec(
				!isModern,
				!isModern,
				!isModern,
				!isModern,
				"rustic".equalsIgnoreCase(style) || "medieval".equalsIgnoreCase(style),
				"treehouse".equalsIgnoreCase(archetype),
				false);
	}
}
