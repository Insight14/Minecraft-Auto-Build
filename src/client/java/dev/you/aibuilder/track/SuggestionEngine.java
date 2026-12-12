package dev.you.aibuilder.track;

import dev.you.aibuilder.llm.BuildIntent;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.track.PlacementTracker.StructureBounds;
import dev.you.aibuilder.track.ScopeLevel.ScopeCaps;
import dev.you.aibuilder.track.predictors.BlockStateUtil;
import dev.you.aibuilder.track.predictors.FillPredictor;
import dev.you.aibuilder.track.predictors.IntentPredictor;
import dev.you.aibuilder.track.predictors.LinePredictor;
import dev.you.aibuilder.track.predictors.MirrorPredictor;
import dev.you.aibuilder.track.predictors.PeriodicPredictor;
import dev.you.aibuilder.track.predictors.PredictionContext;
import dev.you.aibuilder.track.predictors.Predictor;
import dev.you.aibuilder.track.predictors.StairRowPredictor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Coordinates Tier-1 predictors with debouncing, scope resizing, confidence filtering, and quality guards.
 */
public final class SuggestionEngine {
	public static final double DEFAULT_MIN_CONFIDENCE = 0.6;
	public static final long DEFAULT_DEBOUNCE_MS = 80L;
	public static final double DEFAULT_MAX_VIEW_DISTANCE = 32.0;

	private final PlacementTracker tracker;
	private final List<Predictor> predictors;
	private double minConfidence = DEFAULT_MIN_CONFIDENCE;
	private long debounceMs = DEFAULT_DEBOUNCE_MS;
	private ScopeCaps scopeCaps = ScopeCaps.defaults();

	private boolean enabled = true;
	private ScopeLevel maxScope = ScopeLevel.SECTION;
	private String preferredKind = null;
	private BuildIntent activeIntent = null;
	private StructureBounds activeIntentBounds = null;
	private int activeIntentCount = 0;

	private long pendingEvalDeadlineMs = Long.MAX_VALUE;
	private boolean hasPendingEval = false;
	private Suggestion activeSuggestion = null;

	public SuggestionEngine(PlacementTracker tracker) {
		this(tracker, List.of(
				new StairRowPredictor(),
				new FillPredictor(),
				new PeriodicPredictor(),
				new LinePredictor(),
				new MirrorPredictor(),
				new IntentPredictor()));
	}

	public SuggestionEngine(PlacementTracker tracker, List<Predictor> predictors) {
		this.tracker = tracker;
		this.predictors = List.copyOf(predictors);
	}

	public PlacementTracker tracker() {
		return tracker;
	}

	public synchronized void configure(boolean enabled, double minConfidence, long debounceMs, ScopeCaps caps) {
		this.enabled = enabled;
		this.minConfidence = Math.max(0.1, Math.min(1.0, minConfidence));
		this.debounceMs = Math.max(0L, debounceMs);
		this.scopeCaps = caps == null ? ScopeCaps.defaults() : caps;
		if (!enabled) {
			dismiss();
		}
	}

	public synchronized boolean isEnabled() {
		return enabled;
	}

	public synchronized boolean toggleEnabled() {
		enabled = !enabled;
		if (!enabled) {
			dismiss();
		}
		return enabled;
	}

	public synchronized ScopeLevel maxScope() {
		return maxScope;
	}

	public synchronized ScopeLevel shrinkScope(WorldQuery world, long nowMs) {
		maxScope = maxScope.shrink();
		if (enabled && world != null) {
			evaluateNow(world, nowMs);
		}
		return maxScope;
	}

	public synchronized ScopeLevel growScope(WorldQuery world, long nowMs) {
		maxScope = maxScope.grow();
		if (enabled && world != null) {
			evaluateNow(world, nowMs);
		}
		return maxScope;
	}

	public synchronized void setPreferredKind(String preferredKind) {
		this.preferredKind = preferredKind;
	}

	public synchronized void setActiveIntent(BuildIntent intent, StructureBounds bounds, int placementCount) {
		this.activeIntent = intent;
		this.activeIntentBounds = bounds;
		this.activeIntentCount = placementCount;
		this.preferredKind = intent == null ? null : intent.kind();
	}

	public synchronized Optional<BuildIntent> activeIntent() {
		return Optional.ofNullable(activeIntent);
	}

	public synchronized Optional<Suggestion> activeSuggestion() {
		return Optional.ofNullable(activeSuggestion);
	}

	public synchronized boolean hasPendingEval() {
		return hasPendingEval;
	}

	public synchronized void onLocalPlacement(BlockCoord pos, String stateSpec, long nowMs) {
		tracker.onLocalPlacement(pos, stateSpec, nowMs);
		// Cancel active suggestion and debounce recomputation on every new placement.
		activeSuggestion = null;
		if (enabled) {
			pendingEvalDeadlineMs = nowMs + debounceMs;
			hasPendingEval = true;
		} else {
			hasPendingEval = false;
		}
	}

