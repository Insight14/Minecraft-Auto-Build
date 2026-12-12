package dev.you.aibuilder.place;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Server-side throttled block placement queue with step-level progress events.
 */
public final class PlacementQueue {
	public static final int DEFAULT_BLOCKS_PER_TICK = 40;
	public static final int DEFAULT_FAST_BUILD_BLOCKS_PER_TICK = 400;
	public static final String DEFAULT_DIMENSION = "minecraft:overworld";

	public enum ProgressEventType {
		STEP_STARTED,
		STEP_DONE,
		STEP_FAILED,
		BUILD_DONE,
		BUILD_CANCELLED
	}

	public record StepInput(String label, List<Placement> placements) {
		public StepInput {
			Objects.requireNonNull(label, "label");
			placements = List.copyOf(placements);
		}
	}

	@FunctionalInterface
	public interface ProgressListener {
		void onProgress(ProgressEventType eventType, int stepIndex, int blocksPlaced, int blocksTotal, String statusText);
	}

	public record QueuedPlacement(BatchId batchId, String dimensionId, int stepIndex, Placement placement) {
		public QueuedPlacement {
			Objects.requireNonNull(batchId, "batchId");
			Objects.requireNonNull(dimensionId, "dimensionId");
			Objects.requireNonNull(placement, "placement");
		}
	}

	public record TickResult(int placedCount, int skippedFailedCount, boolean pausedUnloaded, List<BatchId> completedBatches) {
	}

	private static final class BatchTracker {
		int total;
		int processed;
		int currentStep = -1;
		final Map<Integer, Integer> stepRemaining = new HashMap<>();
		final Map<Integer, String> stepLabels = new HashMap<>();
		final ProgressListener listener;

		BatchTracker(int total, ProgressListener listener) {
			this.total = total;
			this.listener = listener;
		}
	}

	private final Deque<QueuedPlacement> queue = new ArrayDeque<>();
	private final Map<BatchId, BatchTracker> activeBatches = new HashMap<>();
	private final UndoStack undo;
	private int blocksPerTick;
	private boolean fastBuild;

	public PlacementQueue(UndoStack undo) {
		this(undo, DEFAULT_BLOCKS_PER_TICK);
	}

	public PlacementQueue(UndoStack undo, int blocksPerTick) {
		this.undo = Objects.requireNonNull(undo, "undo");
		setBlocksPerTick(blocksPerTick);
	}

	public int getBlocksPerTick() {
		return blocksPerTick;
	}

	public void setBlocksPerTick(int blocksPerTick) {
		if (blocksPerTick <= 0) {
			throw new IllegalArgumentException("blocksPerTick must be positive: " + blocksPerTick);
		}
		this.blocksPerTick = blocksPerTick;
	}

	public boolean isFastBuild() {
		return fastBuild;
	}

	public void setFastBuild(boolean fastBuild) {
		this.fastBuild = fastBuild;
	}

	public int pendingCount() {
		return queue.size();
	}

	public void enqueue(BatchId id, List<Placement> list) {
		enqueue(id, DEFAULT_DIMENSION, list);
	}

	public void enqueue(BatchId id, String dimensionId, List<Placement> list) {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(dimensionId, "dimensionId");
		Objects.requireNonNull(list, "list");
		if (list.isEmpty()) {
			return;
		}
		for (Placement placement : list) {
			queue.addLast(new QueuedPlacement(id, dimensionId, -1, placement));
		}
		BatchTracker tracker = activeBatches.computeIfAbsent(id, ignored -> new BatchTracker(0, null));
		tracker.total += list.size();
	}

	public void enqueueSteps(BatchId id, String dimensionId, List<StepInput> steps, ProgressListener listener) {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(dimensionId, "dimensionId");
		Objects.requireNonNull(steps, "steps");

		int total = 0;
		for (StepInput step : steps) {
			total += step.placements().size();
		}
		if (total == 0) {
			if (listener != null) {
				listener.onProgress(ProgressEventType.BUILD_DONE, Math.max(0, steps.size() - 1), 0, 0, "Build complete (0 blocks)");
			}
			return;
		}

		BatchTracker tracker = new BatchTracker(total, listener);
		for (int stepIdx = 0; stepIdx < steps.size(); stepIdx++) {
			StepInput step = steps.get(stepIdx);
			if (step.placements().isEmpty()) {
				continue;
			}
			tracker.stepLabels.put(stepIdx, step.label());
			tracker.stepRemaining.put(stepIdx, step.placements().size());
			for (Placement p : step.placements()) {
				queue.addLast(new QueuedPlacement(id, dimensionId, stepIdx, p));
			}
		}
		activeBatches.put(id, tracker);
	}

