package dev.you.aibuilder.plan;

/**
 * Door or window openings along one cardinal wall of the ground floor (and upper windows).
 */
public record Opening(String type, String wall, int count) {
}
