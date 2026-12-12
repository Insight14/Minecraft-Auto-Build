package dev.you.aibuilder.track.predictors;

import dev.you.aibuilder.llm.BuildIntent;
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
 * Tier-2 intent-guided predictor activated once {@link dev.you.aibuilder.track.IntentInferer}
 * classifies an ambiguous manual build (e.g. partial roof_gable, wall, tower, staircase).
 */
public final class IntentPredictor implements Predictor {
	private static final double MIN_INTENT_CONFIDENCE = 0.55;

	@Override
	public Optional<Suggestion> predict(PredictionContext ctx) {
		BuildIntent intent = ctx.intent();
		if (intent == null || intent.confidence() < MIN_INTENT_CONFIDENCE) {
			return Optional.empty();
		}
		List<PlacedBlock> recent = ctx.recent();
		if (recent.size() < 2) {
			return Optional.empty();
		}

		String kind = intent.kind() == null ? "" : intent.kind().toLowerCase();
		return switch (kind) {
			case "roof_gable", "roof_hip" -> predictRoofSection(ctx, intent, recent);
			case "wall" -> predictWallContinuation(ctx, intent, recent);
			case "tower", "column" -> predictTowerOrColumn(ctx, intent, recent);
			case "stairs" -> predictStaircase(ctx, intent, recent);
			default -> Optional.empty();
		};
	}

	private Optional<Suggestion> predictRoofSection(
			PredictionContext ctx,
			BuildIntent intent,
			List<PlacedBlock> recent) {
		PlacedBlock stairRef = null;
		for (int i = recent.size() - 1; i >= 0; i--) {
			if (BlockStateUtil.isStair(recent.get(i).stateSpec())) {
				stairRef = recent.get(i);
				break;
			}
		}
		if (stairRef == null) {
			return Optional.empty();
		}
		String facing = BlockStateUtil.property(stairRef.stateSpec(), "facing");
		int stepX = BlockStateUtil.directionStepX(facing);
		int stepZ = BlockStateUtil.directionStepZ(facing);
		if (stepX == 0 && stepZ == 0) {
			return Optional.empty();
		}

		boolean slopeAlongX = stepX != 0;
		StructureBounds bounds = ctx.bounds();
		int perpMin = slopeAlongX ? stairRef.pos().z() : stairRef.pos().x();
		int perpMax = perpMin;
		if (bounds != null) {
			perpMin = slopeAlongX ? bounds.minZ() : bounds.minX();
			perpMax = slopeAlongX ? bounds.maxZ() : bounds.maxX();
		}
		if (perpMax == perpMin) {
			int len = Math.max(3, Math.min(9, intent.estimatedLength()));
			perpMax = perpMin + len - 1;
		}

		ScopeLevel scope = ctx.maxScope().ordinal() >= ScopeLevel.SECTION.ordinal()
				? ScopeLevel.SECTION
				: ctx.clampScope(ScopeLevel.ROW);
		int cap = ctx.capFor(scope);
		int layers = scope == ScopeLevel.ROW ? 1 : Math.min(4, Math.max(2, intent.estimatedWidth() / 2));

		List<Placement> blocks = new ArrayList<>();
		Set<BlockCoord> seen = new LinkedHashSet<>();
		for (int layer = 0; layer <= layers && blocks.size() < cap; layer++) {
			BlockCoord anchor = stairRef.pos().offset(stepX * layer, layer, stepZ * layer);
			int minP = Math.min(perpMin, perpMax);
			int maxP = Math.max(perpMin, perpMax);
			for (int p = minP; p <= maxP && blocks.size() < cap; p++) {
				BlockCoord pos = slopeAlongX
						? new BlockCoord(anchor.x(), anchor.y(), p)
						: new BlockCoord(p, anchor.y(), anchor.z());
				if (!seen.contains(pos) && BlockStateUtil.canPlaceSafely(ctx.world(), pos)) {
					seen.add(pos);
					blocks.add(new Placement(pos, stairRef.stateSpec()));
				}
			}
		}

		if (blocks.isEmpty()) {
			return Optional.empty();
		}
		double conf = Math.min(0.84, 0.56 + intent.confidence() * 0.28);
		String label = String.format("AI %s slope (%d blocks)", intent.kind(), blocks.size());
		return Optional.of(new Suggestion("intent-roof-" + System.nanoTime(), scope, blocks, conf, label));
	}

