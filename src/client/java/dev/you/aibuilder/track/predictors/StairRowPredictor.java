package dev.you.aibuilder.track.predictors;

import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.track.PlacedBlock;
import dev.you.aibuilder.track.PlacementTracker.StructureBounds;
import dev.you.aibuilder.track.ScopeLevel;
import dev.you.aibuilder.track.Suggestion;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Detects 2+ stairs with matching facing forming either a diagonal slope step or a roof row.
 */
public final class StairRowPredictor implements Predictor {
	private static final int DEFAULT_MAX_SLOPE_LAYERS = 5;

	@Override
	public Optional<Suggestion> predict(PredictionContext ctx) {
		List<PlacedBlock> recent = ctx.recent();
		if (recent.size() < 2) {
			return Optional.empty();
		}

		PlacedBlock last = recent.get(recent.size() - 1);
		if (!BlockStateUtil.isStair(last.stateSpec())) {
			return Optional.empty();
		}
		String facing = BlockStateUtil.property(last.stateSpec(), "facing");
		String half = BlockStateUtil.property(last.stateSpec(), "half");
		if (facing.isEmpty()) {
			return Optional.empty();
		}

		// Collect trailing stairs matching block + facing (+ half).
		List<PlacedBlock> stairs = new ArrayList<>();
		for (int i = recent.size() - 1; i >= 0 && stairs.size() < 16; i--) {
			PlacedBlock b = recent.get(i);
			if (BlockStateUtil.sameBaseBlock(b.stateSpec(), last.stateSpec())
					&& facing.equals(BlockStateUtil.property(b.stateSpec(), "facing"))
					&& half.equals(BlockStateUtil.property(b.stateSpec(), "half"))) {
				stairs.add(b);
			} else if (!stairs.isEmpty()) {
				// Allow skipping non-stair blocks placed earlier than the latest stair burst only by stopping once broken.
				break;
			}
		}
		if (stairs.size() < 2) {
			return Optional.empty();
		}

		PlacedBlock s0 = stairs.get(0); // latest
		PlacedBlock s1 = stairs.get(1); // previous
		int dx = s0.pos().x() - s1.pos().x();
		int dy = s0.pos().y() - s1.pos().y();
		int dz = s0.pos().z() - s1.pos().z();

		// Case 1: Consistent diagonal step (|dy| == 1 and one horizontal axis step == +-1).
		if (Math.abs(dy) == 1 && ((Math.abs(dx) == 1 && dz == 0) || (Math.abs(dz) == 1 && dx == 0))) {
			return predictFromDiagonalSlope(ctx, s0, stairs, facing, dx, dy, dz);
		}

		// Case 2: Horizontal stair row (dy == 0, adjacent step perpendicular to stair facing).
		int faceStepX = BlockStateUtil.directionStepX(facing);
		int faceStepZ = BlockStateUtil.directionStepZ(facing);
		boolean facingAlongX = faceStepX != 0;
		if (dy == 0 && ((facingAlongX && dx == 0 && Math.abs(dz) == 1) || (!facingAlongX && dz == 0 && Math.abs(dx) == 1))) {
			return predictHorizontalRowOrSlope(ctx, s0, stairs, facing, facingAlongX, dx, dz);
		}

		return Optional.empty();
	}

	private Optional<Suggestion> predictFromDiagonalSlope(
			PredictionContext ctx,
			PlacedBlock latest,
			List<PlacedBlock> stairs,
			String facing,
			int dx,
			int dy,
			int dz) {
		boolean slopeAlongX = dx != 0;
		int hStep = slopeAlongX ? dx : dz;
		int vStep = dy;
		StructureBounds bounds = ctx.bounds();

		// Determine ridge span along the perpendicular axis.
		int perpMin = slopeAlongX ? latest.pos().z() : latest.pos().x();
		int perpMax = perpMin;
		for (PlacedBlock st : stairs) {
			int p = slopeAlongX ? st.pos().z() : st.pos().x();
			perpMin = Math.min(perpMin, p);
			perpMax = Math.max(perpMax, p);
		}
		if (bounds != null) {
			int bMin = slopeAlongX ? bounds.minZ() : bounds.minX();
			int bMax = slopeAlongX ? bounds.maxZ() : bounds.maxX();
			// Only adopt wider bounds if bounds extends smoothly across multiple blocks.
			if (bMax - bMin >= 2) {
				perpMin = Math.min(perpMin, bMin);
				perpMax = Math.max(perpMax, bMax);
			}
		}

		// Determine how many slope layers remain toward the ridge.
		int maxLayers = DEFAULT_MAX_SLOPE_LAYERS;
		if (bounds != null) {
			int spanMin = slopeAlongX ? bounds.minX() : bounds.minZ();
			int spanMax = slopeAlongX ? bounds.maxX() : bounds.maxZ();
			int span = spanMax - spanMin + 1;
			if (span >= 4) {
				int center = (spanMin + spanMax) / 2;
				int currAxis = slopeAlongX ? latest.pos().x() : latest.pos().z();
				if (hStep > 0 && currAxis <= center) {
					maxLayers = Math.max(1, (center - currAxis) + (span % 2 == 0 ? 0 : 1));
				} else if (hStep < 0 && currAxis >= center) {
					maxLayers = Math.max(1, (currAxis - center) + (span % 2 == 0 ? 0 : 1));
				}
			}
		}

		ScopeLevel natural = ctx.maxScope().ordinal() >= ScopeLevel.SECTION.ordinal()
				? ScopeLevel.SECTION
				: ctx.clampScope(ScopeLevel.ROW);
		int cap = ctx.capFor(natural);

		List<Placement> placements = new ArrayList<>();
		Set<BlockCoord> seen = new LinkedHashSet<>();

		if (natural == ScopeLevel.ROW || natural == ScopeLevel.COLUMN) {
			// Finish current row along the perpendicular axis first; if already full, propose the next row up.
			collectRow(ctx, latest.pos(), slopeAlongX, perpMin, perpMax, latest.stateSpec(), placements, seen, cap);
			if (placements.isEmpty()) {
				BlockCoord nextAnchor = latest.pos().offset(slopeAlongX ? hStep : 0, vStep, slopeAlongX ? 0 : hStep);
				collectRow(ctx, nextAnchor, slopeAlongX, perpMin, perpMax, latest.stateSpec(), placements, seen, cap);
			}
		} else {
			// Finish current row first, then emit remaining slope layers up to ridge.
			collectRow(ctx, latest.pos(), slopeAlongX, perpMin, perpMax, latest.stateSpec(), placements, seen, cap);
			for (int layer = 1; layer <= maxLayers && placements.size() < cap; layer++) {
				BlockCoord anchor = latest.pos().offset(
						slopeAlongX ? hStep * layer : 0,
						vStep * layer,
						slopeAlongX ? 0 : hStep * layer);
				int addedBefore = placements.size();
				collectRow(ctx, anchor, slopeAlongX, perpMin, perpMax, latest.stateSpec(), placements, seen, cap);
				if (placements.size() == addedBefore && layer > 1) {
					break;
				}
			}
		}

		if (placements.isEmpty()) {
			return Optional.empty();
		}

		double confidence = natural == ScopeLevel.SECTION ? 0.90 : 0.87;
		if ("roof_gable".equals(ctx.preferredKind()) || "roof_hip".equals(ctx.preferredKind())) {
			confidence = Math.min(0.97, confidence + 0.05);
		}
		String label = natural == ScopeLevel.SECTION
				? String.format("Complete roof slope (%d blocks)", placements.size())
				: String.format("Continue roof row (%d blocks)", placements.size());
		return Optional.of(new Suggestion("stair-" + System.nanoTime(), natural, placements, confidence, label));
	}

