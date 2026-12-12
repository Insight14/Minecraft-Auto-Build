package dev.you.aibuilder.place;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-Java store for pending server-side build previews awaiting client Confirm, Edit/Recompile, or Cancel.
 */
public final class PendingPreviewStore {
	public record StepSummary(String label, int blockCount) {
		public StepSummary {
			Objects.requireNonNull(label, "label");
		}
	}

	public record PendingPreview(
			String planId,
			String dimensionId,
			BlockCoord origin,
			String facingName,
			String biomeId,
			String planJson,
			String statusNote,
			List<Placement> relativePlacements,
			List<StepSummary> steps,
			List<PlacementQueue.StepInput> relativeStepInputs) {
		public PendingPreview {
			Objects.requireNonNull(planId, "planId");
			Objects.requireNonNull(dimensionId, "dimensionId");
			Objects.requireNonNull(origin, "origin");
			facingName = facingName == null ? "north" : facingName;
			biomeId = biomeId == null ? "minecraft:plains" : biomeId;
			planJson = planJson == null ? "" : planJson;
			statusNote = statusNote == null ? "" : statusNote;
			relativePlacements = List.copyOf(relativePlacements);
			steps = List.copyOf(steps);
			relativeStepInputs = relativeStepInputs == null ? List.of() : List.copyOf(relativeStepInputs);
		}

		public PendingPreview(
				String planId,
				String dimensionId,
				BlockCoord origin,
				List<Placement> relativePlacements,
				List<StepSummary> steps) {
			this(planId, dimensionId, origin, "north", "minecraft:plains", "", "", relativePlacements, steps, List.of());
		}

		public List<Placement> absolutePlacements() {
			List<Placement> result = new ArrayList<>(relativePlacements.size());
			for (Placement p : relativePlacements) {
				result.add(new Placement(
						p.pos().offset(origin.x(), origin.y(), origin.z()),
						p.stateSpec()));
			}
			return List.copyOf(result);
		}

		public List<PlacementQueue.StepInput> absoluteStepInputs() {
			if (relativeStepInputs.isEmpty()) {
				return List.of(new PlacementQueue.StepInput("Build", absolutePlacements()));
			}
			List<PlacementQueue.StepInput> out = new ArrayList<>(relativeStepInputs.size());
			for (PlacementQueue.StepInput step : relativeStepInputs) {
				List<Placement> abs = new ArrayList<>(step.placements().size());
				for (Placement p : step.placements()) {
					abs.add(new Placement(p.pos().offset(origin.x(), origin.y(), origin.z()), p.stateSpec()));
				}
				out.add(new PlacementQueue.StepInput(step.label(), abs));
			}
			return List.copyOf(out);
		}
	}

	private final Map<UUID, PendingPreview> activeByPlayer = new ConcurrentHashMap<>();

	public void put(UUID playerId, PendingPreview preview) {
		Objects.requireNonNull(playerId, "playerId");
		Objects.requireNonNull(preview, "preview");
		activeByPlayer.put(playerId, preview);
	}

	public Optional<PendingPreview> get(UUID playerId) {
		return Optional.ofNullable(activeByPlayer.get(playerId));
	}

	public Optional<PendingPreview> takeMatching(UUID playerId, String planId) {
		Objects.requireNonNull(playerId, "playerId");
		PendingPreview current = activeByPlayer.get(playerId);
		if (current == null) {
			return Optional.empty();
		}
		if (planId != null && !planId.isEmpty() && !current.planId().equals(planId)) {
			return Optional.empty();
		}
		return activeByPlayer.remove(playerId, current) ? Optional.of(current) : Optional.empty();
	}

	public void clearPlayer(UUID playerId) {
		activeByPlayer.remove(playerId);
	}

	public void clearAll() {
		activeByPlayer.clear();
	}
}
