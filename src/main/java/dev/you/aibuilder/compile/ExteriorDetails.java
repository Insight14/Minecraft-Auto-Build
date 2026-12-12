package dev.you.aibuilder.compile;

import dev.you.aibuilder.compile.Openings.DoorPlacement;
import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.Floor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Adds seeded per-execution exterior details (chimney, porch/awning, buttresses, planters, side nook,
 * and lanterns) so repeated runs at identical world seed & coordinates differ structurally and visually.
 */
public final class ExteriorDetails {
	private ExteriorDetails() {
	}

	public static List<Placement> generate(BuildPlan plan, BiomePalette palette, long designSeed) {
		if (designSeed == 0L) {
			return List.of();
		}
		Random rng = new Random(designSeed);
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		int wallTop = 1;
		for (Floor f : plan.floors()) {
			wallTop += f.height();
		}

		String foundationBlock = FoundationGenerator.resolveBlock(plan.foundation().block(), palette.foundation());
		String cornerBlock = FoundationGenerator.resolveBlock(palette.corners(), "minecraft:stripped_oak_log");
		String wallBlock = FoundationGenerator.resolveBlock(palette.walls(), "minecraft:oak_planks");
		String slabBlock = Palettes.slabForRoofBlock(plan.roof().block(), palette);
		String accentBlock = pickNonStairExtra(palette, foundationBlock);

		Map<BlockCoord, String> map = new LinkedHashMap<>();
		List<DoorPlacement> doors = Openings.primaryDoors(plan);
		String primaryDoorWall = doors.isEmpty() ? "south" : doors.getFirst().wall();

		// 1. Exterior Entrance Porch / Awning + Steps + Flanking Lanterns at primary doors
		for (DoorPlacement door : doors) {
			addEntranceFeature(map, door, foundationBlock, cornerBlock, slabBlock, rng.nextInt(3));
		}

		// 2. Exterior Chimney Stack on a non-door wall
		if (rng.nextInt(10) < 8) {
			String chimneyWall = pickSideWallExcluding(primaryDoorWall, rng);
			addChimney(map, chimneyWall, w, d, wallTop, foundationBlock, accentBlock, slabBlock, rng.nextBoolean());
		}

		// 3. Foundation Buttresses / Corner Lantern Posts
		int buttressStyle = rng.nextInt(3);
		if (buttressStyle == 0) {
			// Corner stone plinth caps + hanging/post lanterns
			int[][] corners = { { -1, -1 }, { w, -1 }, { -1, d }, { w, d } };
			for (int i = 0; i < corners.length; i++) {
				int cx = corners[i][0];
				int cz = corners[i][1];
				map.put(new BlockCoord(cx, 0, cz), foundationBlock);
				map.put(new BlockCoord(cx, 1, cz), "minecraft:oak_fence[east=false,north=false,south=false,west=false,waterlogged=false]");
				if (i % 2 == (int) (Math.abs(designSeed) % 2)) {
					map.put(new BlockCoord(cx, 2, cz), "minecraft:lantern[hanging=false,waterlogged=false]");
				}
			}
		} else if (buttressStyle == 1) {
			// Side trim pillars at corners
			for (int y = 0; y <= Math.min(2, wallTop - 1); y++) {
				map.put(new BlockCoord(-1, y, 0), accentBlock);
				map.put(new BlockCoord(w, y, d - 1), accentBlock);
			}
			map.put(new BlockCoord(-1, Math.min(3, wallTop), 0), slabBlock);
			map.put(new BlockCoord(w, Math.min(3, wallTop), d - 1), slabBlock);
		} else {
			// Planter boxes beneath opposite wall from door
			String oppositeWall = oppositeWall(primaryDoorWall);
			addWindowPlanters(map, oppositeWall, w, d, cornerBlock);
		}

		// 4. Optional Exterior Side Nook / Storage Bay (varies silhouette & >= 5% extra block footprint)
		if (w >= 7 && d >= 7 && rng.nextInt(10) < 7) {
			String nookWall = pickSideWallExcluding(primaryDoorWall, rng);
			addSideNook(map, nookWall, w, d, foundationBlock, wallBlock, slabBlock);
		}

		return FoundationGenerator.toSortedList(map);
	}