	private Optional<Suggestion> predictHorizontalRowOrSlope(
			PredictionContext ctx,
			PlacedBlock latest,
			List<PlacedBlock> stairs,
			String facing,
			boolean facingAlongX,
			int stepX,
			int stepZ) {
		ScopeLevel scope = ctx.clampScope(ScopeLevel.ROW);
		int cap = ctx.capFor(scope);
		int limit = Math.min(cap, 8);
		StructureBounds bounds = ctx.bounds();
		if (bounds != null) {
			if (stepX > 0 && latest.pos().x() < bounds.maxX()) {
				limit = Math.min(cap, bounds.maxX() - latest.pos().x());
			} else if (stepX < 0 && latest.pos().x() > bounds.minX()) {
				limit = Math.min(cap, latest.pos().x() - bounds.minX());
			} else if (stepZ > 0 && latest.pos().z() < bounds.maxZ()) {
				limit = Math.min(cap, bounds.maxZ() - latest.pos().z());
			} else if (stepZ < 0 && latest.pos().z() > bounds.minZ()) {
				limit = Math.min(cap, latest.pos().z() - bounds.minZ());
			}
		}

		List<Placement> placements = new ArrayList<>();
		for (int i = 1; i <= limit; i++) {
			BlockCoord next = latest.pos().offset(stepX * i, 0, stepZ * i);
			if (!BlockStateUtil.canPlaceSafely(ctx.world(), next)) {
				break;
			}
			placements.add(new Placement(next, latest.stateSpec()));
		}
		if (placements.isEmpty()) {
			return Optional.empty();
		}
		double confidence = stairs.size() >= 3 ? 0.84 : 0.72;
		if ("roof_gable".equals(ctx.preferredKind()) || "roof_hip".equals(ctx.preferredKind())) {
			confidence = Math.min(0.95, confidence + 0.08);
		}
		String label = String.format("Continue roof row (%d blocks)", placements.size());
		return Optional.of(new Suggestion("stairrow-" + System.nanoTime(), scope, placements, confidence, label));
	}

	private static void collectRow(
			PredictionContext ctx,
			BlockCoord anchor,
			boolean slopeAlongX,
			int perpMin,
			int perpMax,
			String stateSpec,
			List<Placement> out,
			Set<BlockCoord> seen,
			int cap) {
		if (!ctx.world().isWithinBuildHeight(anchor)) {
			return;
		}
		int anchorPerp = slopeAlongX ? anchor.z() : anchor.x();
		// Walk outward from anchor along perpendicular axis so truncation stays contiguous.
		List<Integer> order = new ArrayList<>();
		for (int p = anchorPerp; p <= perpMax; p++) {
			order.add(p);
		}
		for (int p = anchorPerp - 1; p >= perpMin; p--) {
			order.add(p);
		}
		for (int p : order) {
			if (out.size() >= cap) {
				return;
			}
			BlockCoord pos = slopeAlongX
					? new BlockCoord(anchor.x(), anchor.y(), p)
					: new BlockCoord(p, anchor.y(), anchor.z());
			if (!seen.contains(pos) && BlockStateUtil.canPlaceSafely(ctx.world(), pos)) {
				seen.add(pos);
				out.add(new Placement(pos, stateSpec));
			}
		}
	}
}
