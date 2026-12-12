package dev.you.aibuilder.track;

/**
 * Granularity levels for manual-build autocomplete suggestions.
 */
public enum ScopeLevel {
	COLUMN("Column", 16),
	ROW("Row", 24),
	LAYER("Layer", 64),
	SECTION("Section", 160);

	public record ScopeCaps(int column, int row, int layer, int section) {
		public static ScopeCaps defaults() {
			return new ScopeCaps(COLUMN.defaultCap(), ROW.defaultCap(), LAYER.defaultCap(), SECTION.defaultCap());
		}

		public int forScope(ScopeLevel scope) {
			return switch (scope) {
				case COLUMN -> Math.max(1, column);
				case ROW -> Math.max(1, row);
				case LAYER -> Math.max(1, layer);
				case SECTION -> Math.max(1, section);
			};
		}
	}

	private final String displayName;
	private final int defaultCap;

	ScopeLevel(String displayName, int defaultCap) {
		this.displayName = displayName;
		this.defaultCap = defaultCap;
	}

	public String displayName() {
		return displayName;
	}

	public int defaultCap() {
		return defaultCap;
	}

	public ScopeLevel shrink() {
		int idx = ordinal();
		return idx == 0 ? this : values()[idx - 1];
	}

	public ScopeLevel grow() {
		int idx = ordinal();
		ScopeLevel[] all = values();
		return idx == all.length - 1 ? this : all[idx + 1];
	}
}
