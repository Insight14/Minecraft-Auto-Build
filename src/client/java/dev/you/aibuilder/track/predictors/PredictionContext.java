package dev.you.aibuilder.track.predictors;

import dev.you.aibuilder.llm.BuildIntent;
import dev.you.aibuilder.track.PlacedBlock;
import dev.you.aibuilder.track.PlacementTracker.StructureBounds;
import dev.you.aibuilder.track.ScopeLevel;
import dev.you.aibuilder.track.ScopeLevel.ScopeCaps;
import dev.you.aibuilder.track.WorldQuery;

import java.util.List;

/**
 * Immutable snapshot supplied to Tier-1 and Tier-2 autocomplete predictors on each evaluation cycle.
 */
public record PredictionContext(
		List<PlacedBlock> recent,
		StructureBounds bounds,
		WorldQuery world,
		ScopeLevel maxScope,
		ScopeCaps caps,
		String preferredKind,
		BuildIntent intent) {

	public PredictionContext(
			List<PlacedBlock> recent,
			StructureBounds bounds,
			WorldQuery world,
			ScopeLevel maxScope,
			ScopeCaps caps,
			String preferredKind) {
		this(recent, bounds, world, maxScope, caps, preferredKind, null);
	}

	public int capFor(ScopeLevel scope) {
		ScopeLevel effective = scope.ordinal() > maxScope.ordinal() ? maxScope : scope;
		return (caps == null ? ScopeCaps.defaults() : caps).forScope(effective);
	}

	public ScopeLevel clampScope(ScopeLevel natural) {
		return natural.ordinal() > maxScope.ordinal() ? maxScope : natural;
	}
}
