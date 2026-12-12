package dev.you.aibuilder.seed;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.you.aibuilder.llm.SeedQuery;
import dev.you.aibuilder.llm.SeedQuery.SeedNeed;
import dev.you.aibuilder.seed.SeedResult.SeedHit;
import dev.you.aibuilder.seed.SeedResult.SpawnCoord;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Runs {@code tools/cubiomes-cli} as a cancellable subprocess and streams {@link SeedResult} JSON lines.
 */
public final class SeedSearch {
	public static final String DEFAULT_CLI_RELATIVE = "tools/cubiomes-cli/cubiomes-cli";
	public static final long DEFAULT_SEARCH_COUNT = 200_000L;

	private static final Gson GSON = new Gson();
	private final Path cliBinary;
	private final AtomicReference<Process> activeProcess = new AtomicReference<>();
	private final AtomicBoolean cancelled = new AtomicBoolean(false);

	public SeedSearch() {
		this(resolveDefaultCliPath());
	}

	public SeedSearch(Path cliBinary) {
		this.cliBinary = Objects.requireNonNull(cliBinary, "cliBinary");
	}

	public static Path resolveDefaultCliPath() {
		String prop = System.getProperty("aibuilder.cubiomesCli");
		if (prop != null && !prop.isBlank()) {
			return Path.of(prop);
		}
		Path direct = Path.of(DEFAULT_CLI_RELATIVE);
		if (Files.isExecutable(direct)) {
			return direct;
		}
		Path fromRunDir = Path.of("..", DEFAULT_CLI_RELATIVE);
		if (Files.isExecutable(fromRunDir)) {
			return fromRunDir;
		}
		return direct;
	}

	public void cancel() {
		cancelled.set(true);
		Process p = activeProcess.getAndSet(null);
		if (p != null) {
			p.destroyForcibly();
		}
	}

	public boolean isCancelled() {
		return cancelled.get();
	}

	public List<SeedResult> search(
			SeedQuery query,
			long startSeed,
			long count,
			int threads,
			int maxResults,
			Consumer<SeedResult> onHit) throws IOException, InterruptedException {
		Objects.requireNonNull(query, "query");
		if (!Files.isExecutable(cliBinary)) {
			throw new IOException("Cubiomes CLI binary not found or not executable at " + cliBinary.toAbsolutePath());
		}
		cancelled.set(false);

		Path queryFile = Files.createTempFile("aibuilder-seed-query-", ".json");
		try {
			Files.writeString(queryFile, toCliQueryJson(query), StandardCharsets.UTF_8);

			List<String> cmd = List.of(
					cliBinary.toAbsolutePath().toString(),
					"--mc", query.version(),
					"--start", String.valueOf(startSeed),
					"--count", String.valueOf(Math.max(1L, count)),
					"--query", queryFile.toAbsolutePath().toString(),
					"--threads", String.valueOf(Math.max(1, threads)),
					"--max-results", String.valueOf(Math.max(1, maxResults)));

			Process process = new ProcessBuilder(cmd).start();
			activeProcess.set(process);

			List<SeedResult> results = new ArrayList<>();
			StringBuilder stderrBuf = new StringBuilder();
			Thread errReader = new Thread(() -> {
				try (BufferedReader br = new BufferedReader(
						new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
					String line;
					while ((line = br.readLine()) != null) {
						stderrBuf.append(line).append('\n');
					}
				} catch (IOException ignored) {
				}
			}, "cubiomes-stderr");
			errReader.setDaemon(true);
			errReader.start();

			try (BufferedReader out = new BufferedReader(
					new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
				String line;
				while (!cancelled.get() && (line = out.readLine()) != null) {
					if (line.isBlank()) {
						continue;
					}
					SeedResult hit = parseResultLine(line, query.version());
					if (hit != null) {
						results.add(hit);
						if (onHit != null) {
							onHit.accept(hit);
						}
					}
				}
			}

			int exit = process.waitFor();
			errReader.join(1000);
			activeProcess.compareAndSet(process, null);

			if (!cancelled.get() && exit != 0) {
				String err = extractError(stderrBuf.toString());
				throw new IOException("cubiomes-cli failed (exit " + exit + "): " + err);
			}

			results.sort(Comparator.comparingDouble(SeedResult::score).reversed());
			return List.copyOf(results);
		} finally {
			activeProcess.set(null);
			Files.deleteIfExists(queryFile);
		}
	}

	static String toCliQueryJson(SeedQuery query) {
		JsonObject root = new JsonObject();
		JsonArray needsArr = new JsonArray();
		for (SeedNeed n : query.needs()) {
			JsonObject obj = new JsonObject();
			obj.addProperty("type", n.type());
			if (n.biome() != null && !n.biome().isBlank()) {
				if ("biome".equalsIgnoreCase(n.type())) {
					obj.addProperty("name", n.biome());
				} else {
					obj.addProperty("biome", n.biome());
				}
			}
			if (n.maxDistFromSpawn() != null && n.maxDistFromSpawn() > 0) {
				obj.addProperty("maxDist", n.maxDistFromSpawn());
			}
			needsArr.add(obj);
		}
		root.add("needs", needsArr);
		JsonArray prefsArr = new JsonArray();
		if (query.preferences() != null) {
			query.preferences().forEach(prefsArr::add);
		}
		root.add("preferences", prefsArr);
		root.addProperty("spawnRadius", 0);
		return GSON.toJson(root);
	}

	static SeedResult parseResultLine(String jsonLine, String mcVersion) {
		JsonObject obj = JsonParser.parseString(jsonLine).getAsJsonObject();
		long seed = obj.get("seed").getAsLong();
		double score = obj.get("score").getAsDouble();
		SpawnCoord spawn = new SpawnCoord(0, 0);
		if (obj.has("spawn") && obj.get("spawn").isJsonObject()) {
			JsonObject sp = obj.getAsJsonObject("spawn");
			spawn = new SpawnCoord(sp.get("x").getAsInt(), sp.get("z").getAsInt());
		}
		List<SeedHit> hits = new ArrayList<>();
		if (obj.has("hits") && obj.get("hits").isJsonArray()) {
			for (JsonElement elem : obj.getAsJsonArray("hits")) {
				JsonObject h = elem.getAsJsonObject();
				String type = h.has("type") ? h.get("type").getAsString() : "";
				String name = h.has("name") ? h.get("name").getAsString() : null;
				String biome = h.has("biome") ? h.get("biome").getAsString() : null;
				int x = h.has("x") ? h.get("x").getAsInt() : 0;
				int z = h.has("z") ? h.get("z").getAsInt() : 0;
				hits.add(new SeedHit(type, name, biome, x, z));
			}
		}
		return new SeedResult(seed, score, mcVersion, spawn, hits, "");
	}

	private static String extractError(String stderr) {
		String trimmed = stderr.trim();
		if (trimmed.startsWith("{")) {
			try {
				JsonObject obj = JsonParser.parseString(trimmed).getAsJsonObject();
				if (obj.has("error")) {
					return obj.get("error").getAsString();
				}
			} catch (Exception ignored) {
			}
		}
		return trimmed.isEmpty() ? "unknown error" : trimmed;
	}
}
