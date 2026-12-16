package dev.you.aibuilder.compile;

import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.Footprint;
import dev.you.aibuilder.plan.Floor;
import dev.you.aibuilder.plan.Foundation;
import dev.you.aibuilder.plan.Opening;
import dev.you.aibuilder.plan.PorchSpec;
import dev.you.aibuilder.plan.Roof;
import dev.you.aibuilder.plan.WingSpec;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Compiles composable secondary volumes ({@link WingSpec}) — including cantilevered modern glass boxes
 * and cross-gable L-wings — as well as elevated or wraparound timber {@link PorchSpec} decks and exterior stairs.
 */
public final class WingAndPorchGenerator {
	private WingAndPorchGenerator() {
	}

	public static List<Placement> generateWings(BuildPlan plan, BiomePalette palette) {
		if (plan.wings() == null || plan.wings().isEmpty()) {
			return List.of();
		}
		boolean modern = "modern".equalsIgnoreCase(plan.style()) || "modern".equalsIgnoreCase(plan.resolvedArchetype());
		Map<BlockCoord, String> map = new LinkedHashMap<>();

		for (WingSpec wing : plan.wings()) {
			String wallBlock = FoundationGenerator.resolveBlock(wing.wallBlock(), palette.walls());
			String frameBlock = FoundationGenerator.resolveBlock(wing.frameBlock(), palette.corners());
			String roofBlock = FoundationGenerator.resolveBlock(wing.roofBlock(), palette.roof());
			String slabBlock = Palettes.slabForRoofBlock(roofBlock, palette);
			String floorBlock = palette.floor();

			int ox = wing.dx();
			int oy = 1 + wing.dy();
			int oz = wing.dz();
			int w = wing.width();
			int d = wing.depth();
			int h = wing.height();

			if (modern) {
				generateModernCantileverWing(map, ox, oy, oz, w, d, h, wallBlock, frameBlock, floorBlock, slabBlock);
			} else {
				generateTraditionalWing(map, ox, oy, oz, w, d, h, wing.roofStyle(), wallBlock, frameBlock, floorBlock, roofBlock, palette);
			}
		}
		return FoundationGenerator.toSortedList(map);
	}

	private static void generateModernCantileverWing(
			Map<BlockCoord, String> map,
			int ox, int oy, int oz,
			int w, int d, int h,
			String wallBlock, String frameBlock, String floorBlock, String slabBlock) {
		// Modern signature C-frame bands (`smooth_quartz` / `gray_concrete`) + floor-to-ceiling glass + glass terrace
		for (int x = 0; x < w; x++) {
			for (int z = 0; z < d; z++) {
				boolean onEdge = x == 0 || x == w - 1 || z == 0 || z == d - 1;
				map.put(new BlockCoord(ox + x, oy - 1, oz + z), onEdge ? wallBlock : floorBlock);
				map.put(new BlockCoord(ox + x, oy + h, oz + z), wallBlock);
				// Terrace top railing along perimeter on flat roof
				if (onEdge) {
					map.put(new BlockCoord(ox + x, oy + h + 1, oz + z),
							"minecraft:glass_pane[east=true,west=true,north=true,south=true,waterlogged=false]");
				}
			}
		}

		for (int dy = 0; dy < h; dy++) {
			int y = oy + dy;
			for (int x = 0; x < w; x++) {
				for (int z = 0; z < d; z++) {
					boolean onX = x == 0 || x == w - 1;
					boolean onZ = z == 0 || z == d - 1;
					if (!onX && !onZ) {
						continue;
					}
					boolean corner = onX && onZ;
					boolean accentCol = corner || (x % 4 == 0 && onZ) || (z % 4 == 0 && onX);
					if (accentCol) {
						map.put(new BlockCoord(ox + x, y, oz + z), frameBlock);
					} else {
						map.put(new BlockCoord(ox + x, y, oz + z),
								"minecraft:glass_pane[east=true,west=true,north=true,south=true,waterlogged=false]");
					}
				}
			}
		}
	}

