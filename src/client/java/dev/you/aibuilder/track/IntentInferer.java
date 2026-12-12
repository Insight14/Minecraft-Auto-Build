package dev.you.aibuilder.track;

import dev.you.aibuilder.llm.BuildIntent;
import dev.you.aibuilder.llm.LlmLog;
import dev.you.aibuilder.llm.PlannerBackend;
import dev.you.aibuilder.llm.PlannerException;
import dev.you.aibuilder.llm.RecentBlocks;
import dev.you.aibuilder.track.PlacementTracker.StructureBounds;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Asynchronous Tier-2 intent classifier using {@link PlannerBackend#inferIntent(RecentBlocks)}.
 * Triggers only after a short idle pause when Tier 1 lacks a high-confidence suggestion,
 * caches results until structure bounds change materially, and discards stale responses.
 */
public final class IntentInferer {
	public static final long DEFAULT_IDLE_DELAY_MS = 1000L;
	public static final int DEFAULT_MIN_PLACEMENTS = 3;
	public static final double DEFAULT_HIGH_TIER1_CONFIDENCE = 0.85;
	public static final int DEFAULT_MATERIAL_BOUND_DELTA = 2;
	public static final int DEFAULT_MATERIAL_COUNT_DELTA = 6;

	private record CachedIntent(StructureBounds bounds, int blockCount, BuildIntent intent) {
	}

	private static final AtomicInteger THREAD_SEQ = new AtomicInteger(1);

	private final PlannerBackend backend;
	private final ExecutorService executor;
	private final LlmLog llmLog;
	private final boolean ownsExecutor;

	private long idleDelayMs = DEFAULT_IDLE_DELAY_MS;
	private int minPlacements = DEFAULT_MIN_PLACEMENTS;
	private double highTier1Confidence = DEFAULT_HIGH_TIER1_CONFIDENCE;

	private long generation = 0L;
	private boolean inFlight = false;
	private long lastAttemptedPlacementTs = Long.MIN_VALUE;
	private CachedIntent cachedIntent = null;
	private String lastError = "";

	public IntentInferer(PlannerBackend backend) {
		this(backend, defaultExecutor(), new LlmLog(), true);
	}

	public IntentInferer(PlannerBackend backend, ExecutorService executor, LlmLog llmLog) {
		this(backend, executor, llmLog, false);
	}

	private IntentInferer(PlannerBackend backend, ExecutorService executor, LlmLog llmLog, boolean ownsExecutor) {
		this.backend = Objects.requireNonNull(backend, "backend");
		this.executor = Objects.requireNonNull(executor, "executor");
		this.llmLog = llmLog;
		this.ownsExecutor = ownsExecutor;
	}

	private static ExecutorService defaultExecutor() {
		return Executors.newSingleThreadExecutor(r -> {
			Thread t = new Thread(r, "aibuilder-intent-" + THREAD_SEQ.getAndIncrement());
			t.setDaemon(true);
			return t;
		});
	}

	public synchronized void configure(long idleDelayMs, int minPlacements, double highTier1Confidence) {
		this.idleDelayMs = Math.max(200L, idleDelayMs);
		this.minPlacements = Math.max(2, minPlacements);
		this.highTier1Confidence = Math.max(0.5, Math.min(0.99, highTier1Confidence));
	}

	/**
	 * Marks any currently in-flight inference stale because the player placed, broke, or moved away.
	 */
	public synchronized void onStructureChanged() {
		generation++;
	}

	public synchronized void reset() {
		generation++;
		inFlight = false;
		lastAttemptedPlacementTs = Long.MIN_VALUE;
		cachedIntent = null;
		lastError = "";
	}

	public synchronized Optional<BuildIntent> cachedIntentFor(StructureBounds bounds, int placementCount) {
		if (cachedIntent == null || bounds == null) {
			return Optional.empty();
		}
		if (isMateriallySame(cachedIntent.bounds(), bounds, cachedIntent.blockCount(), placementCount)) {
			return Optional.of(cachedIntent.intent());
		}
		return Optional.empty();
	}

	public synchronized boolean isInFlight() {
		return inFlight;
	}

	public synchronized String lastError() {
		return lastError;
	}

	/**
	 * Evaluates idle/cache criteria and dispatches an async intent inference if needed.
	 *
	 * @return {@code true} if an async request was launched this call.
	 */
	public boolean maybeTrigger(
			long nowMs,
			PlacementTracker tracker,
			Optional<Suggestion> tier1Suggestion,
			Consumer<BuildIntent> onIntentReady) {
		Objects.requireNonNull(tracker, "tracker");
		Objects.requireNonNull(onIntentReady, "onIntentReady");

		if (tier1Suggestion.isPresent() && tier1Suggestion.get().confidence() >= highTier1Confidence) {
			return false;
		}

		long lastTs = tracker.lastPlacementTimestampMs();
		int placementCount = tracker.size();
		if (lastTs <= 0L || placementCount < minPlacements || (nowMs - lastTs) < idleDelayMs) {
			return false;
		}

		Optional<StructureBounds> boundsOpt = tracker.activeStructureBounds(nowMs);
		if (boundsOpt.isEmpty()) {
			return false;
		}
		StructureBounds bounds = boundsOpt.get();

		RecentBlocks snapshot = tracker.snapshot(nowMs);
		if (snapshot.encodedLayers().isEmpty()) {
			return false;
		}

		final long requestGen;
		synchronized (this) {
			if (inFlight || lastAttemptedPlacementTs == lastTs) {
				return false;
			}
			if (cachedIntent != null && isMateriallySame(cachedIntent.bounds(), bounds, cachedIntent.blockCount(), placementCount)) {
				return false;
			}
			inFlight = true;
			lastAttemptedPlacementTs = lastTs;
			requestGen = generation;
		}

		executor.submit(() -> runAsync(snapshot, bounds, placementCount, requestGen, onIntentReady));
		return true;
	}

	private void runAsync(
			RecentBlocks snapshot,
			StructureBounds requestBounds,
			int requestCount,
			long requestGen,
			Consumer<BuildIntent> onIntentReady) {
		long startedNs = System.nanoTime();
		try {
			BuildIntent raw = backend.inferIntent(snapshot);
			long elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L;
			BuildIntent normalized = normalizeIntent(raw);
			if (llmLog != null) {
				llmLog.log("intent", backendModelName(), elapsedMs, "OK",
						String.format("grid=%dx%dx%d kind=%s axis=%s conf=%.2f",
								snapshot.sizeX(), snapshot.sizeY(), snapshot.sizeZ(),
								normalized.kind(), normalized.axis(), normalized.confidence()));
			}
			synchronized (this) {
				inFlight = false;
				if (generation != requestGen) {
					return; // Player kept building or moved on -> discard stale result cleanly.
				}
				lastError = "";
				cachedIntent = new CachedIntent(requestBounds, requestCount, normalized);
			}
			onIntentReady.accept(normalized);
		} catch (PlannerException e) {
			long elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L;
			if (llmLog != null) {
				llmLog.log("intent", backendModelName(), elapsedMs, "ERROR", e.getMessage());
			}
			synchronized (this) {
				inFlight = false;
				if (generation == requestGen) {
					lastError = e.getMessage() == null ? "intent inference failed" : e.getMessage();
				}
			}
		} catch (Exception e) {
			synchronized (this) {
				inFlight = false;
				if (generation == requestGen) {
					lastError = e.getMessage() == null ? "unexpected intent error" : e.getMessage();
				}
			}
		}
	}

	private String backendModelName() {
		if (backend instanceof dev.you.aibuilder.llm.OllamaBackend ollama) {
			return ollama.config().model();
		}
		return "custom";
	}

	static boolean isMateriallySame(StructureBounds a, StructureBounds b, int countA, int countB) {
		if (a == null || b == null) {
			return false;
		}
		int maxBoundDelta = Math.max(
				Math.max(Math.abs(a.minX() - b.minX()), Math.abs(a.maxX() - b.maxX())),
				Math.max(
						Math.max(Math.abs(a.minY() - b.minY()), Math.abs(a.maxY() - b.maxY())),
						Math.max(Math.abs(a.minZ() - b.minZ()), Math.abs(a.maxZ() - b.maxZ()))));
		return maxBoundDelta < DEFAULT_MATERIAL_BOUND_DELTA
				&& Math.abs(countB - countA) < DEFAULT_MATERIAL_COUNT_DELTA;
	}

	private static BuildIntent normalizeIntent(BuildIntent raw) {
		if (raw == null) {
			return new BuildIntent("other", "none", 1, 1, 0.0);
		}
		String kind = raw.kind() == null ? "other" : raw.kind().trim().toLowerCase();
		String axis = raw.axis() == null ? "none" : raw.axis().trim().toLowerCase();
		int len = Math.max(1, Math.min(64, raw.estimatedLength()));
		int width = Math.max(1, Math.min(64, raw.estimatedWidth()));
		double conf = Math.max(0.0, Math.min(1.0, raw.confidence()));
		return new BuildIntent(kind, axis, len, width, conf);
	}

	public void shutdown() {
		reset();
		if (ownsExecutor) {
			executor.shutdownNow();
		}
	}
}
