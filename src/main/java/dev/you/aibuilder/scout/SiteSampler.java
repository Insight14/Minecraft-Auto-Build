package dev.you.aibuilder.scout;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Chunked surface sampler that scans a radius in small per-tick column slices
 * so server ticks stay under the ~2 ms budget.
 */
public final class SiteSampler {
	public static final int DEFAULT_RADIUS = 96;
	public static final int MAX_RADIUS = 256;
	public static final int DEFAULT_STEP = 3;
	public static final int DEFAULT_COLUMNS_PER_TICK = 256;

	@FunctionalInterface
	public interface ColumnReader {
		SurfaceSample readColumn(int x, int z);
	}

	private final SampleGrid grid;
	private final Deque<long[]> pendingCoords = new ArrayDeque<>();
	private final int totalColumns;
	private int sampledColumns = 0;

	public SiteSampler(int centerX, int centerZ, int radius, int step) {
		int clampedRadius = Math.max(24, Math.min(MAX_RADIUS, radius));
		int clampedStep = Math.max(2, Math.min(4, step));
		this.grid = new SampleGrid(centerX, centerZ, clampedRadius, clampedStep);

		int margin = ((clampedRadius + 16 + clampedStep - 1) / clampedStep) * clampedStep;
		for (int x = centerX - margin; x <= centerX + margin; x += clampedStep) {
			for (int z = centerZ - margin; z <= centerZ + margin; z += clampedStep) {
				pendingCoords.addLast(new long[]{x, z});
			}
		}
		this.totalColumns = pendingCoords.size();
	}

	public boolean scanSlice(ColumnReader reader, int maxColumns) {
		Objects.requireNonNull(reader, "reader");
		int budget = Math.max(1, maxColumns);
		int count = 0;
		while (count < budget && !pendingCoords.isEmpty()) {
			long[] coord = pendingCoords.pollFirst();
			int x = (int) coord[0];
			int z = (int) coord[1];
			SurfaceSample existing = grid.getNearest(x, z);
			if (existing == null || existing.x() != x || existing.z() != z) {
				SurfaceSample sample = reader.readColumn(x, z);
				if (sample != null) {
					grid.put(sample);
				}
			}
			sampledColumns++;
			count++;
		}
		return pendingCoords.isEmpty();
	}

	public boolean isDone() {
		return pendingCoords.isEmpty();
	}

	public int sampledColumns() {
		return sampledColumns;
	}

	public int totalColumns() {
		return totalColumns;
	}

	public SampleGrid grid() {
		return grid;
	}
}