	private static void generateTraditionalWing(
			Map<BlockCoord, String> map,
			int ox, int oy, int oz,
			int w, int d, int h,
			String roofStyle,
			String wallBlock, String frameBlock, String floorBlock, String roofBlock,
			BiomePalette palette) {
		// Foundation plinth under wing if grounded (oy == 1)
		if (oy == 1) {
			for (int x = 0; x < w; x++) {
				for (int z = 0; z < d; z++) {
					map.put(new BlockCoord(ox + x, 0, oz + z), palette.foundation());
				}
			}
		} else {
			for (int x = 0; x < w; x++) {
				for (int z = 0; z < d; z++) {
					map.put(new BlockCoord(ox + x, oy - 1, oz + z), floorBlock);
				}
			}
		}

		for (int dy = 0; dy < h; dy++) {
			int y = oy + dy;
			for (int x = 0; x < w; x++) {
				for (int z = 0; z < d; z++) {
					boolean onX = x == 0 || x == w - 1;
					boolean onZ = z == 0 || z == d - 1;
					if (!onX && !onZ) {
						continue;
					}
					boolean corner = onX && onZ;
					boolean window = !corner && dy >= 1 && dy <= 2 && ((onZ && x == w / 2) || (onX && z == d / 2));
					if (corner || dy == h - 1) {
						map.put(new BlockCoord(ox + x, y, oz + z), frameBlock);
					} else if (window) {
						map.put(new BlockCoord(ox + x, y, oz + z),
								"minecraft:glass_pane[east=true,west=true,north=true,south=true,waterlogged=false]");
					} else {
						map.put(new BlockCoord(ox + x, y, oz + z), wallBlock);
					}
				}
			}
		}

		// Compile roof cleanly using RoofGenerators shifted by (ox, oy - 1, oz)
		BuildPlan wingProxy = new BuildPlan(
				"wing",
				"rustic",
				new Footprint(w, d),
				new Foundation(palette.foundation(), 1, false),
				List.of(new Floor(h, wallBlock, frameBlock, floorBlock)),
				new Roof(roofStyle == null || roofStyle.isBlank() ? "gable" : roofStyle,
						roofBlock, 1, w > d ? "x" : "z"),
				List.of(new Opening("door", "south", 1)),
				List.of());
		List<Placement> roof = RoofGenerators.get(wingProxy.roof().style()).generate(wingProxy, palette);
		for (Placement p : roof) {
			map.put(p.pos().offset(ox, oy - 1, oz), p.stateSpec());
		}
	}

