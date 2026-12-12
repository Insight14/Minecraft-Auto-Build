package dev.you.aibuilder.compile;

import dev.you.aibuilder.place.Placement;

import java.util.List;
import java.util.Objects;

/**
 * Single logical construction step containing bottom-up sorted local placements.
 */
public record Step(String label, List<Placement> placements) {
	public Step {
		Objects.requireNonNull(label, "label");
		placements = List.copyOf(placements);
	}
}
