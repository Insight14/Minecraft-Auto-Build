package dev.you.aibuilder.place;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Identifier for a single logical placement batch (a build or accepted autocomplete unit).
 */
public record BatchId(String id, String label) {
	private static final AtomicLong SEQUENCE = new AtomicLong(1L);

	public BatchId {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(label, "label");
	}

	public static BatchId next(String label) {
		long seq = SEQUENCE.getAndIncrement();
		return new BatchId("batch-" + seq, label == null ? "" : label);
	}
}
