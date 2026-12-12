package dev.you.aibuilder.place;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-Java store for pending server-side build previews awaiting client Confirm or Cancel packets.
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
			List<Placement> relativePlacements,
			List<StepSummary> steps) {
		public PendingPreview {
			Objects.requireNonNull(planId, "planId");
			Objects.requireNonNull(dimensionId, "dimensionId");
			Objects.requireNonNull(origin, "origin");
			relativePlacements = List.copyOf(relativePlacements);
			steps = List.copyOf(steps);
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
