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
 * Server-side throttled block placement queue.
 * Preserves placement order, pauses when chunks are unloaded, and records previous states for undo.
 */
public final class PlacementQueue {
	public static final int DEFAULT_BLOCKS_PER_TICK = 40;
	public static final int DEFAULT_FAST_BUILD_BLOCKS_PER_TICK = 400;
	public static final String DEFAULT_DIMENSION = "minecraft:overworld";

	public record QueuedPlacement(BatchId batchId, String dimensionId, Placement placement) {
		public QueuedPlacement {
			Objects.requireNonNull(batchId, "batchId");
			Objects.requireNonNull(dimensionId, "dimensionId");
			Objects.requireNonNull(placement, "placement");
		}
	}

	public record TickResult(int placedCount, int skippedFailedCount, boolean pausedUnloaded, List<BatchId> completedBatches) {
	}

	private static final class BatchTracker {
		int remaining;

		BatchTracker(int remaining) {
			this.remaining = remaining;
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
			queue.addLast(new QueuedPlacement(id, dimensionId, placement));
		}
		activeBatches.computeIfAbsent(id, ignored -> new BatchTracker(0)).remaining += list.size();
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
		activeBatches.remove(id);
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
				// Pause at the first unloaded block so bottom-up support order is preserved.
				pausedUnloaded = true;
				break;
			}
			queue.pollFirst();
			processed++;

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

			BatchTracker tracker = activeBatches.get(item.batchId());
			if (tracker != null) {
				tracker.remaining--;
				if (tracker.remaining <= 0) {
					activeBatches.remove(item.batchId());
					completed.add(item.batchId());
				}
			}
		}

		return new TickResult(placed, failed, pausedUnloaded, completed);
	}
}