	public static List<Placement> generatePorches(BuildPlan plan, BiomePalette palette) {
		if (plan.porches() == null || plan.porches().isEmpty()) {
			return List.of();
		}
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		String floorBlock = FoundationGenerator.resolveBlock(palette.floor(), "minecraft:oak_planks");
		String postBlock = FoundationGenerator.resolveBlock(palette.corners(), "minecraft:stripped_oak_log");
		String fenceBlock = fenceForPalette(palette);
		String stairBlock = FoundationGenerator.resolveBlock(palette.roof(), "minecraft:oak_stairs");
		String slabBlock = Palettes.slabForRoofBlock(stairBlock, palette);

		Map<BlockCoord, String> map = new LinkedHashMap<>();
		for (PorchSpec porch : plan.porches()) {
			int depth = Math.max(1, Math.min(5, porch.depth()));
			int elevY = Math.max(0, porch.elevationY());
			String wall = porch.wall() == null ? "south" : porch.wall().toLowerCase(Locale.ROOT);

			int xMin = 0;
			int xMax = w - 1;
			int zMin = 0;
			int zMax = d - 1;
			switch (wall) {
				case "south" -> {
					zMin = d;
					zMax = d + depth - 1;
					if (porch.wrapAround()) {
						xMin = -2;
						xMax = w + 1;
					}
				}
				case "north" -> {
					zMin = -depth;
					zMax = -1;
					if (porch.wrapAround()) {
						xMin = -2;
						xMax = w + 1;
					}
				}
				case "east" -> {
					xMin = w;
					xMax = w + depth - 1;
					if (porch.wrapAround()) {
						zMin = -2;
						zMax = d + 1;
					}
				}
				default -> {
					xMin = -depth;
					xMax = -1;
					if (porch.wrapAround()) {
						zMin = -2;
						zMax = d + 1;
					}
				}
			}

			// Deck + pilings + fence railings
			for (int x = xMin; x <= xMax; x++) {
				for (int z = zMin; z <= zMax; z++) {
					map.put(new BlockCoord(x, elevY, z), floorBlock);
					boolean perimeter = x == xMin || x == xMax || z == zMin || z == zMax;
					boolean corner = (x == xMin || x == xMax) && (z == zMin || z == zMax);
					boolean pillar = corner || (perimeter && ((Math.abs(x) + Math.abs(z)) % 3 == 0));
					if (pillar) {
						for (int py = 0; py < elevY; py++) {
							map.put(new BlockCoord(x, py, z), postBlock);
						}
					}
					if (perimeter) {
						if (corner) {
							map.put(new BlockCoord(x, elevY + 1, z), postBlock);
							map.put(new BlockCoord(x, elevY + 2, z), "minecraft:lantern[hanging=false,waterlogged=false]");
						} else {
							map.put(new BlockCoord(x, elevY + 1, z), fenceBlock + "[east=false,north=false,south=false,west=false,waterlogged=false]");
						}
					}
					if (porch.roof()) {
						map.put(new BlockCoord(x, elevY + 4, z), slabBlock + "[type=bottom,waterlogged=false]");
						if (corner) {
							for (int py = elevY + 1; py <= elevY + 3; py++) {
								map.put(new BlockCoord(x, py, z), postBlock);
							}
						}
					}
				}
			}

			// Wide entrance staircase descending from center of front edge down to ground level
			if (porch.stairs()) {
				int stairMid = ("north".equals(wall) || "south".equals(wall)) ? (xMin + xMax) / 2 : (zMin + zMax) / 2;
				int stepOut = Math.max(1, elevY);
				for (int s = 0; s <= stepOut; s++) {
					int sy = elevY - s;
					if (sy < 0) break;
					for (int wide = -1; wide <= 1; wide++) {
						BlockCoord pos = switch (wall) {
							case "south" -> new BlockCoord(stairMid + wide, sy, zMax + s);
							case "north" -> new BlockCoord(stairMid + wide, sy, zMin - s);
							case "east" -> new BlockCoord(xMax + s, sy, stairMid + wide);
							default -> new BlockCoord(xMin - s, sy, stairMid + wide);
						};
						// Clear railing opening at step 0
						if (s == 0) {
							map.put(new BlockCoord(pos.x(), elevY + 1, pos.z()), "minecraft:air");
						}
						String riseDir = switch (wall) {
							case "south" -> "north";
							case "north" -> "south";
							case "east" -> "west";
							default -> "east";
						};
						map.put(pos, stairBlock + "[facing=" + riseDir + ",half=bottom,shape=straight,waterlogged=false]");
						map.put(pos.offset(0, 1, 0), "minecraft:air");
						map.put(pos.offset(0, 2, 0), "minecraft:air");
					}
				}
			}

			// When an elevated porch covers wall `W`, punch a matching door directly onto the elevated deck!
			if (elevY > 0) {
				int doorSlot = ("north".equals(wall) || "south".equals(wall)) ? w / 2 : d / 2;
				BlockCoord deckDoor = switch (wall) {
					case "south" -> new BlockCoord(doorSlot, elevY + 1, d - 1);
					case "north" -> new BlockCoord(doorSlot, elevY + 1, 0);
					case "east" -> new BlockCoord(w - 1, elevY + 1, doorSlot);
					default -> new BlockCoord(0, elevY + 1, doorSlot);
				};
				String doorBlock = FoundationGenerator.resolveBlock(palette.door(), "minecraft:oak_door");
				map.put(deckDoor, doorBlock + "[facing=" + wall + ",half=lower,hinge=left,open=false,powered=false]");
				map.put(deckDoor.offset(0, 1, 0), doorBlock + "[facing=" + wall + ",half=upper,hinge=left,open=false,powered=false]");
			}
		}

		return FoundationGenerator.toSortedList(map);
	}

	private static String fenceForPalette(BiomePalette palette) {
		String w = palette.walls() == null ? "" : palette.walls();
		if (w.contains("spruce")) return "minecraft:spruce_fence";
		if (w.contains("cherry")) return "minecraft:cherry_fence";
		if (w.contains("dark_oak")) return "minecraft:dark_oak_fence";
		return "minecraft:oak_fence";
	}
}
