package dev.you.aibuilder.seed;

import java.util.List;
import java.util.Objects;

/**
 * Ranked Minecraft world seed candidate produced by {@code cubiomes-cli} and annotated with an LLM pitch.
 */
public record SeedResult(
		long seed,
		double score,
		String mcVersion,
		SpawnCoord spawn,
		List<SeedHit> hits,
		String pitch) {

	public record SpawnCoord(int x, int z) {
	}

	public record SeedHit(String type, String name, String biome, int x, int z) {
		public String label() {
			String tag = (name != null && !name.isBlank()) ? name : type;
			if (biome != null && !biome.isBlank() && !"biome".equals(type)) {
				return tag + "(" + biome + ")@" + x + "," + z;
			}
			return tag + "@" + x + "," + z;
		}
	}

	public SeedResult {
		Objects.requireNonNull(mcVersion, "mcVersion");
		spawn = spawn == null ? new SpawnCoord(0, 0) : spawn;
		hits = hits == null ? List.of() : List.copyOf(hits);
		pitch = pitch == null ? "" : pitch;
	}

	public SeedResult withPitch(String newPitch) {
		return new SeedResult(seed, score, mcVersion, spawn, hits, newPitch);
	}

	public String hitsSummary() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < hits.size(); i++) {
			if (i > 0) sb.append(", ");
			sb.append(hits.get(i).label());
		}
		return sb.toString();
	}
}
