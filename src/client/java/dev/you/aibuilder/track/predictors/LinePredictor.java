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
 * Detects 3+ collinear placements of the same block on a cardinal axis and extends until obstruction or cap.
 */
public final class LinePredictor implements Predictor {
	private static final int DEFAULT_UNBOUNDED_HORIZ = 8;
	private static final int DEFAULT_UNBOUNDED_VERT = 6;

	@Override
	public Optional<Suggestion> predict(PredictionContext ctx) {
		List<PlacedBlock> recent = ctx.recent();
		if (recent.size() < 3) {
			return Optional.empty();
		}

		PlacedBlock pLast = recent.get(recent.size() - 1);
		PlacedBlock pPrev = recent.get(recent.size() - 2);
		int dx = pLast.pos().x() - pPrev.pos().x();
		int dy = pLast.pos().y() - pPrev.pos().y();
		int dz = pLast.pos().z() - pPrev.pos().z();

		// Must step exactly 1 block along one cardinal axis with same block type.
		if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != 1) {
			return Optional.empty();
		}
		if (!BlockStateUtil.sameBaseBlock(pLast.stateSpec(), pPrev.stateSpec())) {
			return Optional.empty();
		}

		int runLength = 2;
		for (int i = recent.size() - 3; i >= 0; i--) {
			PlacedBlock curr = recent.get(i + 1);
			PlacedBlock earlier = recent.get(i);
			if (!BlockStateUtil.sameBaseBlock(pLast.stateSpec(), earlier.stateSpec())) {
				break;
			}
			if (curr.pos().x() - earlier.pos().x() == dx
					&& curr.pos().y() - earlier.pos().y() == dy
					&& curr.pos().z() - earlier.pos().z() == dz) {
				runLength++;
			} else {
				break;
			}
		}

		if (runLength < 3) {
			return Optional.empty();
		}

		boolean vertical = dy != 0;
		ScopeLevel scope = ctx.clampScope(vertical ? ScopeLevel.COLUMN : ScopeLevel.ROW);
		int hardCap = ctx.capFor(scope);
		int targetLimit = computeTargetLimit(pLast.pos(), dx, dy, dz, ctx.bounds(), hardCap, vertical);

		List<Placement> placements = new ArrayList<>();
		String stateSpec = pLast.stateSpec();
		for (int i = 1; i <= targetLimit; i++) {
			BlockCoord next = pLast.pos().offset(dx * i, dy * i, dz * i);
			if (!BlockStateUtil.canPlaceSafely(ctx.world(), next)) {
				break;
			}
			placements.add(new Placement(next, stateSpec));
		}

		if (placements.isEmpty()) {
			return Optional.empty();
		}

		double confidence = switch (runLength) {
			case 3 -> 0.72;
			case 4 -> 0.80;
			case 5 -> 0.86;
			default -> 0.90;
		};
		if ("wall".equals(ctx.preferredKind()) || "column".equals(ctx.preferredKind())) {
			confidence = Math.min(0.96, confidence + 0.06);
		}
		if (ctx.intent() != null && ctx.intent().axis() != null) {
			String ax = ctx.intent().axis();
			boolean axisMatch = ("x".equals(ax) && dx != 0)
					|| ("y".equals(ax) && dy != 0)
					|| ("z".equals(ax) && dz != 0);
			if (axisMatch) {
				confidence = Math.min(0.97, confidence + 0.04);
			}
		}

		String noun = vertical ? "column" : "line";
		String label = String.format("Continue %s (%d blocks)", noun, placements.size());
		return Optional.of(new Suggestion("line-" + System.nanoTime(), scope, placements, confidence, label));
	}

	private static int computeTargetLimit(
			BlockCoord lastPos,
			int dx,
			int dy,
			int dz,
			StructureBounds bounds,
			int hardCap,
			boolean vertical) {
		if (bounds != null) {
			int distToBounds = 0;
			if (dx > 0 && lastPos.x() < bounds.maxX()) {
				distToBounds = bounds.maxX() - lastPos.x();
			} else if (dx < 0 && lastPos.x() > bounds.minX()) {
				distToBounds = lastPos.x() - bounds.minX();
			} else if (dy > 0 && lastPos.y() < bounds.maxY()) {
				distToBounds = bounds.maxY() - lastPos.y();
			} else if (dy < 0 && lastPos.y() > bounds.minY()) {
				distToBounds = lastPos.y() - bounds.minY();
			} else if (dz > 0 && lastPos.z() < bounds.maxZ()) {
				distToBounds = bounds.maxZ() - lastPos.z();
			} else if (dz < 0 && lastPos.z() > bounds.minZ()) {
				distToBounds = lastPos.z() - bounds.minZ();
			}
			if (distToBounds > 0) {
				return Math.min(hardCap, distToBounds);
			}
		}
		return Math.min(hardCap, vertical ? DEFAULT_UNBOUNDED_VERT : DEFAULT_UNBOUNDED_HORIZ);
	}
}
