package dev.you.aibuilder.place;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Bounded stack of placement batches storing previous block states for reverse-order undo.
 */
public final class UndoStack {
	public static final int DEFAULT_MAX_BATCHES = 50;

	public record UndoEntry(BlockCoord pos, String previousStateSpec) {
		public UndoEntry {
			Objects.requireNonNull(pos, "pos");
			Objects.requireNonNull(previousStateSpec, "previousStateSpec");
		}
	}

	public record UndoBatch(BatchId id, String dimensionId, List<UndoEntry> entries) {
		public UndoBatch {
			Objects.requireNonNull(id, "id");
			Objects.requireNonNull(dimensionId, "dimensionId");
			entries = List.copyOf(entries);
		}
	}

	public record UndoResult(BatchId id, String dimensionId, int restoredCount, int skippedUnloadedCount) {
	}

	private static final class MutableBatch {
		final BatchId id;
		final String dimensionId;
		final List<UndoEntry> entries = new ArrayList<>();

		MutableBatch(BatchId id, String dimensionId) {
			this.id = id;
			this.dimensionId = dimensionId;
		}

		UndoBatch toImmutable() {
			return new UndoBatch(id, dimensionId, entries);
		}
	}

	private final int maxBatches;
	private final Map<BatchId, MutableBatch> batches = new LinkedHashMap<>();

	public UndoStack() {
		this(DEFAULT_MAX_BATCHES);
	}

	public UndoStack(int maxBatches) {
		if (maxBatches <= 0) {
			throw new IllegalArgumentException("maxBatches must be positive: " + maxBatches);
		}
		this.maxBatches = maxBatches;
	}

	public synchronized void record(BatchId batchId, String dimensionId, BlockCoord pos, String previousStateSpec) {
		Objects.requireNonNull(batchId, "batchId");
		Objects.requireNonNull(dimensionId, "dimensionId");
		MutableBatch batch = batches.get(batchId);
		if (batch == null) {
			while (batches.size() >= maxBatches) {
				Iterator<BatchId> it = batches.keySet().iterator();
				if (it.hasNext()) {
					it.next();
					it.remove();
				}
			}
			batch = new MutableBatch(batchId, dimensionId);
			batches.put(batchId, batch);
		}
		batch.entries.add(new UndoEntry(pos, previousStateSpec));
	}

	public synchronized Optional<UndoBatch> popLast() {
		if (batches.isEmpty()) {
			return Optional.empty();
		}
		BatchId lastKey = null;
		for (BatchId key : batches.keySet()) {
			lastKey = key;
		}
		MutableBatch removed = batches.remove(lastKey);
		return Optional.of(removed.toImmutable());
	}

	public synchronized Optional<UndoBatch> pop(BatchId batchId) {
		Objects.requireNonNull(batchId, "batchId");
		MutableBatch removed = batches.remove(batchId);
		return removed == null ? Optional.empty() : Optional.of(removed.toImmutable());
	}

	public synchronized Optional<BatchId> peekLastId() {
		if (batches.isEmpty()) {
			return Optional.empty();
		}
		BatchId lastKey = null;
		for (BatchId key : batches.keySet()) {
			lastKey = key;
		}
		return Optional.ofNullable(lastKey);
	}

	public synchronized int size() {
		return batches.size();
	}

	public synchronized void clear() {
		batches.clear();
	}

	/**
	 * Replays a popped batch in reverse order so multi-block/dependent blocks restore cleanly.
	 */
	public static UndoResult replay(UndoBatch batch, WorldBlockAccess world) {
		Objects.requireNonNull(batch, "batch");
		Objects.requireNonNull(world, "world");
		int restored = 0;
		int skippedUnloaded = 0;
		List<UndoEntry> entries = batch.entries();
		for (int i = entries.size() - 1; i >= 0; i--) {
			UndoEntry entry = entries.get(i);
			if (!world.isLoaded(entry.pos())) {
				skippedUnloaded++;
				continue;
			}
			if (world.setBlockState(entry.pos(), entry.previousStateSpec())) {
				restored++;
			}
		}
		return new UndoResult(batch.id(), batch.dimensionId(), restored, skippedUnloaded);
	}
}