	public synchronized void onBreakStarted(BlockCoord pos) {
		tracker.onLocalRemoval(pos);
		activeIntent = null;
		activeIntentBounds = null;
		preferredKind = null;
		dismiss();
	}

	public synchronized void dismiss() {
		activeSuggestion = null;
		hasPendingEval = false;
		pendingEvalDeadlineMs = Long.MAX_VALUE;
	}

	public synchronized Optional<Suggestion> tick(
			long nowMs,
			WorldQuery world,
			double playerX,
			double playerY,
			double playerZ,
			double lookX,
			double lookY,
			double lookZ) {
		if (!enabled || world == null) {
			activeSuggestion = null;
			return Optional.empty();
		}

		if (hasPendingEval && nowMs >= pendingEvalDeadlineMs) {
			hasPendingEval = false;
			evaluateNow(world, nowMs);
		}

		if (activeSuggestion != null && !isPlayerNearAndLooking(activeSuggestion, playerX, playerY, playerZ, lookX, lookY, lookZ)) {
			activeSuggestion = null;
		}
		return Optional.ofNullable(activeSuggestion);
	}

	public synchronized Optional<Suggestion> evaluateNow(WorldQuery world, long nowMs) {
		if (!enabled || world == null) {
			activeSuggestion = null;
			return Optional.empty();
		}
		List<PlacedBlock> recent = tracker.placementsSnapshot();
		if (recent.isEmpty()) {
			activeSuggestion = null;
			return Optional.empty();
		}

		StructureBounds bounds = tracker.activeStructureBounds(nowMs).orElse(null);
		if (activeIntent != null && activeIntentBounds != null
				&& !IntentInferer.isMateriallySame(activeIntentBounds, bounds, activeIntentCount, recent.size())) {
			activeIntent = null;
			activeIntentBounds = null;
			preferredKind = null;
		}
		PredictionContext ctx = new PredictionContext(
				recent, bounds, world, maxScope, scopeCaps, preferredKind, activeIntent);

		Suggestion best = null;
		for (Predictor predictor : predictors) {
			Optional<Suggestion> candidateOpt = predictor.predict(ctx);
			if (candidateOpt.isEmpty()) {
				continue;
			}
			Suggestion candidate = sanitize(candidateOpt.get(), world, scopeCaps);
			if (candidate == null || candidate.confidence() < minConfidence) {
				continue;
			}
			// Higher confidence wins; ties preserve predictor priority order.
			if (best == null || candidate.confidence() > best.confidence() + 1.0e-6) {
				best = candidate;
			}
		}

		activeSuggestion = best;
		return Optional.ofNullable(best);
	}

	public synchronized Optional<Suggestion> consumeForAccept() {
		Suggestion current = activeSuggestion;
		dismiss();
		return Optional.ofNullable(current);
	}

	public synchronized void reset() {
		tracker.clear();
		preferredKind = null;
		activeIntent = null;
		activeIntentBounds = null;
		activeIntentCount = 0;
		maxScope = ScopeLevel.SECTION;
		dismiss();
	}

	private static Suggestion sanitize(Suggestion raw, WorldQuery world, ScopeCaps caps) {
		if (raw == null || raw.blocks().isEmpty()) {
			return null;
		}
		List<Placement> safe = new ArrayList<>(raw.blocks().size());
		for (Placement p : raw.blocks()) {
			if (BlockStateUtil.canPlaceSafely(world, p.pos())) {
				safe.add(p);
			}
		}
		if (safe.isEmpty()) {
			return null;
		}
		Suggestion filtered = new Suggestion(raw.id(), raw.scope(), safe, raw.confidence(), raw.label());
		return filtered.truncatedToCap(caps);
	}

	private static boolean isPlayerNearAndLooking(
			Suggestion suggestion,
			double px,
			double py,
			double pz,
			double lx,
			double ly,
			double lz) {
		BlockCoord center = suggestion.centroid();
		double dx = (center.x() + 0.5) - px;
		double dy = (center.y() + 0.5) - py;
		double dz = (center.z() + 0.5) - pz;
		double distSq = dx * dx + dy * dy + dz * dz;
		if (distSq > DEFAULT_MAX_VIEW_DISTANCE * DEFAULT_MAX_VIEW_DISTANCE) {
			return false;
		}
		if (distSq <= 25.0) {
			// Within 5 blocks of the target, allow turning head slightly without hiding ghost.
			return true;
		}
		double dist = Math.sqrt(distSq);
		double lookLen = Math.sqrt(lx * lx + ly * ly + lz * lz);
		if (lookLen < 1.0e-4) {
			return true;
		}
		double dot = (dx * lx + dy * ly + dz * lz) / (dist * lookLen);
		// Keep ghost visible within ~80 degrees of gaze; hide if player looks far away.
		return dot >= 0.15;
	}
}
