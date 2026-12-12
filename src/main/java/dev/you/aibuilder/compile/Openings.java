package dev.you.aibuilder.compile;

import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.Floor;
import dev.you.aibuilder.plan.Opening;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Generates ground-floor doors, ground/upper-floor glass windows, and vertical ladders for multi-floor plans.
 */
public final class Openings {
	private Openings() {
	}

	public static List<Placement> generate(BuildPlan plan, BiomePalette palette) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		String doorBlock = FoundationGenerator.resolveBlock(palette.door(), "minecraft:oak_door");
		String windowSpecX = "minecraft:glass_pane[east=true,west=true,north=false,south=false,waterlogged=false]";
		String windowSpecZ = "minecraft:glass_pane[east=false,west=false,north=true,south=true,waterlogged=false]";

		Map<BlockCoord, String> map = new LinkedHashMap<>();
		Map<String, Set<Integer>> occupiedByWall = new HashMap<>();
		for (String wall : List.of("north", "south", "east", "west")) {
			occupiedByWall.put(wall, new HashSet<>());
		}

		// 1. Place doors first on floor 0 (y = 1..2)
		for (Opening opening : plan.openings()) {
			if (!"door".equalsIgnoreCase(opening.type()) || opening.count() <= 0) {
				continue;
			}
			String wall = opening.wall().toLowerCase(Locale.ROOT);
			int wallLen = wallLength(wall, w, d);
			List<Integer> slots = pickSlots(wallLen, opening.count(), 1, occupiedByWall.get(wall));
			for (int slot : slots) {
				occupiedByWall.get(wall).add(slot);
				BlockCoord lower = wallCoord(wall, slot, 1, w, d);
				BlockCoord upper = wallCoord(wall, slot, 2, w, d);
				String facing = outwardFacing(wall);
				map.put(lower, doorBlock + "[facing=" + facing + ",half=lower,hinge=left,open=false,powered=false]");
				map.put(upper, doorBlock + "[facing=" + facing + ",half=upper,hinge=left,open=false,powered=false]");
				// Clear one block outside and inside the door so player has clear access
				BlockCoord outside = outwardStep(wall, lower);
				map.put(outside, "minecraft:air");
				map.put(outside.offset(0, 1, 0), "minecraft:air");
			}
		}

		// 2. Place windows across each floor (never within 1 block of corners: index in [2 .. wallLen - 3])
		for (Opening opening : plan.openings()) {
			if (!"window".equalsIgnoreCase(opening.type()) || opening.count() <= 0) {
				continue;
			}
			String wall = opening.wall().toLowerCase(Locale.ROOT);
			int wallLen = wallLength(wall, w, d);
			if (wallLen < 5) {
				continue;
			}
			List<Integer> slots = pickSlots(wallLen, opening.count(), 2, occupiedByWall.get(wall));
			String paneSpec = ("north".equals(wall) || "south".equals(wall)) ? windowSpecX : windowSpecZ;

			int yBase = 1;
			for (int floorIdx = 0; floorIdx < plan.floors().size(); floorIdx++) {
				Floor floor = plan.floors().get(floorIdx);
				int winY = yBase + 1;
				for (int slot : slots) {
					occupiedByWall.get(wall).add(slot);
					map.put(wallCoord(wall, slot, winY, w, d), paneSpec);
					if (floor.height() >= 5 && winY + 1 < yBase + floor.height() - 1) {
						map.put(wallCoord(wall, slot, winY + 1, w, d), paneSpec);
					}
				}
				yBase += floor.height();
			}
		}

		// 3. Add ladder up the stairwell for multi-story buildings
		if (plan.floors().size() > 1) {
			int totalH = 0;
			for (int i = 0; i < plan.floors().size() - 1; i++) {
				totalH += plan.floors().get(i).height();
			}
			int ladderX = w - 2;
			int ladderZ = d - 2;
			// Attach to south wall (z = d - 1) facing north
			for (int y = 1; y <= totalH + 1; y++) {
				map.put(new BlockCoord(ladderX, y, ladderZ), "minecraft:ladder[facing=north,waterlogged=false]");
			}
		}

