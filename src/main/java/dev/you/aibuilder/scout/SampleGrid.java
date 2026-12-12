package dev.you.aibuilder.scout;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * Cached surface-sample lookup grid keyed by world (x, z) and chunk coordinate for fast invalidation.
 */
public final class SampleGrid {
	private final int centerX;
	private final int centerZ;
	private final int radius;
	private final int step;
	private final Map<Long, SurfaceSample> byCoord = new HashMap<>();
	private final Map<Long, Map<Long, SurfaceSample>> byChunk = new HashMap<>();

	public SampleGrid(int centerX, int centerZ, int radius, int step) {
		this.centerX = centerX;
		this.centerZ = centerZ;
		this.radius = radius;
		this.step = Math.max(1, step);
	}

	public int centerX() {
		return centerX;
	}

	public int centerZ() {
		return centerZ;
	}

	public int radius() {
		return radius;
	}

	public int step() {
		return step;
	}

	public void put(SurfaceSample sample) {
		long key = pack(sample.x(), sample.z());
		byCoord.put(key, sample);
		long chunkKey = pack(sample.x() >> 4, sample.z() >> 4);
		byChunk.computeIfAbsent(chunkKey, ignored -> new HashMap<>()).put(key, sample);
	}

	public SurfaceSample getNearest(int x, int z) {
		SurfaceSample exact = byCoord.get(pack(x, z));
		if (exact != null) {
			return exact;
		}
		int gx = snap(x, centerX);
		int gz = snap(z, centerZ);
		SurfaceSample snapped = byCoord.get(pack(gx, gz));
		if (snapped != null) {
			return snapped;
		}
		for (int dx = -step; dx <= step; dx += step) {
			for (int dz = -step; dz <= step; dz += step) {
				SurfaceSample s = byCoord.get(pack(gx + dx, gz + dz));
				if (s != null) {
					return s;
				}
			}
		}
		return null;
	}

	public void invalidateChunk(int chunkX, int chunkZ) {
		Map<Long, SurfaceSample> chunkSamples = byChunk.remove(pack(chunkX, chunkZ));
		if (chunkSamples != null) {
			for (Long coordKey : chunkSamples.keySet()) {
				byCoord.remove(coordKey);
			}
		}
	}

	public Collection<SurfaceSample> allSamples() {
		return byCoord.values();
	}

	public int size() {
		return byCoord.size();
	}

	private int snap(int v, int origin) {
		int rel = v - origin;
		return origin + Math.round((float) rel / step) * step;
	}

	public static long pack(int x, int z) {
		return (((long) x) << 32) | (z & 0xFFFFFFFFL);
	}
}
