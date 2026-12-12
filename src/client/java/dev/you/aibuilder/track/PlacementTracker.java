package dev.you.aibuilder.track;

import dev.you.aibuilder.llm.RecentBlocks;
import dev.you.aibuilder.place.BlockCoord;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Tracks the player's last 64 manual block placements and active 5-minute structure bounding box.
 */
public final class PlacementTracker {
	public static final int DEFAULT_MAX_WINDOW = 64;
	public static final long DEFAULT_STRUCTURE_WINDOW_MS = 5L * 60_000L;

	public record StructureBounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
		public int width() {
			return maxX - minX + 1;
		}

		public int height() {
			return maxY - minY + 1;
		}

		public int depth() {
			return maxZ - minZ + 1;
		}

		public boolean contains(BlockCoord pos) {
			return pos.x() >= minX && pos.x() <= maxX
					&& pos.y() >= minY && pos.y() <= maxY
					&& pos.z() >= minZ && pos.z() <= maxZ;
		}

		public int mirrorX(int x) {
			return minX + maxX - x;
		}

		public int mirrorZ(int z) {
			return minZ + maxZ - z;
		}
	}

	private final int maxWindow;
	private final long structureWindowMs;
	private final Deque<PlacedBlock> window = new ArrayDeque<>();
	private final List<PlacedBlock> structureHistory = new ArrayList<>();

	public PlacementTracker() {
		this(DEFAULT_MAX_WINDOW, DEFAULT_STRUCTURE_WINDOW_MS);
	}

	public PlacementTracker(int maxWindow, long structureWindowMs) {
		this.maxWindow = Math.max(8, maxWindow);
		this.structureWindowMs = Math.max(10_000L, structureWindowMs);
	}

	public synchronized void onLocalPlacement(BlockCoord pos, String stateSpec, long timestampMs) {
		Objects.requireNonNull(pos, "pos");
		if (stateSpec == null || stateSpec.isBlank() || stateSpec.endsWith(":air") || "air".equals(stateSpec)) {
			return;
		}
		pruneExpired(timestampMs);
		removeAtPos(window, pos);
		removeAtPos(structureHistory, pos);

		PlacedBlock entry = new PlacedBlock(pos, stateSpec, timestampMs);
		window.addLast(entry);
		while (window.size() > maxWindow) {
			window.removeFirst();
		}
		structureHistory.add(entry);
	}

	public synchronized void onLocalRemoval(BlockCoord pos) {
		if (pos == null) {
			return;
		}
		removeAtPos(window, pos);
		removeAtPos(structureHistory, pos);
	}

	public synchronized List<PlacedBlock> placementsSnapshot() {
		return List.copyOf(window);
	}

	public synchronized int size() {
		return window.size();
	}

	public synchronized long lastPlacementTimestampMs() {
		return window.isEmpty() ? 0L : window.peekLast().timestampMs();
	}

	public synchronized Optional<StructureBounds> activeStructureBounds(long nowMs) {
		pruneExpired(nowMs);
		if (structureHistory.isEmpty()) {
			return Optional.empty();
		}
		int minX = Integer.MAX_VALUE;
		int minY = Integer.MAX_VALUE;
		int minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE;
		int maxY = Integer.MIN_VALUE;
		int maxZ = Integer.MIN_VALUE;
		for (PlacedBlock b : structureHistory) {
			BlockCoord p = b.pos();
			minX = Math.min(minX, p.x());
			minY = Math.min(minY, p.y());
			minZ = Math.min(minZ, p.z());
			maxX = Math.max(maxX, p.x());
			maxY = Math.max(maxY, p.y());
			maxZ = Math.max(maxZ, p.z());
		}
		return Optional.of(new StructureBounds(minX, minY, minZ, maxX, maxY, maxZ));
	}

	/**
	 * Produces an immutable compact 3D ASCII grid snapshot (up to 16x12x16) around recent placements.
	 */
	public synchronized RecentBlocks snapshot(long nowMs) {
		pruneExpired(nowMs);
		if (window.isEmpty()) {
			return new RecentBlocks(0, 0, 0, "", "");
		}
		int minX = Integer.MAX_VALUE;
		int minY = Integer.MAX_VALUE;
		int minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE;
		int maxY = Integer.MIN_VALUE;
		int maxZ = Integer.MIN_VALUE;
		for (PlacedBlock b : window) {
			BlockCoord p = b.pos();
			minX = Math.min(minX, p.x());
			minY = Math.min(minY, p.y());
			minZ = Math.min(minZ, p.z());
			maxX = Math.max(maxX, p.x());
			maxY = Math.max(maxY, p.y());
			maxZ = Math.max(maxZ, p.z());
		}
		PlacedBlock anchor = window.peekLast();
		int sizeX = Math.min(16, Math.max(1, maxX - minX + 1));
		int sizeY = Math.min(12, Math.max(1, maxY - minY + 1));
		int sizeZ = Math.min(16, Math.max(1, maxZ - minZ + 1));

		int originX = Math.max(minX, Math.min(anchor.pos().x() - sizeX / 2, maxX - sizeX + 1));
		int originY = Math.max(minY, Math.min(anchor.pos().y() - sizeY / 2, maxY - sizeY + 1));
		int originZ = Math.max(minZ, Math.min(anchor.pos().z() - sizeZ / 2, maxZ - sizeZ + 1));

		Map<String, Character> symbols = new LinkedHashMap<>();
		char nextSymbol = 'A';
		char[][][] grid = new char[sizeY][sizeZ][sizeX];
		for (int y = 0; y < sizeY; y++) {
			for (int z = 0; z < sizeZ; z++) {
				for (int x = 0; x < sizeX; x++) {
					grid[y][z][x] = '.';
				}
			}
		}

		for (PlacedBlock b : window) {
			int lx = b.pos().x() - originX;
			int ly = b.pos().y() - originY;
			int lz = b.pos().z() - originZ;
			if (lx < 0 || lx >= sizeX || ly < 0 || ly >= sizeY || lz < 0 || lz >= sizeZ) {
				continue;
			}
			Character sym = symbols.get(b.stateSpec());
			if (sym == null) {
				sym = nextSymbol <= 'Z' ? nextSymbol++ : '#';
				symbols.put(b.stateSpec(), sym);
			}
			grid[ly][lz][lx] = sym;
		}

		StringBuilder layers = new StringBuilder();
		for (int y = 0; y < sizeY; y++) {
			if (y > 0) {
				layers.append('\n');
			}
			layers.append("y=").append(originY + y).append('\n');
			for (int z = 0; z < sizeZ; z++) {
				layers.append(grid[y][z]).append('\n');
			}
		}

		StringBuilder legend = new StringBuilder(".=air");
		for (Map.Entry<String, Character> entry : symbols.entrySet()) {
			legend.append(", ").append(entry.getValue()).append('=').append(entry.getKey());
		}
		return new RecentBlocks(sizeX, sizeY, sizeZ, layers.toString().trim(), legend.toString());
	}

	public synchronized void clear() {
		window.clear();
		structureHistory.clear();
	}

	private void pruneExpired(long nowMs) {
		long cutoff = nowMs - structureWindowMs;
		structureHistory.removeIf(b -> b.timestampMs() < cutoff);
	}

	private static void removeAtPos(Iterable<PlacedBlock> entries, BlockCoord pos) {
		Iterator<PlacedBlock> it = entries.iterator();
		while (it.hasNext()) {
			if (it.next().pos().equals(pos)) {
				it.remove();
			}
		}
	}
}