	private static void addEntranceFeature(
			Map<BlockCoord, String> map,
			DoorPlacement door,
			String foundation,
			String pillar,
			String slab,
			int variant) {
		BlockCoord pos = door.lowerPos();
		int dx = 0;
		int dz = 0;
		int px = 0;
		int pz = 0;
		switch (door.wall()) {
			case "north" -> {
				dz = -1;
				px = 1;
			}
			case "south" -> {
				dz = 1;
				px = 1;
			}
			case "west" -> {
				dx = -1;
				pz = 1;
			}
			case "east" -> {
				dx = 1;
				pz = 1;
			}
			default -> {
				dz = 1;
				px = 1;
			}
		}

		// Keep direct doorway outward air clear while building threshold step & awning
		BlockCoord front1 = pos.offset(dx, 0, dz);
		BlockCoord front2 = pos.offset(dx * 2, 0, dz * 2);
		map.put(new BlockCoord(front1.x(), 0, front1.z()), foundation);
		map.put(new BlockCoord(front1.x() + px, 0, front1.z() + pz), foundation);
		map.put(new BlockCoord(front1.x() - px, 0, front1.z() - pz), foundation);
		map.put(new BlockCoord(front2.x(), 0, front2.z()), slab + "[type=bottom,waterlogged=false]");

		if (variant == 0) {
			// Full covered porch canopy with flanking posts & lanterns
			for (int y = 1; y <= 2; y++) {
				map.put(front1.offset(px, y - 1, pz), pillar);
				map.put(front1.offset(-px, y - 1, -pz), pillar);
			}
			map.put(front1.offset(0, 2, 0), slab + "[type=bottom,waterlogged=false]");
			map.put(front1.offset(px, 2, pz), slab + "[type=bottom,waterlogged=false]");
			map.put(front1.offset(-px, 2, -pz), slab + "[type=bottom,waterlogged=false]");
			map.put(front1.offset(px, 3, pz), "minecraft:lantern[hanging=false,waterlogged=false]");
		} else if (variant == 1) {
			// Compact lintel awning & side lanterns
			map.put(front1.offset(0, 2, 0), slab + "[type=top,waterlogged=false]");
			map.put(front1.offset(px, 2, pz), slab + "[type=top,waterlogged=false]");
			map.put(front1.offset(-px, 2, -pz), slab + "[type=top,waterlogged=false]");
			map.put(front1.offset(px, 0, pz), "minecraft:oak_fence[east=false,north=false,south=false,west=false,waterlogged=false]");
			map.put(front1.offset(px, 1, pz), "minecraft:lantern[hanging=false,waterlogged=false]");
		} else {
			// Extended timber deck landing
			map.put(new BlockCoord(front2.x() + px, 0, front2.z() + pz), foundation);
			map.put(new BlockCoord(front2.x() - px, 0, front2.z() - pz), foundation);
			map.put(front1.offset(px, 0, pz), "minecraft:oak_fence[east=false,north=false,south=false,west=false,waterlogged=false]");
			map.put(front1.offset(-px, 0, -pz), "minecraft:oak_fence[east=false,north=false,south=false,west=false,waterlogged=false]");
			map.put(front1.offset(-px, 1, -pz), "minecraft:lantern[hanging=false,waterlogged=false]");
		}
	}

	private static void addChimney(
			Map<BlockCoord, String> map,
			String wall,
			int w,
			int d,
			int wallTop,
			String stone,
			String accent,
			String slab,
			boolean tallFlue) {
		int cx;
		int cz;
		switch (wall) {
			case "north" -> {
				cx = 1;
				cz = -1;
			}
			case "south" -> {
				cx = w - 2;
				cz = d;
			}
			case "west" -> {
				cx = -1;
				cz = 1;
			}
			default -> {
				cx = w;
				cz = d - 2;
			}
		}
		int topY = wallTop + (tallFlue ? 3 : 2);
		for (int y = 0; y <= topY; y++) {
			String block = (y <= 1) ? accent : stone;
			map.put(new BlockCoord(cx, y, cz), block);
		}
		map.put(new BlockCoord(cx, topY + 1, cz), slab + "[type=bottom,waterlogged=false]");
	}

	private static void addWindowPlanters(Map<BlockCoord, String> map, String wall, int w, int d, String sillBlock) {
		int midX = w / 2;
		int midZ = d / 2;
		BlockCoord base;
		switch (wall) {
			case "north" -> base = new BlockCoord(midX, 1, -1);
			case "south" -> base = new BlockCoord(midX, 1, d);
			case "west" -> base = new BlockCoord(-1, 1, midZ);
			default -> base = new BlockCoord(w, 1, midZ);
		}
		map.put(new BlockCoord(base.x(), 0, base.z()), sillBlock);
		map.put(base, "minecraft:oak_leaves[distance=7,persistent=true,waterlogged=false]");
	}

	private static void addSideNook(
			Map<BlockCoord, String> map,
			String wall,
			int w,
			int d,
			String foundation,
			String wallBlock,
			String slab) {
		int startX;
		int startZ;
		switch (wall) {
			case "north" -> {
				startX = w / 2 - 1;
				startZ = -2;
			}
			case "south" -> {
				startX = w / 2 - 1;
				startZ = d;
			}
			case "west" -> {
				startX = -2;
				startZ = d / 2 - 1;
			}
			default -> {
				startX = w;
				startZ = d / 2 - 1;
			}
		}
		boolean horizontal = "north".equals(wall) || "south".equals(wall);
		for (int i = 0; i < 3; i++) {
			for (int j = 0; j < 2; j++) {
				int x = horizontal ? startX + i : startX + j;
				int z = horizontal ? startZ + j : startZ + i;
				map.put(new BlockCoord(x, 0, z), foundation);
				if (i == 0 || i == 2) {
					map.put(new BlockCoord(x, 1, z), wallBlock);
					map.put(new BlockCoord(x, 2, z), wallBlock);
				} else {
					map.put(new BlockCoord(x, 1, z), "minecraft:barrel[facing=up,open=false]");
				}
				map.put(new BlockCoord(x, 3, z), slab + "[type=bottom,waterlogged=false]");
			}
		}
	}

	private static String pickSideWallExcluding(String excluded, Random rng) {
		List<String> candidates = List.of("north", "south", "east", "west");
		for (int i = 0; i < 6; i++) {
			String picked = candidates.get(rng.nextInt(candidates.size()));
			if (!picked.equalsIgnoreCase(excluded)) {
				return picked;
			}
		}
		return oppositeWall(excluded);
	}

	private static String oppositeWall(String wall) {
		return switch (wall.toLowerCase()) {
			case "north" -> "south";
			case "south" -> "north";
			case "east" -> "west";
			default -> "east";
		};
	}

	private static String pickNonStairExtra(BiomePalette palette, String fallback) {
		for (String ex : palette.extras()) {
			if (!ex.endsWith("_stairs") && !ex.endsWith("_slab")) {
				return ex;
			}
		}
		return fallback;
	}
}