	public int cancelBatch(BatchId id) {
		Objects.requireNonNull(id, "id");
		int removed = 0;
		Iterator<QueuedPlacement> it = queue.iterator();
		while (it.hasNext()) {
			if (it.next().batchId().equals(id)) {
				it.remove();
				removed++;
			}
		}
		BatchTracker tracker = activeBatches.remove(id);
		if (tracker != null && tracker.listener != null) {
			tracker.listener.onProgress(
					ProgressEventType.BUILD_CANCELLED,
					tracker.currentStep,
					tracker.processed,
					tracker.total,
					"Build cancelled (" + tracker.processed + "/" + tracker.total + " blocks placed)");
		}
		return removed;
	}

	public void clear() {
		queue.clear();
		activeBatches.clear();
	}

	public TickResult onServerTick(WorldBlockAccess world) {
		Objects.requireNonNull(world, "world");
		if (queue.isEmpty()) {
			return new TickResult(0, 0, false, List.of());
		}

		int budget = fastBuild ? Math.max(blocksPerTick * 10, DEFAULT_FAST_BUILD_BLOCKS_PER_TICK) : blocksPerTick;
		int processed = 0;
		int placed = 0;
		int failed = 0;
		boolean pausedUnloaded = false;
		List<BatchId> completed = new ArrayList<>();

		while (processed < budget && !queue.isEmpty()) {
			QueuedPlacement item = queue.peekFirst();
			BlockCoord pos = item.placement().pos();
			if (!world.isLoaded(pos)) {
				pausedUnloaded = true;
				break;
			}
			queue.pollFirst();
			processed++;

			BatchTracker tracker = activeBatches.get(item.batchId());
			int stepIdx = item.stepIndex();
			if (tracker != null && stepIdx >= 0 && tracker.currentStep != stepIdx) {
				tracker.currentStep = stepIdx;
				if (tracker.listener != null) {
					String label = tracker.stepLabels.getOrDefault(stepIdx, "Step " + (stepIdx + 1));
					tracker.listener.onProgress(
							ProgressEventType.STEP_STARTED,
							stepIdx,
							tracker.processed,
							tracker.total,
							"Building: " + label);
				}
			}

			String previousState = world.getBlockState(pos);
			String targetState = item.placement().stateSpec();
			if (targetState.equals(previousState)) {
				failed++;
			} else {
				boolean changed = world.setBlockState(pos, targetState);
				if (changed) {
					undo.record(item.batchId(), item.dimensionId(), pos, previousState);
					placed++;
				} else {
					failed++;
				}
			}

			if (tracker != null) {
				tracker.processed++;
				if (stepIdx >= 0) {
					int left = tracker.stepRemaining.getOrDefault(stepIdx, 1) - 1;
					if (left <= 0) {
						tracker.stepRemaining.remove(stepIdx);
						if (tracker.listener != null) {
							String label = tracker.stepLabels.getOrDefault(stepIdx, "Step " + (stepIdx + 1));
							tracker.listener.onProgress(
									ProgressEventType.STEP_DONE,
									stepIdx,
									tracker.processed,
									tracker.total,
									"Completed: " + label);
						}
					} else {
						tracker.stepRemaining.put(stepIdx, left);
					}
				}
				if (tracker.processed >= tracker.total) {
					activeBatches.remove(item.batchId());
					completed.add(item.batchId());
					if (tracker.listener != null) {
						tracker.listener.onProgress(
								ProgressEventType.BUILD_DONE,
								stepIdx,
								tracker.processed,
								tracker.total,
								"Build complete (" + tracker.total + " blocks)");
					}
				}
			}
		}

		return new TickResult(placed, failed, pausedUnloaded, completed);
	}
}