	private Optional<Suggestion> predictWallContinuation(
			PredictionContext ctx,
			BuildIntent intent,
			List<PlacedBlock> recent) {
		PlacedBlock last = recent.get(recent.size() - 1);
		PlacedBlock prev = recent.get(recent.size() - 2);
		int dx = Integer.compare(last.pos().x() - prev.pos().x(), 0);
		int dz = Integer.compare(last.pos().z() - prev.pos().z(), 0);

		// Prefer recent horizontal cardinal step; fallback to inferred axis (+direction away from bounds center).
		if (Math.abs(dx) + Math.abs(dz) != 1) {
			String axis = intent.axis() == null ? "x" : intent.axis().toLowerCase();
			dx = "x".equals(axis) ? 1 : 0;
			dz = "z".equals(axis) ? 1 : 0;
		}
		if (dx == 0 && dz == 0) {
			return Optional.empty();
		}

		ScopeLevel scope = ctx.clampScope(ScopeLevel.ROW);
		int cap = ctx.capFor(scope);
		int targetLen = Math.min(cap, Math.max(3, intent.estimatedLength() - 1));

		List<Placement> blocks = new ArrayList<>();
		for (int i = 1; i <= targetLen; i++) {
			BlockCoord next = last.pos().offset(dx * i, 0, dz * i);
			if (!BlockStateUtil.canPlaceSafely(ctx.world(), next)) {
				break;
			}
			blocks.add(new Placement(next, last.stateSpec()));
		}
		if (blocks.isEmpty()) {
			return Optional.empty();
		}
		double conf = Math.min(0.82, 0.54 + intent.confidence() * 0.28);
		String label = String.format("AI continue wall (%d blocks)", blocks.size());
		return Optional.of(new Suggestion("intent-wall-" + System.nanoTime(), scope, blocks, conf, label));
	}

	private Optional<Suggestion> predictTowerOrColumn(
			PredictionContext ctx,
			BuildIntent intent,
			List<PlacedBlock> recent) {
		StructureBounds bounds = ctx.bounds();
		if ("tower".equals(intent.kind()) && bounds != null && bounds.width() >= 3 && bounds.depth() >= 3) {
			int topY = bounds.maxY();
			List<PlacedBlock> topLayer = new ArrayList<>();
			for (PlacedBlock b : recent) {
				if (b.pos().y() == topY) {
					topLayer.add(b);
				}
			}
			if (topLayer.size() >= 4) {
				ScopeLevel scope = ctx.clampScope(ScopeLevel.LAYER);
				int cap = ctx.capFor(scope);
				List<Placement> blocks = new ArrayList<>();
				Set<BlockCoord> seen = new LinkedHashSet<>();
				for (PlacedBlock b : topLayer) {
					if (blocks.size() >= cap) {
						break;
					}
					BlockCoord up = b.pos().offset(0, 1, 0);
					if (!seen.contains(up) && BlockStateUtil.canPlaceSafely(ctx.world(), up)) {
						seen.add(up);
						blocks.add(new Placement(up, b.stateSpec()));
					}
				}
				if (!blocks.isEmpty()) {
					double conf = Math.min(0.83, 0.56 + intent.confidence() * 0.27);
					return Optional.of(new Suggestion(
							"intent-tower-" + System.nanoTime(),
							scope,
							blocks,
							conf,
							String.format("AI raise tower layer (%d blocks)", blocks.size())));
				}
			}
		}

		// Column fallback from last 2 vertical blocks
		PlacedBlock last = recent.get(recent.size() - 1);
		PlacedBlock prev = recent.get(recent.size() - 2);
		if (last.pos().x() == prev.pos().x()
				&& last.pos().z() == prev.pos().z()
				&& last.pos().y() == prev.pos().y() + 1) {
			ScopeLevel scope = ctx.clampScope(ScopeLevel.COLUMN);
			int cap = Math.min(ctx.capFor(scope), Math.max(3, intent.estimatedLength()));
			List<Placement> blocks = new ArrayList<>();
			for (int i = 1; i <= cap; i++) {
				BlockCoord up = last.pos().offset(0, i, 0);
				if (!BlockStateUtil.canPlaceSafely(ctx.world(), up)) {
					break;
				}
				blocks.add(new Placement(up, last.stateSpec()));
			}
			if (!blocks.isEmpty()) {
				double conf = Math.min(0.82, 0.55 + intent.confidence() * 0.27);
				return Optional.of(new Suggestion(
						"intent-col-" + System.nanoTime(),
						scope,
						blocks,
						conf,
						String.format("AI extend column (%d blocks)", blocks.size())));
			}
		}
		return Optional.empty();
	}

	private Optional<Suggestion> predictStaircase(
			PredictionContext ctx,
			BuildIntent intent,
			List<PlacedBlock> recent) {
		PlacedBlock last = recent.get(recent.size() - 1);
		PlacedBlock prev = recent.get(recent.size() - 2);
		int dx = last.pos().x() - prev.pos().x();
		int dy = last.pos().y() - prev.pos().y();
		int dz = last.pos().z() - prev.pos().z();
		if (Math.abs(dy) != 1 || (Math.abs(dx) + Math.abs(dz) != 1)) {
			return Optional.empty();
		}
		ScopeLevel scope = ctx.clampScope(ScopeLevel.ROW);
		int cap = Math.min(ctx.capFor(scope), Math.max(3, Math.min(8, intent.estimatedLength())));
		List<Placement> blocks = new ArrayList<>();
		for (int i = 1; i <= cap; i++) {
			BlockCoord next = last.pos().offset(dx * i, dy * i, dz * i);
			if (!BlockStateUtil.canPlaceSafely(ctx.world(), next)) {
				break;
			}
			blocks.add(new Placement(next, last.stateSpec()));
		}
		if (blocks.isEmpty()) {
			return Optional.empty();
		}
		double conf = Math.min(0.83, 0.55 + intent.confidence() * 0.28);
		return Optional.of(new Suggestion(
				"intent-stairs-" + System.nanoTime(),
				scope,
				blocks,
				conf,
				String.format("AI continue stairs (%d blocks)", blocks.size())));
	}
}
