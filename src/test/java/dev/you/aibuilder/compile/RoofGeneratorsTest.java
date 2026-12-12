package dev.you.aibuilder.compile;

import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.Floor;
import dev.you.aibuilder.plan.Footprint;
import dev.you.aibuilder.plan.Foundation;
import dev.you.aibuilder.plan.Opening;
import dev.you.aibuilder.plan.Roof;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoofGeneratorsTest {
	@Test
	void gableRoofHasNoGapsNoFloatingStairsAndIsSymmetricAcrossSpecGrid() {
		int[] widths = {5, 6, 7, 9};
		int[] depths = {5, 7, 9};
		int[] overhangs = {0, 1};
		Palettes.BiomePalette palette = Palettes.forBiome("minecraft:taiga", "rustic");

		for (int w : widths) {
			for (int d : depths) {
				for (int o : overhangs) {
					String axis = d >= w ? "z" : "x";
					BuildPlan plan = makePlan(w, d, "gable", o, axis);
					List<Placement> roof = RoofGenerators.generateGable(plan, palette);
					int wallTop = RoofGenerators.wallTopY(plan);

					Map<BlockCoord, String> map = new HashMap<>();
					for (Placement p : roof) {
						map.put(p.pos(), p.stateSpec());
					}

					// 1. No gaps across full XZ footprint + overhang
					for (int x = -o; x <= w - 1 + o; x++) {
						for (int z = -o; z <= d - 1 + o; z++) {
							boolean covered = false;
							for (int y = wallTop; y <= wallTop + 12; y++) {
								if (map.containsKey(new BlockCoord(x, y, z))) {
									covered = true;
									break;
								}
							}
							assertTrue(covered, "Gap at (" + x + "," + z + ") for W=" + w + ",D=" + d + ",o=" + o);
						}
					}

					// 2. Symmetry across ridge center axis
					if ("z".equals(axis)) {
						for (Map.Entry<BlockCoord, String> e : map.entrySet()) {
							BlockCoord c = e.getKey();
							BlockCoord mirror = new BlockCoord(w - 1 - c.x(), c.y(), c.z());
							assertTrue(map.containsKey(mirror), "Missing X-mirror for " + c + " W=" + w + ",D=" + d + ",o=" + o);
							if (e.getValue().contains("facing=east")) {
								assertTrue(map.get(mirror).contains("facing=west"), "Mirror facing mismatch at " + c);
							}
						}
					} else {
						for (Map.Entry<BlockCoord, String> e : map.entrySet()) {
							BlockCoord c = e.getKey();
							BlockCoord mirror = new BlockCoord(c.x(), c.y(), d - 1 - c.z());
							assertTrue(map.containsKey(mirror), "Missing Z-mirror for " + c + " W=" + w + ",D=" + d + ",o=" + o);
							if (e.getValue().contains("facing=south")) {
								assertTrue(map.get(mirror).contains("facing=north"), "Mirror facing mismatch at " + c);
							}
						}
					}

					// 3. No floating stairs: every block at y > wallTop has a neighbor below or diagonally below
					for (BlockCoord c : map.keySet()) {
						if (c.y() > wallTop) {
							boolean supported = map.containsKey(c.offset(0, -1, 0))
									|| map.containsKey(c.offset(-1, -1, 0))
									|| map.containsKey(c.offset(1, -1, 0))
									|| map.containsKey(c.offset(0, -1, -1))
									|| map.containsKey(c.offset(0, -1, 1));
							assertTrue(supported, "Floating roof block at " + c + " W=" + w + ",D=" + d + ",o=" + o);
						}
					}
				}
			}
		}
	}

	@Test
	void hipShedAndFlatRoofsCoverFootprintWithExplicitProperties() {
		Palettes.BiomePalette palette = Palettes.forBiome("minecraft:plains", "rustic");
		for (String style : List.of("hip", "shed", "flat")) {
			BuildPlan plan = makePlan(9, 7, style, 1, "auto");
			List<Placement> placements = RoofGenerators.get(style).generate(plan, palette);
			assertFalse(placements.isEmpty(), style + " produced empty placements");

			Set<String> xzCovered = new HashSet<>();
			int wallTop = RoofGenerators.wallTopY(plan);
			for (Placement p : placements) {
				xzCovered.add(p.pos().x() + "," + p.pos().z());
				assertTrue(p.pos().y() >= wallTop);
				if (p.stateSpec().contains("stairs")) {
					assertTrue(p.stateSpec().contains("facing="));
					assertTrue(p.stateSpec().contains("half="));
				}
			}
			for (int x = -1; x <= 9; x++) {
				for (int z = -1; z <= 7; z++) {
					assertTrue(xzCovered.contains(x + "," + z), style + " roof gap at " + x + "," + z);
				}
			}
		}
	}

	private static BuildPlan makePlan(int w, int d, String roofStyle, int overhang, String ridgeAxis) {
		return new BuildPlan(
				"RoofTest",
				"rustic",
				new Footprint(w, d),
				new Foundation("cobblestone", 1, false),
				List.of(new Floor(4, "spruce_planks", "stripped_spruce_log", "spruce_planks")),
				new Roof(roofStyle, "spruce_stairs", overhang, ridgeAxis),
				List.of(new Opening("door", "south", 1)),
				List.of("bed"));
	}
}
