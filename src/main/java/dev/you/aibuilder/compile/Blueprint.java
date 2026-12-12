package dev.you.aibuilder.compile;

import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.PendingPreviewStore.StepSummary;
import dev.you.aibuilder.place.Placement;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Compiled, ordered list of construction steps ready for ghost preview or {@code PlacementQueue}.
 */
public record Blueprint(int width, int depth, List<Step> steps) {
	public Blueprint {
		steps = List.copyOf(steps);
	}

	public int totalBlocks() {
		int sum = 0;
		for (Step step : steps) {
			sum += step.placements().size();
		}
		return sum;
	}

	public List<StepSummary> stepSummaries() {
		List<StepSummary> list = new ArrayList<>(steps.size());
		for (Step step : steps) {
			list.add(new StepSummary(step.label(), step.placements().size()));
		}
		return List.copyOf(list);
	}

	public List<Placement> allRelativePlacements(Facing facing) {
		Objects.requireNonNull(facing, "facing");
		List<Placement> out = new ArrayList<>(totalBlocks());
		for (Step step : steps) {
			for (Placement p : step.placements()) {
				BlockCoord rotatedPos = facing.rotateLocal(p.pos(), width, depth);
				String rotatedState = facing.rotateStateSpec(p.stateSpec());
				out.add(new Placement(rotatedPos, rotatedState));
			}
		}
		return List.copyOf(out);
	}

	public List<Placement> toWorldPlacements(BlockCoord origin, Facing facing) {
		Objects.requireNonNull(origin, "origin");
		Objects.requireNonNull(facing, "facing");
		List<Placement> relative = allRelativePlacements(facing);
		List<Placement> out = new ArrayList<>(relative.size());
		for (Placement p : relative) {
			out.add(new Placement(p.pos().offset(origin.x(), origin.y(), origin.z()), p.stateSpec()));
		}
		return List.copyOf(out);
	}
}
