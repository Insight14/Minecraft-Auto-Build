package dev.you.aibuilder.compile;

import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.Foundation;
import dev.you.aibuilder.plan.PlanValidator;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Generates site-prep clearing/leveling and solid or stilted foundations.
 */
public final class FoundationGenerator {
	private static final String AIR = "minecraft:air";

	private FoundationGenerator() {
	}

	public static List<Placement> levelAndFill(BuildPlan plan, int[] siteHeights, BiomePalette palette) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		int totalWallHeight = plan.floors().stream().mapToInt(f -> f.height()).sum();
		int clearTop = totalWallHeight + 6;
		String fillBlock = resolveBlock(plan.foundation().block(), palette.foundation());

		Map<BlockCoord, String> map = new LinkedHashMap<>();
		int foundationDepth = Math.max(1, plan.foundation().depth());
		for (int x = 0; x < w; x++) {
			for (int z = 0; z < d; z++) {
				int relH = (siteHeights != null && siteHeights.length == w * d)
						? siteHeights[x * d + z]
						: 0;
				// Fill low cells up to foundation base if terrain dips below ground (and not stilts)
				if (!plan.foundation().stilts() && relH < -foundationDepth) {
					for (int y = relH; y <= -foundationDepth; y++) {
						map.put(new BlockCoord(x, y, z), fillBlock);
					}
				}
				// Cut terrain mounds on perimeter and clear interior air above ground level
				int topClear = Math.max(clearTop, relH + 1);
				for (int y = 1; y <= topClear; y++) {
					if (x > 0 && x < w - 1 && z > 0 && z < d - 1) {
						map.put(new BlockCoord(x, y, z), AIR);
					} else if (relH >= y) {
						map.put(new BlockCoord(x, y, z), AIR);
					}
				}
			}
		}
		return toSortedList(map);
	}

	public static List<Placement> generate(BuildPlan plan, BiomePalette palette) {
		Foundation f = plan.foundation();
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		int depth = Math.max(1, f.depth());
		String block = resolveBlock(f.block(), palette.foundation());
		String floorBlock = plan.floors().isEmpty()
				? palette.floor()
				: resolveBlock(plan.floors().getFirst().floorBlock(), palette.floor());

		Map<BlockCoord, String> map = new LinkedHashMap<>();
		if (f.stilts()) {
			// Pilings down to -depth at corners and ~4-block intervals along perimeter + center beam
			for (int x = 0; x < w; x++) {
				for (int z = 0; z < d; z++) {
					boolean onPerimeter = x == 0 || x == w - 1 || z == 0 || z == d - 1;
					boolean postX = x == 0 || x == w - 1 || (x % 4 == 0 && x < w - 1);
					boolean postZ = z == 0 || z == d - 1 || (z % 4 == 0 && z < d - 1);
					if (postX && postZ) {
						for (int y = -depth; y <= -1; y++) {
							map.put(new BlockCoord(x, y, z), block);
						}
					}
					if (onPerimeter) {
						map.put(new BlockCoord(x, 0, z), block);
					} else {
						map.put(new BlockCoord(x, 0, z), floorBlock);
					}
				}
			}
		} else {
			for (int y = -depth + 1; y <= 0; y++) {
				for (int x = 0; x < w; x++) {
					for (int z = 0; z < d; z++) {
						boolean perimeter = x == 0 || x == w - 1 || z == 0 || z == d - 1;
						String chosen = (y == 0 && !perimeter) ? floorBlock : block;
						map.put(new BlockCoord(x, y, z), chosen);
					}
				}
			}
		}
		return toSortedList(map);
	}

	static String resolveBlock(String requested, String fallback) {
		String raw = (requested == null || requested.isBlank()) ? fallback : requested;
		return PlanValidator.normalizeBlockId(raw);
	}

	static List<Placement> toSortedList(Map<BlockCoord, String> map) {
		List<Placement> out = new ArrayList<>(map.size());
		for (Map.Entry<BlockCoord, String> entry : map.entrySet()) {
			out.add(new Placement(entry.getKey(), entry.getValue()));
		}
		out.sort(Comparator.comparingInt((Placement p) -> p.pos().y())
				.thenComparingInt(p -> p.pos().z())
				.thenComparingInt(p -> p.pos().x()));
		return List.copyOf(out);
	}
}
