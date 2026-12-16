package dev.you.aibuilder.compile;

import dev.you.aibuilder.compile.Openings.DoorPlacement;
import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.DetailSpec;
import dev.you.aibuilder.plan.Floor;
import dev.you.aibuilder.plan.Opening;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Adds pro-builder facade depth, timber cross-beams, window shutters/planters, weathered stone
 * texture mixes, brick/campfire chimneys, hanging lanterns, and cleared modern pools — strictly
 * respecting door walls and clearance zones.
 */
public final class ProDetailing {
	private ProDetailing() {
	}

	public static List<Placement> generate(BuildPlan plan, BiomePalette palette, long designSeed) {
		if (plan.isTreehouse()) {
			return List.of();
		}
		DetailSpec detail = plan.details() != null
				? plan.details()
				: DetailSpec.defaultFor(plan.style(), plan.resolvedArchetype());
		boolean modern = "modern".equalsIgnoreCase(plan.style()) || "modern".equalsIgnoreCase(plan.resolvedArchetype());

		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		int wallTop = 1;
		for (Floor f : plan.floors()) {
			wallTop += f.height();
		}

		List<DoorPlacement> doors = Openings.primaryDoors(plan);
		Set<String> doorWalls = new HashSet<>();
		Set<BlockCoord> protectedDoorZones = new HashSet<>();
		String primaryDoorWall = doors.isEmpty() ? "south" : doors.getFirst().wall();
		for (DoorPlacement dp : doors) {
			doorWalls.add(dp.wall().toLowerCase(Locale.ROOT));
			BlockCoord c = dp.lowerPos();
			for (int ox = -1; ox <= 1; ox++) {
				for (int oz = -1; oz <= 1; oz++) {
					for (int oy = 0; oy <= 2; oy++) {
						protectedDoorZones.add(c.offset(ox, oy, oz));
					}
				}
			}
		}

		Map<BlockCoord, String> map = new LinkedHashMap<>();
		Random rng = new Random(designSeed == 0L ? 42L : designSeed);
		String frameLog = palette.corners();
		String trapdoor = trapdoorForPalette(palette);

		// 1. Proud Timber Frame Bands & Lanterns (for houses & cabins; never block ground door y=1..2)
		if (detail.proudFrame() && !modern) {
			int yBand = 1;
			for (int i = 0; i < plan.floors().size(); i++) {
				Floor f = plan.floors().get(i);
				int beamY = yBand + f.height() - 1;
				for (int x = -1; x <= w; x++) {
					BlockCoord n = new BlockCoord(x, beamY, -1);
					BlockCoord s = new BlockCoord(x, beamY, d);
					if (!protectedDoorZones.contains(n)) map.put(n, frameLog);
					if (!protectedDoorZones.contains(s)) map.put(s, frameLog);
				}
				for (int z = 0; z < d; z++) {
					BlockCoord west = new BlockCoord(-1, beamY, z);
					BlockCoord east = new BlockCoord(w, beamY, z);
					if (!protectedDoorZones.contains(west)) map.put(west, frameLog);
					if (!protectedDoorZones.contains(east)) map.put(east, frameLog);
				}
				yBand += f.height();
			}
			int lanY = Math.max(2, wallTop - 1);
			map.put(new BlockCoord(-1, lanY, -1), "minecraft:lantern[hanging=true,waterlogged=false]");
			map.put(new BlockCoord(w, lanY, -1), "minecraft:lantern[hanging=true,waterlogged=false]");
			map.put(new BlockCoord(-1, lanY, d), "minecraft:lantern[hanging=true,waterlogged=false]");
			map.put(new BlockCoord(w, lanY, d), "minecraft:lantern[hanging=true,waterlogged=false]");
		}

		// 2. Weathered Stone Foundation & Lower Wall Variation
		if (detail.weatheredStone() && !modern) {
			for (int x = 0; x < w; x++) {
				for (int z = 0; z < d; z++) {
					boolean edge = x == 0 || x == w - 1 || z == 0 || z == d - 1;
					if (edge && rng.nextInt(5) == 0) {
						map.put(new BlockCoord(x, 0, z),
								rng.nextBoolean() ? "minecraft:mossy_cobblestone" : "minecraft:stone_bricks");
					}
				}
			}
		}

		// 3. Flower Boxes & Window Shutters ONLY on non-door walls (so they never block doors!)
		if ((detail.flowerBoxes() || detail.windowShutters()) && !modern) {
			for (Opening o : plan.openings()) {
				if (!"window".equalsIgnoreCase(o.type()) || o.count() <= 0) {
					continue;
				}
				String wall = o.wall().toLowerCase(Locale.ROOT);
				if (doorWalls.contains(wall)) {
					continue;
				}
				int len = ("north".equals(wall) || "south".equals(wall)) ? w : d;
				int slot = len / 2;
				BlockCoord outside = switch (wall) {
					case "north" -> new BlockCoord(slot, 1, -1);
					case "south" -> new BlockCoord(slot, 1, d);
					case "west" -> new BlockCoord(-1, 1, slot);
					default -> new BlockCoord(w, 1, slot);
				};
				if (protectedDoorZones.contains(outside)) {
					continue;
				}
				if (detail.flowerBoxes()) {
					map.put(new BlockCoord(outside.x(), 0, outside.z()), frameLog);
					map.put(outside, "minecraft:flowering_azalea");
				}
				if (detail.windowShutters()) {
					map.put(outside.offset(0, 1, 0), trapdoor + "[facing=" + wall + ",half=bottom,open=true,powered=false,waterlogged=false]");
				}
			}
		}

		// 4. Brick/Stone Chimney with Campfire Smoke positioned on a door-free wall
		if (detail.chimney() && !modern) {
			String chimWall = pickNonDoorWall(primaryDoorWall, doorWalls);
			int cx = switch (chimWall) {
				case "west" -> -1;
				case "east" -> w;
				case "north" -> 1;
				default -> w - 2;
			};
			int cz = switch (chimWall) {
				case "north" -> -1;
				case "south" -> d;
				default -> Math.max(1, d / 2);
			};
			for (int y = 0; y <= wallTop + 3; y++) {
				String block = (y <= 2) ? "minecraft:bricks" : "minecraft:stone_bricks";
				map.put(new BlockCoord(cx, y, cz), block);
			}
			map.put(new BlockCoord(cx, wallTop + 4, cz), "minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]");
			map.put(new BlockCoord(cx, wallTop + 5, cz), "minecraft:brick_slab[type=top,waterlogged=false]");
		}

		// 5. Modern Recessed Swimming Pool + Quartz Coping + Air Clearance (always placed AWAY from door wall!)
		if (detail.pool() || (modern && w >= 7 && designSeed % 3L != 0L)) {
			String poolWall = pickNonDoorWall(primaryDoorWall, doorWalls);
			int poolW = Math.min(6, Math.max(4, w - 2));
			int poolD = 4;
			int px0;
			int pz0;
			if ("north".equals(poolWall)) {
				px0 = 1;
				pz0 = -poolD - 2;
			} else if ("west".equals(poolWall)) {
				px0 = -poolW - 2;
				pz0 = 1;
			} else if ("east".equals(poolWall)) {
				px0 = w + 2;
				pz0 = 1;
			} else {
				px0 = 1;
				pz0 = d + 2;
			}
			for (int x = px0 - 1; x <= px0 + poolW; x++) {
				for (int z = pz0 - 1; z <= pz0 + poolD; z++) {
					boolean rim = x == px0 - 1 || x == px0 + poolW || z == pz0 - 1 || z == pz0 + poolD;
					map.put(new BlockCoord(x, -1, z), "minecraft:smooth_quartz");
					map.put(new BlockCoord(x, 0, z), rim ? "minecraft:smooth_quartz" : "minecraft:water[level=0]");
					// Clear any existing tall grass/flowers/snow above the water basin!
					for (int clearY = 1; clearY <= 3; clearY++) {
						map.put(new BlockCoord(x, clearY, z), "minecraft:air");
					}
					if (rim && (x == px0 - 1 || x == px0 + poolW) && z == pz0 + poolD / 2) {
						map.put(new BlockCoord(x, 1, z), "minecraft:lantern[hanging=false,waterlogged=false]");
					}
				}
			}
		}

		return FoundationGenerator.toSortedList(map);
	}

	private static String pickNonDoorWall(String primaryDoorWall, Set<String> doorWalls) {
		String opp = switch (primaryDoorWall.toLowerCase(Locale.ROOT)) {
			case "south" -> "north";
			case "north" -> "south";
			case "east" -> "west";
			default -> "east";
		};
		if (!doorWalls.contains(opp)) {
			return opp;
		}
		for (String candidate : List.of("north", "east", "west", "south")) {
			if (!doorWalls.contains(candidate)) {
				return candidate;
			}
		}
		return opp;
	}

	private static String trapdoorForPalette(BiomePalette palette) {
		String w = palette.walls() == null ? "" : palette.walls();
		if (w.contains("spruce")) return "minecraft:spruce_trapdoor";
		if (w.contains("cherry")) return "minecraft:cherry_trapdoor";
		if (w.contains("dark_oak")) return "minecraft:dark_oak_trapdoor";
		return "minecraft:oak_trapdoor";
	}
}
