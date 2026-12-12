package dev.you.aibuilder.compile;

import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.Floor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Generates perimeter walls and corner pillars for a given floor.
 */
public final class Walls {
	private Walls() {
	}

	public static List<Placement> generate(BuildPlan plan, Floor floor, int floorIndex, int yBase, BiomePalette palette) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		String wallBlock = FoundationGenerator.resolveBlock(floor.wallBlock(), palette.walls());
		String cornerBlock = FoundationGenerator.resolveBlock(floor.cornerBlock(), palette.corners());

		Map<BlockCoord, String> map = new LinkedHashMap<>();
		for (int dy = 0; dy < floor.height(); dy++) {
			int y = yBase + dy;
			for (int x = 0; x < w; x++) {
				for (int z = 0; z < d; z++) {
					boolean onX = x == 0 || x == w - 1;
					boolean onZ = z == 0 || z == d - 1;
					if (!onX && !onZ) {
						continue;
					}
					boolean isCorner = onX && onZ;
					map.put(new BlockCoord(x, y, z), isCorner ? cornerBlock : wallBlock);
				}
			}
		}
		return FoundationGenerator.toSortedList(map);
	}
}
