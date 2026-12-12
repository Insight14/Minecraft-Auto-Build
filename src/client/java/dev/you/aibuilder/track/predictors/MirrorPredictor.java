package dev.you.aibuilder.track.predictors;

import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.track.PlacedBlock;
import dev.you.aibuilder.track.PlacementTracker.StructureBounds;
import dev.you.aibuilder.track.ScopeLevel;
import dev.you.aibuilder.track.Suggestion;
import dev.you.aibuilder.track.WorldQuery;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Mirrors a recent asymmetric burst across an existing symmetric structure's X or Z center axis.
 */
public final class MirrorPredictor implements Predictor {
	private static final int MAX_RECENT_UNIT = 16;
	private static final long BURST_WINDOW_MS = 30_000L;

	@Override
	public Optional<Suggestion> predict(PredictionContext ctx) {
		StructureBounds bounds = ctx.bounds();
		List<PlacedBlock> recent = ctx.recent();
		if (bounds == null || recent.size() < 2) {
			return Optional.empty();
		}

		Optional<Suggestion> xMirror = bounds.width() >= 5
				? tryMirrorAxis(ctx, bounds, recent, true)
				: Optional.empty();
		Optional<Suggestion> zMirror = bounds.depth() >= 5
				? tryMirrorAxis(ctx, bounds, recent, false)
				: Optional.empty();

		if (xMirror.isEmpty()) {
			return zMirror;
		}
		if (zMirror.isEmpty()) {
			return xMirror;
		}
		return xMirror.get().confidence() >= zMirror.get().confidence() ? xMirror : zMirror;
	}

	private Optional<Suggestion> tryMirrorAxis(
			PredictionContext ctx,
			StructureBounds bounds,
			List<PlacedBlock> recent,
			boolean mirrorAlongX) {
		// Require perimeter/anchor symmetry on the ground/base level before suggesting mirror edits.
		if (!hasAxisSymmetryAnchors(ctx.world(), bounds, mirrorAlongX)) {
			return Optional.empty();
		}

		long latestTs = recent.get(recent.size() - 1).timestampMs();
		int centerDouble = mirrorAlongX
				? bounds.minX() + bounds.maxX()
				: bounds.minZ() + bounds.maxZ();

		ScopeLevel scope = ctx.clampScope(ScopeLevel.SECTION);
		int cap = ctx.capFor(scope);

		List<Placement> placements = new ArrayList<>();
		Set<BlockCoord> seen = new LinkedHashSet<>();

		for (int i = recent.size() - 1; i >= 0 && recent.size() - i <= MAX_RECENT_UNIT; i--) {
			PlacedBlock src = recent.get(i);
			if (latestTs - src.timestampMs() > BURST_WINDOW_MS) {
				break;
			}
			int coord = mirrorAlongX ? src.pos().x() : src.pos().z();
			// Skip blocks lying exactly on the center symmetry plane.
			if (coord * 2 == centerDouble) {
				continue;
			}
			BlockCoord mirroredPos = mirrorAlongX
					? new BlockCoord(bounds.mirrorX(src.pos().x()), src.pos().y(), src.pos().z())
					: new BlockCoord(src.pos().x(), src.pos().y(), bounds.mirrorZ(src.pos().z()));
			if (!seen.contains(mirroredPos) && BlockStateUtil.canPlaceSafely(ctx.world(), mirroredPos)) {
				seen.add(mirroredPos);
				String mirroredState = BlockStateUtil.mirrorStateSpec(src.stateSpec(), mirrorAlongX, !mirrorAlongX);
				placements.add(new Placement(mirroredPos, mirroredState));
				if (placements.size() >= cap) {
					break;
				}
			}
		}

		if (placements.size() < 2) {
			return Optional.empty();
		}

		double confidence = placements.size() >= 4 ? 0.80 : 0.70;
		String axisLabel = mirrorAlongX ? "X" : "Z";
		String label = String.format("Mirror %d blocks across %s axis", placements.size(), axisLabel);
		return Optional.of(new Suggestion("mirror-" + System.nanoTime(), scope, placements, confidence, label));
	}

	private static boolean hasAxisSymmetryAnchors(WorldQuery world, StructureBounds bounds, boolean mirrorAlongX) {
		int symmetricPairs = 0;
		for (int y = bounds.minY(); y <= Math.min(bounds.minY() + 1, bounds.maxY()); y++) {
			if (mirrorAlongX) {
				for (int z : new int[] { bounds.minZ(), bounds.maxZ() }) {
					BlockCoord a = new BlockCoord(bounds.minX(), y, z);
					BlockCoord b = new BlockCoord(bounds.maxX(), y, z);
					if (world.isSolidOrOccupied(a) && world.isSolidOrOccupied(b)) {
						symmetricPairs++;
					}
				}
			} else {
				for (int x : new int[] { bounds.minX(), bounds.maxX() }) {
					BlockCoord a = new BlockCoord(x, y, bounds.minZ());
					BlockCoord b = new BlockCoord(x, y, bounds.maxZ());
					if (world.isSolidOrOccupied(a) && world.isSolidOrOccupied(b)) {
						symmetricPairs++;
					}
				}
			}
		}
		return symmetricPairs >= 2;
	}
}
