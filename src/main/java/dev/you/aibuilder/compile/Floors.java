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
 * Generates interior floor slabs per story, leaving a ladder stairwell opening on upper floors.
 */
public final class Floors {
	private Floors() {
	}

	public static List<Placement> generate(BuildPlan plan, Floor floor, int floorIndex, int yBase, BiomePalette palette) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		String floorBlock = FoundationGenerator.resolveBlock(floor.floorBlock(), palette.floor());

		int slabY = yBase - 1;
		// Reserve a ladder shaft at (w - 2, z = d - 2) for upper floors so multi-story buildings are navigable
		int stairX = w - 2;
		int stairZ = d - 2;

		Map<BlockCoord, String> map = new LinkedHashMap<>();
		for (int x = 1; x < w - 1; x++) {
			for (int z = 1; z < d - 1; z++) {
				if (floorIndex > 0 && x == stairX && z == stairZ) {
					map.put(new BlockCoord(x, slabY, z), "minecraft:air");
					continue;
				}
				map.put(new BlockCoord(x, slabY, z), floorBlock);
			}
		}
		return FoundationGenerator.toSortedList(map);
	}
}
