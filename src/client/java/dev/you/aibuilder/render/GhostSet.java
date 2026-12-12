package dev.you.aibuilder.render;

import dev.you.aibuilder.place.BlockCoord;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Immutable client-side set of ghost blocks plus optional bounding box outline.
 */
public final class GhostSet {
	private static final AtomicLong REVISION_SEQ = new AtomicLong(1L);

	public static final GhostSet EMPTY = new GhostSet(Map.of(), null, GhostTint.GREEN);

	private final long revision;
	private final Map<BlockCoord, GhostEntry> entries;
	private final GhostBounds outlineBounds;
	private final GhostTint outlineTint;

	private GhostSet(Map<BlockCoord, GhostEntry> entries, GhostBounds outlineBounds, GhostTint outlineTint) {
		this.revision = REVISION_SEQ.getAndIncrement();
		this.entries = Collections.unmodifiableMap(entries);
		this.outlineBounds = outlineBounds;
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
		return new GhostSet(map, bounds, outlineTint == null ? GhostTint.GREEN : outlineTint);
	}

	public static GhostSet outlineOnly(GhostBounds bounds, GhostTint outlineTint) {
		Objects.requireNonNull(bounds, "bounds");
		return new GhostSet(Map.of(), bounds, outlineTint == null ? GhostTint.BLUE : outlineTint);
	}

	public long revision() {
		return revision;
	}

	public boolean isEmpty() {
		return entries.isEmpty() && outlineBounds == null;
	}

	public int size() {
		return entries.size();
	}

	public Map<BlockCoord, GhostEntry> entries() {
		return entries;
	}

	public GhostBounds outlineBounds() {
		return outlineBounds;
	}

	public GhostTint outlineTint() {
		return outlineTint;
	}
}
