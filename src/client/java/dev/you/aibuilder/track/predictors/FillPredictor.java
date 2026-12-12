package dev.you.aibuilder.track.predictors;

import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.track.PlacedBlock;
import dev.you.aibuilder.track.ScopeLevel;
import dev.you.aibuilder.track.Suggestion;
import dev.you.aibuilder.track.WorldQuery;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;

/**
 * Detects an enclosed 2D planar cavity (floor, ceiling, or wall opening) up to LAYER cap and fills it.
 */
public final class FillPredictor implements Predictor {
	private enum Plane {
		HORIZONTAL_Y,
		WALL_Z,
		WALL_X
	}

	private static final int MAX_PLANE_RADIUS = 16;

	@Override
	public Optional<Suggestion> predict(PredictionContext ctx) {
		List<PlacedBlock> recent = ctx.recent();
		if (recent.size() < 4) {
			return Optional.empty();
		}

		PlacedBlock last = recent.get(recent.size() - 1);
		ScopeLevel scope = ctx.clampScope(ScopeLevel.LAYER);
		int cap = ctx.capFor(scope);
		if (cap < 2) {
			return Optional.empty();
		}

		// Try horizontal floor/roof plane first, then vertical wall planes.
		for (Plane plane : Plane.values()) {
			Optional<Suggestion> hit = tryPlane(ctx, last, plane, scope, cap);
			if (hit.isPresent()) {
				return hit;
			}
		}
		return Optional.empty();
	}

	private Optional<Suggestion> tryPlane(
			PredictionContext ctx,
			PlacedBlock last,
			Plane plane,
			ScopeLevel scope,
			int cap) {
		WorldQuery world = ctx.world();
		BlockCoord origin = last.pos();
		int[][] dirs = planeOffsets(plane);

		for (int[] d : seedOffsets(plane)) {
			BlockCoord seed = origin.offset(d[0], d[1], d[2]);
			if (!BlockStateUtil.canPlaceSafely(world, seed)) {
				continue;
			}
			FloodResult result = boundedFlood(world, origin, seed, dirs, cap);
			if (result != null && result.cells().size() >= 2 && result.cells().size() <= cap) {
				String fillBlock = chooseFillBlock(last, result.boundaryStates(), ctx.recent(), plane, origin);
				if (fillBlock == null || fillBlock.isBlank()) {
					continue;
				}
				List<Placement> placements = new ArrayList<>(result.cells().size());
				for (BlockCoord cell : result.cells()) {
					placements.add(new Placement(cell, fillBlock));
				}
				double confidence = "floor".equals(ctx.preferredKind()) || "wall".equals(ctx.preferredKind())
						? 0.88
						: 0.81;
				String planeName = plane == Plane.HORIZONTAL_Y ? "floor/roof" : "wall";
				String label = String.format("Fill enclosed %s (%d blocks)", planeName, placements.size());
				return Optional.of(new Suggestion("fill-" + System.nanoTime(), scope, placements, confidence, label));
			}
		}
		return Optional.empty();
	}

	private record FloodResult(List<BlockCoord> cells, Map<String, Integer> boundaryStates) {
	}

	private static FloodResult boundedFlood(
			WorldQuery world,
			BlockCoord anchor,
			BlockCoord seed,
			int[][] dirs,
			int cap) {
		Queue<BlockCoord> queue = new ArrayDeque<>();
		Set<BlockCoord> visited = new LinkedHashSet<>();
		Map<String, Integer> boundaryCounts = new HashMap<>();

		queue.add(seed);
		visited.add(seed);

		while (!queue.isEmpty()) {
			BlockCoord curr = queue.poll();
			for (int[] d : dirs) {
				BlockCoord nb = curr.offset(d[0], d[1], d[2]);
				if (visited.contains(nb)) {
					continue;
				}
				if (Math.abs(nb.x() - anchor.x()) > MAX_PLANE_RADIUS
						|| Math.abs(nb.y() - anchor.y()) > MAX_PLANE_RADIUS
						|| Math.abs(nb.z() - anchor.z()) > MAX_PLANE_RADIUS) {
					return null; // Leaked outside search radius -> unenclosed.
				}
				if (BlockStateUtil.canPlaceSafely(world, nb)) {
					if (visited.size() >= cap) {
						return null; // Exceeds layer cap or unenclosed -> abort cleanly.
					}
					visited.add(nb);
					queue.add(nb);
				} else if (world.isSolidOrOccupied(nb)) {
					String state = world.getBlockState(nb);
					if (state != null && !state.isBlank()) {
						boundaryCounts.merge(state, 1, Integer::sum);
					}
				} else {
					// Protected or out-of-world boundary: treat cavity as unenclosed so we never leak across edges.
					return null;
				}
			}
		}

		return new FloodResult(List.copyOf(visited), boundaryCounts);
	}

	private static String chooseFillBlock(
			PlacedBlock last,
			Map<String, Integer> boundaryCounts,
			List<PlacedBlock> recent,
			Plane plane,
			BlockCoord origin) {
		// If the player just placed the block type inside or along the enclosed plane, prefer it.
		if (!BlockStateUtil.isStair(last.stateSpec())) {
			return last.stateSpec();
		}
		String best = null;
		int bestCount = -1;
		for (Map.Entry<String, Integer> entry : boundaryCounts.entrySet()) {
			if (entry.getValue() > bestCount && !BlockStateUtil.isStair(entry.getKey())) {
				best = entry.getKey();
				bestCount = entry.getValue();
			}
		}
		if (best != null) {
			return best;
		}
		for (int i = recent.size() - 1; i >= 0; i--) {
			PlacedBlock b = recent.get(i);
			boolean samePlane = switch (plane) {
				case HORIZONTAL_Y -> b.pos().y() == origin.y();
				case WALL_Z -> b.pos().z() == origin.z();
				case WALL_X -> b.pos().x() == origin.x();
			};
			if (samePlane) {
				return b.stateSpec();
			}
		}
		return last.stateSpec();
	}

	private static int[][] planeOffsets(Plane plane) {
		return switch (plane) {
			case HORIZONTAL_Y -> new int[][] { { 1, 0, 0 }, { -1, 0, 0 }, { 0, 0, 1 }, { 0, 0, -1 } };
			case WALL_Z -> new int[][] { { 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 } };
			case WALL_X -> new int[][] { { 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 }, { 0, 0, -1 } };
		};
	}

	private static int[][] seedOffsets(Plane plane) {
		return switch (plane) {
			case HORIZONTAL_Y -> new int[][] {
					{ 1, 0, 0 }, { -1, 0, 0 }, { 0, 0, 1 }, { 0, 0, -1 },
					{ 1, 0, 1 }, { 1, 0, -1 }, { -1, 0, 1 }, { -1, 0, -1 }
			};
			case WALL_Z -> new int[][] {
					{ 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 },
					{ 1, 1, 0 }, { 1, -1, 0 }, { -1, 1, 0 }, { -1, -1, 0 }
			};
			case WALL_X -> new int[][] {
					{ 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 }, { 0, 0, -1 },
					{ 0, 1, 1 }, { 0, 1, -1 }, { 0, -1, 1 }, { 0, -1, -1 }
			};
		};
	}
}
