package dev.you.aibuilder.track.predictors;

import dev.you.aibuilder.track.Suggestion;

import java.util.Optional;

/**
 * Strategy interface for instant rule-based Tier-1 autocomplete predictors.
 */
public interface Predictor {
	Optional<Suggestion> predict(PredictionContext ctx);
}
