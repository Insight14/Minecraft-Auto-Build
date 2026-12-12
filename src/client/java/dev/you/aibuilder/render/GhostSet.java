package dev.you.aibuilder.render;

import dev.you.aibuilder.place.BlockCoord;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Immutable client-side set of ghost blocks plus optional bounding box outlines.
 */
public final class GhostSet {
	private static final AtomicLong REVISION_SEQ = new AtomicLong(1L);

	public static final GhostSet EMPTY = new GhostSet(Map.of(), List.of(), GhostTint.GREEN);

	private final long revision;
	private final Map<BlockCoord, GhostEntry> entries;
	private final List<GhostBounds> outlines;
	private final GhostTint outlineTint;

	private GhostSet(Map<BlockCoord, GhostEntry> entries, List<GhostBounds> outlines, GhostTint outlineTint) {
		this.revision = REVISION_SEQ.getAndIncrement();
		this.entries = Collections.unmodifiableMap(entries);
		this.outlines = List.copyOf(outlines);
		this.outlineTint = Objects.requireNonNull(outlineTint, "outlineTint");
	}

	public static GhostSet of(Collection<GhostEntry> items, GhostTint outlineTint) {
		if (items == null || items.isEmpty()) {
			return EMPTY;
		}
		Map<BlockCoord, GhostEntry> map = new LinkedHashMap<>(items.size());
		for (GhostEntry item : items) {
			map.put(item.pos(), item);
		}
		GhostBounds bounds = GhostBounds.fromCoords(map.keySet());
		return new GhostSet(map, bounds == null ? List.of() : List.of(bounds), outlineTint == null ? GhostTint.GREEN : outlineTint);
	}

	public static GhostSet outlineOnly(GhostBounds bounds, GhostTint outlineTint) {
		Objects.requireNonNull(bounds, "bounds");
		return new GhostSet(Map.of(), List.of(bounds), outlineTint == null ? GhostTint.BLUE : outlineTint);
	}

	public static GhostSet outlines(List<GhostBounds> bounds, GhostTint outlineTint) {
		if (bounds == null || bounds.isEmpty()) {
			return EMPTY;
		}
		return new GhostSet(Map.of(), bounds, outlineTint == null ? GhostTint.BLUE : outlineTint);
	}

	public long revision() {
		return revision;
	}

	public boolean isEmpty() {
		return entries.isEmpty() && outlines.isEmpty();
	}

	public int size() {
		return entries.size();
	}

	public Map<BlockCoord, GhostEntry> entries() {
		return entries;
	}

	public GhostBounds outlineBounds() {
		return outlines.isEmpty() ? null : outlines.getFirst();
	}

	public List<GhostBounds> outlines() {
		return outlines;
	}

	public GhostTint outlineTint() {
		return outlineTint;
	}
}
