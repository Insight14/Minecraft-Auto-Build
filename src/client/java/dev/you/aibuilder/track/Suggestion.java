package dev.you.aibuilder.track;

import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.track.ScopeLevel.ScopeCaps;

import java.util.List;
import java.util.Objects;

/**
 * A proposed autocomplete unit bounded by a {@link ScopeLevel} hard cap.
 */
public record Suggestion(
		String id,
		ScopeLevel scope,
		List<Placement> blocks,
		double confidence,
		String label) {

	public Suggestion {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(scope, "scope");
		Objects.requireNonNull(blocks, "blocks");
		Objects.requireNonNull(label, "label");
		blocks = List.copyOf(blocks);
	}

	public Suggestion truncatedToCap(ScopeCaps caps) {
		int cap = (caps == null ? ScopeCaps.defaults() : caps).forScope(scope);
		if (blocks.size() <= cap) {
			return this;
		}
		return new Suggestion(id, scope, blocks.subList(0, cap), confidence, label);
	}

	public BlockCoord centroid() {
		if (blocks.isEmpty()) {
			return new BlockCoord(0, 0, 0);
		}
		long sumX = 0L;
		long sumY = 0L;
		long sumZ = 0L;
		for (Placement p : blocks) {
			sumX += p.pos().x();
			sumY += p.pos().y();
			sumZ += p.pos().z();
		}
		int n = blocks.size();
		return new BlockCoord(
				(int) Math.round((double) sumX / n),
				(int) Math.round((double) sumY / n),
				(int) Math.round((double) sumZ / n));
	}
}