		return FoundationGenerator.toSortedList(map);
	}

	record DoorPlacement(String wall, BlockCoord lowerPos) {
	}

	static List<DoorPlacement> primaryDoors(BuildPlan plan) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		List<DoorPlacement> doors = new ArrayList<>();
		Set<Integer> used = new HashSet<>();
		for (Opening opening : plan.openings()) {
			if (!"door".equalsIgnoreCase(opening.type()) || opening.count() <= 0) {
				continue;
			}
			String wall = opening.wall().toLowerCase(Locale.ROOT);
			int wallLen = wallLength(wall, w, d);
			for (int slot : pickSlots(wallLen, opening.count(), 1, used)) {
				doors.add(new DoorPlacement(wall, wallCoord(wall, slot, 1, w, d)));
			}
		}
		return doors;
	}

	static List<BlockCoord> doorClearanceCells(BuildPlan plan) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		List<BlockCoord> clearance = new ArrayList<>();
		Set<Integer> used = new HashSet<>();
		for (Opening opening : plan.openings()) {
			if (!"door".equalsIgnoreCase(opening.type()) || opening.count() <= 0) {
				continue;
			}
			String wall = opening.wall().toLowerCase(Locale.ROOT);
			int wallLen = wallLength(wall, w, d);
			for (int slot : pickSlots(wallLen, opening.count(), 1, used)) {
				BlockCoord doorPos = wallCoord(wall, slot, 1, w, d);
				clearance.add(inwardStep(wall, doorPos));
			}
		}
		return clearance;
	}

	private static List<Integer> pickSlots(int wallLen, int count, int margin, Set<Integer> occupied) {
		int min = margin;
		int max = wallLen - 1 - margin;
		if (min > max || count <= 0) {
			return List.of();
		}
		List<Integer> chosen = new ArrayList<>();
		if (count == 1) {
			int center = wallLen / 2;
			if (center >= min && center <= max && !occupied.contains(center)) {
				chosen.add(center);
				return chosen;
			}
		}
		for (int i = 0; i < count; i++) {
			int candidate = (count == 1)
					? (min + max) / 2
					: min + Math.round((float) i * (max - min) / (count - 1));
			int resolved = findNearestFree(candidate, min, max, occupied);
			if (resolved >= 0) {
				chosen.add(resolved);
				occupied.add(resolved);
			}
		}
		return chosen;
	}

	private static int findNearestFree(int target, int min, int max, Set<Integer> occupied) {
		for (int delta = 0; delta <= max - min; delta++) {
			int right = target + delta;
			if (right >= min && right <= max && !occupied.contains(right)) {
				return right;
			}
			int left = target - delta;
			if (delta > 0 && left >= min && left <= max && !occupied.contains(left)) {
				return left;
			}
		}
		return -1;
	}

	private static int wallLength(String wall, int w, int d) {
		return ("north".equals(wall) || "south".equals(wall)) ? w : d;
	}

	private static BlockCoord wallCoord(String wall, int slot, int y, int w, int d) {
		return switch (wall) {
			case "north" -> new BlockCoord(slot, y, 0);
			case "south" -> new BlockCoord(slot, y, d - 1);
			case "west" -> new BlockCoord(0, y, slot);
			case "east" -> new BlockCoord(w - 1, y, slot);
			default -> new BlockCoord(slot, y, 0);
		};
	}

	private static String outwardFacing(String wall) {
		return wall;
	}

	private static BlockCoord outwardStep(String wall, BlockCoord pos) {
		return switch (wall) {
			case "north" -> pos.offset(0, 0, -1);
			case "south" -> pos.offset(0, 0, 1);
			case "west" -> pos.offset(-1, 0, 0);
			case "east" -> pos.offset(1, 0, 0);
			default -> pos;
		};
	}

	private static BlockCoord inwardStep(String wall, BlockCoord pos) {
		return switch (wall) {
			case "north" -> pos.offset(0, 0, 1);
			case "south" -> pos.offset(0, 0, -1);
			case "west" -> pos.offset(1, 0, 0);
			case "east" -> pos.offset(-1, 0, 0);
			default -> pos;
		};
	}
}
