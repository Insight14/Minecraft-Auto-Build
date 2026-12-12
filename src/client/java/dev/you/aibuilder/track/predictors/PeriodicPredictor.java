package dev.you.aibuilder.track.predictors;

import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.track.PlacedBlock;
import dev.you.aibuilder.track.PlacementTracker.StructureBounds;
import dev.you.aibuilder.track.ScopeLevel;
import dev.you.aibuilder.track.Suggestion;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Detects 3+ repeating placements at constant spacing (posts, beams, windows) and continues to next anchor.
 */
public final class PeriodicPredictor implements Predictor {
	private static final int MIN_STRIDE = 2;
	private static final int MAX_STRIDE = 6;
	private static final int DEFAULT_UNBOUNDED_REPEATS = 4;

	@Override
	public Optional<Suggestion> predict(PredictionContext ctx) {
		List<PlacedBlock> recent = ctx.recent();
		if (recent.size() < 3) {
			return Optional.empty();
		}

		PlacedBlock last = recent.get(recent.size() - 1);
		List<PlacedBlock> sameBlock = new ArrayList<>();
		for (PlacedBlock b : recent) {
			if (BlockStateUtil.sameBaseBlock(b.stateSpec(), last.stateSpec())
					&& b.pos().y() == last.pos().y()) {
				sameBlock.add(b);
			}
		}
		if (sameBlock.size() < 3) {
			return Optional.empty();
		}

		PlacedBlock prev = sameBlock.get(sameBlock.size() - 2);
		PlacedBlock prev2 = sameBlock.get(sameBlock.size() - 3);
		int dx1 = last.pos().x() - prev.pos().x();
		int dz1 = last.pos().z() - prev.pos().z();
		int dx2 = prev.pos().x() - prev2.pos().x();
		int dz2 = prev.pos().z() - prev2.pos().z();

		// Must lie strictly along X or Z with identical stride between MIN_STRIDE..MAX_STRIDE.
		if (dx1 != dx2 || dz1 != dz2) {
			return Optional.empty();
		}
		if ((dx1 != 0 && dz1 != 0) || (dx1 == 0 && dz1 == 0)) {
			return Optional.empty();
		}
		int stride = Math.max(Math.abs(dx1), Math.abs(dz1));
		if (stride < MIN_STRIDE || stride > MAX_STRIDE) {
			return Optional.empty();
		}

		int stepX = Integer.compare(dx1, 0);
		int stepZ = Integer.compare(dz1, 0);
		// Ensure gap cells immediately behind `last` are not filled with the same block (otherwise it's a solid line).
		for (int g = 1; g < stride; g++) {
			BlockCoord gap = last.pos().offset(-stepX * g, 0, -stepZ * g);
			if (BlockStateUtil.sameBaseBlock(ctx.world().getBlockState(gap), last.stateSpec())) {
				return Optional.empty();
			}
		}

		int repeatCount = 3;
		for (int i = sameBlock.size() - 4; i >= 0; i--) {
			PlacedBlock curr = sameBlock.get(i + 1);
			PlacedBlock earlier = sameBlock.get(i);
			if (curr.pos().x() - earlier.pos().x() == dx1
					&& curr.pos().z() - earlier.pos().z() == dz1) {
				repeatCount++;
			} else {
				break;
			}
		}

		ScopeLevel scope = ctx.clampScope(ScopeLevel.ROW);
		int hardCap = ctx.capFor(scope);
		int maxSteps = computeMaxSteps(last.pos(), dx1, dz1, ctx.bounds(), hardCap);

		List<Placement> placements = new ArrayList<>();
		for (int k = 1; k <= maxSteps; k++) {
			BlockCoord target = last.pos().offset(dx1 * k, 0, dz1 * k);
			if (!BlockStateUtil.canPlaceSafely(ctx.world(), target)) {
				break;
			}
			placements.add(new Placement(target, last.stateSpec()));
		}

		if (placements.isEmpty()) {
			return Optional.empty();
		}

		double confidence = repeatCount >= 4 ? 0.86 : 0.78;
		if ("fence".equals(ctx.preferredKind())) {
			confidence = Math.min(0.95, confidence + 0.06);
		}
		String label = String.format("Repeat pattern every %d (%d blocks)", stride, placements.size());
		return Optional.of(new Suggestion("periodic-" + System.nanoTime(), scope, placements, confidence, label));
	}

	private static int computeMaxSteps(
			BlockCoord last,
			int dx,
			int dz,
			StructureBounds bounds,
			int hardCap) {
		if (bounds != null) {
			if (dx > 0 && last.x() < bounds.maxX()) {
				return Math.min(hardCap, (bounds.maxX() - last.x()) / dx);
			}
			if (dx < 0 && last.x() > bounds.minX()) {
				return Math.min(hardCap, (last.x() - bounds.minX()) / (-dx));
			}
			if (dz > 0 && last.z() < bounds.maxZ()) {
				return Math.min(hardCap, (bounds.maxZ() - last.z()) / dz);
			}
			if (dz < 0 && last.z() > bounds.minZ()) {
				return Math.min(hardCap, (last.z() - bounds.minZ()) / (-dz));
			}
		}
		return Math.min(hardCap, DEFAULT_UNBOUNDED_REPEATS);
	}
}
