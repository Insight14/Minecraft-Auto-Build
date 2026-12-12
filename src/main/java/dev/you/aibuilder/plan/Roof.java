package dev.you.aibuilder.plan;

/**
 * Roof specification: style in {gable, hip, flat, shed}, ridgeAxis in {x, z, auto}.
 */
public record Roof(String style, String block, int overhang, String ridgeAxis) {
}
