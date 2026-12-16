package dev.you.aibuilder.compile;

import dev.you.aibuilder.compile.Openings.DoorPlacement;
import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Generates procedural, archetype-aware interiors inspired by both clean minimalist
 * starter rooms and detailed modern, rustic hearth, and botanical conservatory styles.
 */
public final class Interior {
	public enum Theme {
		BASIC_STARTER,
		MODERN_SLEEK,
		COZY_HEARTH,
		BOTANICAL_CONSERVATORY
	}

	private record StyleKit(
			String stairs,
			String slab,
			String trapdoor,
			String fence,
			String leaves,
			String pottedPlant,
			String bed,
			String primaryCarpet,
			String accentCarpet,
			String counterBase,
			String counterTop,
			String sofaBlock) {
	}

	private Interior() {
	}

	/**
	 * Deterministic zero-seed interior pass preserved for golden compiler stability.
	 */
	public static List<Placement> generate(BuildPlan plan, BiomePalette palette) {
		if (plan.interior() == null || plan.interior().isEmpty()) {
			return List.of();
		}
		int w = plan.footprint().width();
		int d = plan.footprint().depth();

		Set<BlockCoord> reserved = buildReservedCells(plan, w, d);
		List<BlockCoord> spacedSlots = buildSpacedSlots(w, d);
		Map<BlockCoord, String> map = new LinkedHashMap<>();

		int upperFloorY = upperFloorBaseY(plan);
		int slotIdx = 0;
		for (int idx = 0; idx < plan.interior().size(); idx++) {
			String item = plan.interior().get(idx).toLowerCase(Locale.ROOT);

			if ("carpet".equals(item)) {
				int rx = w / 2;
				int rz = d / 2;
				for (int ox = 0; ox <= (w >= 7 ? 1 : 0); ox++) {
					for (int oz = 0; oz <= (d >= 7 ? 1 : 0); oz++) {
						BlockCoord cp = new BlockCoord(rx + ox - (w >= 7 ? 1 : 0), 1, rz + oz - (d >= 7 ? 1 : 0));
						if (!reserved.contains(cp) && !map.containsKey(cp)) {
							map.put(cp, "minecraft:red_carpet");
						}
					}
				}
				continue;
			}
			if ("table".equals(item)) {
				BlockCoord center = new BlockCoord(w / 2, 1, d / 2);
				if (!reserved.contains(center) && !map.containsKey(center)) {
					map.put(center, "minecraft:oak_fence[east=false,north=false,south=false,west=false,waterlogged=false]");
					continue;
				}
			}

			int targetY = ("bed".equals(item) || "bookshelf".equals(item)) && upperFloorY > 0 && idx > 0
					? upperFloorY
					: 1;

			while (slotIdx < spacedSlots.size()) {
				BlockCoord candidate = new BlockCoord(spacedSlots.get(slotIdx).x(), targetY, spacedSlots.get(slotIdx).z());
				if (!reserved.contains(candidate) && !map.containsKey(candidate)) {
					break;
				}
				slotIdx++;
			}
			if (slotIdx >= spacedSlots.size()) {
				break;
			}
			BlockCoord raw = spacedSlots.get(slotIdx++);
			BlockCoord pos = new BlockCoord(raw.x(), targetY, raw.z());

			switch (item) {
				case "bed" -> {
					BlockCoord head = pos.offset(1, 0, 0);
					if (head.x() <= w - 2 && !reserved.contains(head) && !map.containsKey(head)) {
						map.put(pos, "minecraft:red_bed[facing=east,part=foot,occupied=false]");
						map.put(head, "minecraft:red_bed[facing=east,part=head,occupied=false]");
					} else {
						map.put(pos, "minecraft:white_wool");
					}
				}
				case "crafting_table" -> map.put(pos, "minecraft:crafting_table");
				case "furnace" -> map.put(pos, "minecraft:furnace[facing=south,lit=false]");
				case "chest" -> map.put(pos, "minecraft:chest[facing=south,type=single,waterlogged=false]");
				case "lantern" -> map.put(pos, "minecraft:lantern[hanging=false,waterlogged=false]");
				case "torch" -> map.put(pos, "minecraft:torch");
				case "bookshelf" -> map.put(pos, "minecraft:bookshelf");
				case "barrel" -> map.put(pos, "minecraft:barrel[facing=up,open=false]");
				case "anvil" -> map.put(pos, "minecraft:anvil[facing=north]");
				default -> {
				}
			}
		}
		return FoundationGenerator.toSortedList(map);
	}

	/**
	 * Creative seed-varied interior generator mixing multi-block room assemblies,
	 * natural botanical accents, sleek modern lounges/kitchenettes, cozy hearths,
	 * and occasional clean/basic uncluttered layouts.
	 */
	public static List<Placement> generate(BuildPlan plan, BiomePalette palette, long designSeed) {
		if (designSeed == 0L) {
			return generate(plan, palette);
		}
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		if (w < 4 || d < 4) {
			return generate(plan, palette);
		}

		Random rng = new Random(mixSeed(designSeed));
		Theme theme = selectTheme(plan, palette, rng);
		StyleKit kit = buildStyleKit(plan, palette, theme, rng);
		Set<BlockCoord> reserved = buildReservedCells(plan, w, d);
		Map<BlockCoord, String> map = new LinkedHashMap<>();

		int groundH = plan.floors().isEmpty() ? 3 : plan.floors().getFirst().height();
		int upperFloorY = upperFloorBaseY(plan);
		int upperH = (upperFloorY > 0 && plan.floors().size() >= 2) ? plan.floors().get(1).height() : 0;

		if (theme == Theme.BASIC_STARTER) {
			populateBasicStarter(map, reserved, w, d, groundH, upperFloorY, kit, plan, rng);
		} else {
			populateCreativeTheme(map, reserved, w, d, groundH, upperFloorY, upperH, theme, kit, plan, rng);
		}

		return FoundationGenerator.toSortedList(map);
	}

	public static Theme selectTheme(BuildPlan plan, BiomePalette palette, long designSeed) {
		return selectTheme(plan, palette, new Random(mixSeed(designSeed)));
	}

	private static long mixSeed(long z) {
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}

	public static Theme selectTheme(BuildPlan plan, BiomePalette palette, Random rng) {
		// Intentionally keep ~25% of executions clean, airy, and basic/uncluttered
		if (rng.nextInt(4) == 0) {
			return Theme.BASIC_STARTER;
		}
		String arch = plan.resolvedArchetype();
		String style = plan.style() == null ? "" : plan.style().toLowerCase(Locale.ROOT);
		String walls = palette.walls().toLowerCase(Locale.ROOT);

		if ("modern".equals(arch) || "modern".equals(style) || walls.contains("quartz") || walls.contains("concrete")) {
			return rng.nextInt(6) == 0 ? Theme.BOTANICAL_CONSERVATORY : Theme.MODERN_SLEEK;
		}
		if (walls.contains("cherry") || walls.contains("jungle") || walls.contains("mangrove")) {
			int roll = rng.nextInt(5);
			return roll <= 2 ? Theme.BOTANICAL_CONSERVATORY : (roll == 3 ? Theme.COZY_HEARTH : Theme.MODERN_SLEEK);
		}
		int roll = rng.nextInt(10);
		if (roll <= 4) {
			return Theme.COZY_HEARTH;
		}
		if (roll <= 7) {
			return Theme.BOTANICAL_CONSERVATORY;
		}
		return Theme.MODERN_SLEEK;
	}

	private static void populateBasicStarter(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int groundH,
			int upperFloorY,
			StyleKit kit,
			BuildPlan plan,
			Random rng) {
		int bedY = upperFloorY > 0 ? upperFloorY : 1;
		placeSimpleBedWithSideTable(map, reserved, w, d, bedY, kit, rng, false);
		if (upperFloorY > 0 && rng.nextBoolean()) {
			placeWardrobeAndBooks(map, reserved, w, d, upperFloorY, kit, rng);
		}
		placeCompactUtilityPair(map, reserved, w, d, 1, kit, rng);

		if (rng.nextBoolean()) {
			placeCredenzaWall(map, reserved, w, d, 1, kit, rng);
		}
		if (w >= 6 && d >= 6 && rng.nextInt(3) != 0) {
			placeRug(map, reserved, w, d, 1, kit.primaryCarpet(), kit.accentCarpet(), true);
		}
		if (groundH >= 4 && rng.nextBoolean()) {
			placeHangingLantern(map, w / 2, 1 + groundH - 1, d / 2, false);
		}
		ensurePromptEssentials(map, reserved, w, d, 1, plan, kit);
	}

	private static void populateCreativeTheme(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int groundH,
			int upperFloorY,
			int upperH,
			Theme theme,
			StyleKit kit,
			BuildPlan plan,
			Random rng) {
		// Ground floor focal vignette: Lounge/Dining/Kitchenette OR Conservatory Reading Nook
		switch (theme) {
			case MODERN_SLEEK -> {
				if (w >= 7 && d >= 7) {
					placeLoungeSeating(map, reserved, w, d, 1, kit, rng, true);
					placeKitchenetteCounter(map, reserved, w, d, 1, kit, true);
				} else {
					placeStudyDeskNook(map, reserved, w, d, 1, kit, true);
				}
			}
			case COZY_HEARTH -> {
				placeHearthOrKitchen(map, reserved, w, d, 1, kit, rng);
				if (w >= 7 && d >= 7) {
					placeDiningOrReadingTable(map, reserved, w, d, 1, kit, rng);
				}
				placeWardrobeAndBooks(map, reserved, w, d, 1, kit, rng);
			}
			case BOTANICAL_CONSERVATORY -> {
				placeIndoorPlanterCorners(map, reserved, w, d, 1, kit, rng);
				if (w >= 7 && d >= 7) {
					placeLoungeSeating(map, reserved, w, d, 1, kit, rng, false);
				} else {
					placeCredenzaWall(map, reserved, w, d, 1, kit, rng);
				}
				if (groundH >= 4) {
					placeCeilingBotanicalFoliage(map, reserved, w, d, 1 + groundH - 1, kit, rng);
				}
			}
			default -> {
			}
		}

		// Bedroom zone: upstairs when multi-story, else a clean ground corner
		int bedY = upperFloorY > 0 ? upperFloorY : 1;
		boolean detailedPlatformBed = (theme == Theme.MODERN_SLEEK) || (w >= 7 && d >= 7 && rng.nextBoolean());
		placeSimpleBedWithSideTable(map, reserved, w, d, bedY, kit, rng, detailedPlatformBed);

		if (upperFloorY > 0) {
			placeStudyDeskNook(map, reserved, w, d, upperFloorY, kit, theme == Theme.MODERN_SLEEK);
			placeCompactUtilityPair(map, reserved, w, d, 1, kit, rng);
			if (upperH >= 4) {
				placeHangingLantern(map, w / 2, upperFloorY + upperH - 1, d / 2, theme == Theme.MODERN_SLEEK);
			}
		} else {
			placeCompactUtilityPair(map, reserved, w, d, 1, kit, rng);
		}

		// Ground rug (2 out of 3 styles use a central woven rug if center space isn't blocked)
		if (w >= 6 && d >= 6 && rng.nextInt(5) != 0) {
			placeRug(map, reserved, w, d, 1, kit.primaryCarpet(), kit.accentCarpet(), rng.nextBoolean());
		}

		// Ceiling pendant when ground headroom >= 4
		if (groundH >= 4) {
			placeHangingLantern(map, w / 2, 1 + groundH - 1, d / 2, theme == Theme.MODERN_SLEEK);
		}

		// Guarantee prompt-requested essentials exist if plan explicitly named them
		ensurePromptEssentials(map, reserved, w, d, 1, plan, kit);
	}

	private static void placeSimpleBedWithSideTable(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int floorY,
			StyleKit kit,
			Random rng,
			boolean platform) {
		List<BlockCoord> candidates = List.of(
				new BlockCoord(1, floorY, 1),
				new BlockCoord(w - 3, floorY, 1),
				new BlockCoord(1, floorY, d - 2),
				new BlockCoord(w - 4, floorY, 2));
		for (BlockCoord foot : candidates) {
			BlockCoord head = foot.offset(1, 0, 0);
			if (!isFreeFloorCell(foot, w, d, reserved, map) || !isFreeFloorCell(head, w, d, reserved, map)) {
				continue;
			}
			map.put(foot, kit.bed() + "[facing=east,part=foot,occupied=false]");
			map.put(head, kit.bed() + "[facing=east,part=head,occupied=false]");

			// Nightstand beside bed (inspired by Archive 2 interior3 / interior5 / moderninterior2)
			BlockCoord night = foot.offset(-1, 0, 0);
			if (!isInsideInterior(night, w, d)) {
				night = foot.offset(0, 0, foot.z() == 1 ? 1 : -1);
			}
			if (isFreeFloorCell(night, w, d, reserved, map)) {
				map.put(night, platform ? "minecraft:black_concrete" : "minecraft:barrel[facing=up,open=false]");
				String topper = switch (rng.nextInt(3)) {
					case 0 -> "minecraft:lantern[hanging=false,waterlogged=false]";
					case 1 -> kit.pottedPlant();
					default -> "minecraft:amethyst_cluster";
				};
				map.put(night.offset(0, 1, 0), topper);
			}
			if (platform && isFreeFloorCell(head.offset(1, 0, 0), w, d, reserved, map)) {
				BlockCoord rightNight = head.offset(1, 0, 0);
				map.put(rightNight, kit.counterBase());
				map.put(rightNight.offset(0, 1, 0), "minecraft:lantern[hanging=false,waterlogged=false]");
			}
			return;
		}
	}

	private static void placeKitchenetteCounter(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int floorY,
			StyleKit kit,
			boolean modern) {
		int z = 1;
		int startX = w / 2 - 1;
		if (startX < 1 || startX + 2 > w - 2) {
			return;
		}
		BlockCoord left = new BlockCoord(startX, floorY, z);
		BlockCoord mid = new BlockCoord(startX + 1, floorY, z);
		BlockCoord right = new BlockCoord(startX + 2, floorY, z);
		if (!isFreeFloorCell(left, w, d, reserved, map)
				|| !isFreeFloorCell(mid, w, d, reserved, map)
				|| !isFreeFloorCell(right, w, d, reserved, map)) {
			return;
		}
		map.put(left, "minecraft:barrel[facing=up,open=false]");
		map.put(mid, modern ? "minecraft:smoker[facing=south,lit=false]" : "minecraft:furnace[facing=south,lit=false]");
		map.put(right, modern ? "minecraft:cauldron" : "minecraft:crafting_table");
		map.put(left.offset(0, 1, 0), "minecraft:heavy_weighted_pressure_plate");
		map.put(mid.offset(0, 1, 0), modern ? "minecraft:iron_trapdoor[facing=south,half=top,open=false,powered=false,waterlogged=false]"
				: "minecraft:lantern[hanging=false,waterlogged=false]");
	}

	private static void placeHearthOrKitchen(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int floorY,
			StyleKit kit,
			Random rng) {
		if (rng.nextBoolean()) {
			placeKitchenetteCounter(map, reserved, w, d, floorY, kit, false);
			return;
		}
		// Warm corner hearth (inspired by interior2)
		int hx = w - 2;
		int hz = 1;
		BlockCoord pos = new BlockCoord(hx, floorY, hz);
		BlockCoord side = new BlockCoord(hx - 1, floorY, hz);
		if (isFreeFloorCell(pos, w, d, reserved, map) && isFreeFloorCell(side, w, d, reserved, map)) {
			map.put(pos, "minecraft:smoker[facing=south,lit=false]");
			map.put(pos.offset(0, 1, 0), "minecraft:stone_bricks");
			map.put(side, "minecraft:crafting_table");
			map.put(side.offset(0, 1, 0), "minecraft:lantern[hanging=false,waterlogged=false]");
		}
	}

	private static void placeLoungeSeating(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int floorY,
			StyleKit kit,
			Random rng,
			boolean modern) {
		int cx = w / 2;
		int cz = d / 2;
		// Central coffee table + flanking couch (inspired by moderninterior1 & moderninterior3)
		BlockCoord table = new BlockCoord(cx, floorY, cz);
		if (isFreeFloorCell(table, w, d, reserved, map)) {
			map.put(table, (modern ? "minecraft:smooth_quartz_slab" : kit.slab()) + "[type=top,waterlogged=false]");
			String centerpiece = rng.nextBoolean() ? kit.pottedPlant() : "minecraft:white_candle[candles=3,lit=true,waterlogged=false]";
			map.put(table.offset(0, 1, 0), centerpiece);
		}
		// Two-seat sofa on the west or south side of the rug if clear
		for (int dz = -1; dz <= 0; dz++) {
			BlockCoord seat = new BlockCoord(cx - 2, floorY, cz + dz);
			if (isFreeFloorCell(seat, w, d, reserved, map)) {
				map.put(seat, (modern ? "minecraft:quartz_stairs" : kit.stairs())
						+ "[facing=east,half=bottom,shape=straight,waterlogged=false]");
			}
		}
		BlockCoord endTable = new BlockCoord(cx - 2, floorY, cz + 1);
		if (isFreeFloorCell(endTable, w, d, reserved, map)) {
			map.put(endTable, modern ? "minecraft:end_rod[facing=up]" : kit.fence() + "[east=false,north=false,south=false,west=false,waterlogged=false]");
		}
	}

	private static void placeDiningOrReadingTable(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int floorY,
			StyleKit kit,
			Random rng) {
		int tx = Math.max(2, w / 2 - 1);
		int tz = Math.max(2, d / 2);
		BlockCoord t1 = new BlockCoord(tx, floorY, tz);
		BlockCoord t2 = new BlockCoord(tx + 1, floorY, tz);
		if (!isFreeFloorCell(t1, w, d, reserved, map) || !isFreeFloorCell(t2, w, d, reserved, map)) {
			return;
		}
		map.put(t1, kit.slab() + "[type=top,waterlogged=false]");
		map.put(t2, kit.slab() + "[type=top,waterlogged=false]");
		map.put(t1.offset(0, 1, 0), "minecraft:white_candle[candles=3,lit=true,waterlogged=false]");
		map.put(t2.offset(0, 1, 0), kit.pottedPlant());

		BlockCoord chair1 = t1.offset(0, 0, -1);
		if (isFreeFloorCell(chair1, w, d, reserved, map)) {
			map.put(chair1, kit.stairs() + "[facing=south,half=bottom,shape=straight,waterlogged=false]");
		}
		BlockCoord chair2 = t2.offset(0, 0, 1);
		if (isFreeFloorCell(chair2, w, d, reserved, map) && rng.nextBoolean()) {
			map.put(chair2, kit.stairs() + "[facing=north,half=bottom,shape=straight,waterlogged=false]");
		}
	}

	private static void placeStudyDeskNook(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int floorY,
			StyleKit kit,
			boolean modern) {
		BlockCoord deskL = new BlockCoord(1, floorY, d - 2);
		BlockCoord deskR = new BlockCoord(2, floorY, d - 2);
		BlockCoord chair = new BlockCoord(2, floorY, d - 3);
		if (!isFreeFloorCell(deskL, w, d, reserved, map) || !isFreeFloorCell(deskR, w, d, reserved, map)) {
			return;
		}
		String topSlab = (modern ? "minecraft:deepslate_tile_slab" : kit.slab()) + "[type=top,waterlogged=false]";
		map.put(deskL, topSlab);
		map.put(deskR, topSlab);
		map.put(deskL.offset(0, 1, 0), modern ? "minecraft:sea_pickle[pickles=2,waterlogged=false]" : "minecraft:lantern[hanging=false,waterlogged=false]");
		if (isFreeFloorCell(chair, w, d, reserved, map)) {
			map.put(chair, (modern ? "minecraft:quartz_stairs" : kit.stairs())
					+ "[facing=south,half=bottom,shape=straight,waterlogged=false]");
		}
	}

	private static void placeWardrobeAndBooks(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int floorY,
			StyleKit kit,
			Random rng) {
		BlockCoord shelf = new BlockCoord(1, floorY, Math.max(2, d / 2));
		BlockCoord beside = shelf.offset(0, 0, 1);
		if (isFreeFloorCell(shelf, w, d, reserved, map)) {
			map.put(shelf, "minecraft:bookshelf");
			map.put(shelf.offset(0, 1, 0), "minecraft:bookshelf");
			if (isFreeFloorCell(beside, w, d, reserved, map)) {
				map.put(beside, rng.nextBoolean()
						? "minecraft:lectern[facing=east]"
						: "minecraft:jukebox");
			}
		}
	}

	private static void placeCredenzaWall(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int floorY,
			StyleKit kit,
			Random rng) {
		BlockCoord p1 = new BlockCoord(w - 2, floorY, Math.max(2, d / 2 - 1));
		BlockCoord p2 = p1.offset(0, 0, 1);
		if (isFreeFloorCell(p1, w, d, reserved, map) && isFreeFloorCell(p2, w, d, reserved, map)) {
			map.put(p1, kit.slab() + "[type=top,waterlogged=false]");
			map.put(p2, kit.slab() + "[type=top,waterlogged=false]");
			map.put(p1.offset(0, 1, 0), kit.pottedPlant());
			map.put(p2.offset(0, 1, 0), rng.nextBoolean()
					? "minecraft:lantern[hanging=false,waterlogged=false]"
					: "minecraft:decorated_pot");
		}
	}

	private static void placeIndoorPlanterCorners(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int floorY,
			StyleKit kit,
			Random rng) {
		List<BlockCoord> corners = List.of(
				new BlockCoord(1, floorY, 1),
				new BlockCoord(w - 2, floorY, 1),
				new BlockCoord(1, floorY, d - 2));
		int placed = 0;
		for (BlockCoord c : corners) {
			if (placed >= 2) {
				break;
			}
			if (!isFreeFloorCell(c, w, d, reserved, map)) {
				continue;
			}
			map.put(c, "minecraft:moss_block");
			map.put(c.offset(0, 1, 0), rng.nextBoolean() ? "minecraft:flowering_azalea" : kit.leaves());
			placed++;
		}
	}

	private static void placeCeilingBotanicalFoliage(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int ceilingY,
			StyleKit kit,
			Random rng) {
		List<BlockCoord> anchors = List.of(
				new BlockCoord(2, ceilingY, 2),
				new BlockCoord(w - 3, ceilingY, 2),
				new BlockCoord(w / 2, ceilingY, d - 3));
		for (BlockCoord pos : anchors) {
			if (isInsideInterior(pos, w, d) && !reserved.contains(pos) && !map.containsKey(pos)) {
				if (rng.nextInt(3) == 0) {
					map.put(pos, "minecraft:spore_blossom");
				} else {
					map.put(pos, kit.leaves());
					BlockCoord below = pos.offset(0, -1, 0);
					if (below.y() >= 3 && !map.containsKey(below) && rng.nextBoolean()) {
						map.put(below, "minecraft:cave_vines[age=0,berries=true]");
					}
				}
			}
		}
	}

	private static void placeHangingLantern(Map<BlockCoord, String> map, int cx, int ceilingY, int cz, boolean sleek) {
		BlockCoord top = new BlockCoord(cx, ceilingY, cz);
		if (!map.containsKey(top)) {
			map.put(top, sleek ? "minecraft:sea_lantern" : "minecraft:chain[axis=y,waterlogged=false]");
		}
		if (!sleek && ceilingY >= 4) {
			BlockCoord lanternPos = new BlockCoord(cx, ceilingY - 1, cz);
			map.putIfAbsent(lanternPos, "minecraft:lantern[hanging=true,waterlogged=false]");
		}
	}

	private static void placeCompactUtilityPair(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int floorY,
			StyleKit kit,
			Random rng) {
		List<BlockCoord> slots = buildSpacedSlots(w, d);
		int count = 0;
		for (BlockCoord s : slots) {
			BlockCoord p = new BlockCoord(s.x(), floorY, s.z());
			if (!isFreeFloorCell(p, w, d, reserved, map)) {
				continue;
			}
			if (count == 0) {
				map.put(p, "minecraft:chest[facing=south,type=single,waterlogged=false]");
			} else if (count == 1) {
				map.put(p, rng.nextBoolean() ? "minecraft:crafting_table" : "minecraft:barrel[facing=up,open=false]");
			} else {
				break;
			}
			count++;
		}
	}

	private static void placeRug(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int floorY,
			String mainCarpet,
			String borderCarpet,
			boolean bordered) {
		int cx = w / 2;
		int cz = d / 2;
		int rx = w >= 9 ? 2 : 1;
		int rz = d >= 9 ? 1 : 1;
		for (int ox = -rx; ox <= rx; ox++) {
			for (int oz = -rz; oz <= rz; oz++) {
				BlockCoord cp = new BlockCoord(cx + ox, floorY, cz + oz);
				if (!isFreeFloorCell(cp, w, d, reserved, map)) {
					continue;
				}
				boolean edge = Math.abs(ox) == rx || Math.abs(oz) == rz;
				map.put(cp, (bordered && edge) ? borderCarpet : mainCarpet);
			}
		}
	}

	private static void ensurePromptEssentials(
			Map<BlockCoord, String> map,
			Set<BlockCoord> reserved,
			int w,
			int d,
			int floorY,
			BuildPlan plan,
			StyleKit kit) {
		if (plan.interior() == null || plan.interior().isEmpty()) {
			return;
		}
		Set<String> present = new HashSet<>(map.values());
		List<BlockCoord> slots = buildSpacedSlots(w, d);
		int slotCursor = 0;

		for (String item : plan.interior()) {
			String key = item.toLowerCase(Locale.ROOT);
			if (alreadyHasItem(present, key)) {
				continue;
			}
			while (slotCursor < slots.size()) {
				BlockCoord candidate = new BlockCoord(slots.get(slotCursor).x(), floorY, slots.get(slotCursor).z());
				slotCursor++;
				if (!isFreeFloorCell(candidate, w, d, reserved, map)) {
					continue;
				}
				if ("bed".equals(key)) {
					BlockCoord head = candidate.offset(1, 0, 0);
					if (isFreeFloorCell(head, w, d, reserved, map)) {
						map.put(candidate, kit.bed() + "[facing=east,part=foot,occupied=false]");
						map.put(head, kit.bed() + "[facing=east,part=head,occupied=false]");
						present.add(kit.bed());
					}
					break;
				}
				String placed = switch (key) {
					case "crafting_table" -> "minecraft:crafting_table";
					case "furnace" -> "minecraft:furnace[facing=south,lit=false]";
					case "chest" -> "minecraft:chest[facing=south,type=single,waterlogged=false]";
					case "bookshelf" -> "minecraft:bookshelf";
					case "barrel" -> "minecraft:barrel[facing=up,open=false]";
					case "anvil" -> "minecraft:anvil[facing=north]";
					case "lantern" -> "minecraft:lantern[hanging=false,waterlogged=false]";
					default -> null;
				};
				if (placed != null) {
					map.put(candidate, placed);
					present.add(placed);
				}
				break;
			}
		}
	}

	private static boolean alreadyHasItem(Set<String> present, String key) {
		return present.stream().anyMatch(v -> switch (key) {
			case "bed" -> v.contains("_bed");
			case "furnace" -> v.contains("furnace") || v.contains("smoker");
			case "carpet" -> v.contains("carpet");
			case "table" -> v.contains("slab") || v.contains("fence") || v.contains("lectern");
			default -> v.contains(key);
		});
	}

	private static StyleKit buildStyleKit(BuildPlan plan, BiomePalette palette, Theme theme, Random rng) {
		String walls = palette.walls().toLowerCase(Locale.ROOT);
		String wood = walls.contains("cherry") ? "cherry"
				: (walls.contains("spruce") ? "spruce"
				: (walls.contains("dark_oak") ? "dark_oak"
				: (walls.contains("mangrove") ? "mangrove"
				: (walls.contains("birch") ? "birch" : "oak"))));

		String stairs = "minecraft:" + wood + "_stairs";
		String slab = "minecraft:" + wood + "_slab";
		String trapdoor = "minecraft:" + ("birch".equals(wood) || "mangrove".equals(wood) ? "oak" : wood) + "_trapdoor";
		String fence = "minecraft:" + ("birch".equals(wood) || "mangrove".equals(wood) ? "oak" : wood) + "_fence";
		String leaves = switch (wood) {
			case "cherry" -> "minecraft:cherry_leaves";
			case "spruce" -> "minecraft:spruce_leaves";
			default -> rng.nextBoolean() ? "minecraft:flowering_azalea_leaves" : "minecraft:azalea_leaves";
		};
		String potted = switch (wood) {
			case "cherry" -> "minecraft:potted_cherry_sapling";
			case "spruce" -> "minecraft:potted_fern";
			default -> rng.nextBoolean() ? "minecraft:potted_flowering_azalea_bush" : "minecraft:potted_azalea_bush";
		};

		String bed;
		String primaryCarpet;
		String accentCarpet;
		if (theme == Theme.MODERN_SLEEK) {
			bed = switch (rng.nextInt(3)) {
				case 0 -> "minecraft:white_bed";
				case 1 -> "minecraft:black_bed";
				default -> "minecraft:cyan_bed";
			};
			primaryCarpet = rng.nextBoolean() ? "minecraft:light_gray_carpet" : "minecraft:white_carpet";
			accentCarpet = "minecraft:gray_carpet";
		} else if (theme == Theme.BOTANICAL_CONSERVATORY) {
			bed = "cherry".equals(wood) ? "minecraft:pink_bed" : "minecraft:green_bed";
			primaryCarpet = "cherry".equals(wood) ? "minecraft:white_carpet" : "minecraft:moss_carpet";
			accentCarpet = "cherry".equals(wood) ? "minecraft:pink_carpet" : "minecraft:green_carpet";
		} else {
			bed = "cherry".equals(wood) ? "minecraft:pink_bed" : (rng.nextBoolean() ? "minecraft:red_bed" : "minecraft:brown_bed");
			primaryCarpet = rng.nextBoolean() ? "minecraft:moss_carpet" : "minecraft:red_carpet";
			accentCarpet = "minecraft:white_carpet";
		}

		String counterBase = theme == Theme.MODERN_SLEEK ? "minecraft:black_concrete" : "minecraft:barrel[facing=up,open=false]";
		String counterTop = theme == Theme.MODERN_SLEEK ? "minecraft:smooth_quartz_slab" : slab;
		return new StyleKit(stairs, slab, trapdoor, fence, leaves, potted, bed,
				primaryCarpet, accentCarpet, counterBase, counterTop, "minecraft:white_wool");
	}

	private static Set<BlockCoord> buildReservedCells(BuildPlan plan, int w, int d) {
		Set<BlockCoord> reserved = new HashSet<>(Openings.doorClearanceCells(plan));
		List<DoorPlacement> doors = Openings.primaryDoors(plan);
		for (DoorPlacement dp : doors) {
			BlockCoord p = dp.lowerPos();
			for (int ox = -1; ox <= 1; ox++) {
				for (int oz = -1; oz <= 1; oz++) {
					reserved.add(new BlockCoord(p.x() + ox, 1, p.z() + oz));
				}
			}
		}
		if (plan.floors().size() > 1) {
			int totalH = 0;
			for (int i = 0; i < plan.floors().size(); i++) {
				int yBase = 1 + totalH;
				reserved.add(new BlockCoord(w - 2, yBase, d - 2));
				reserved.add(new BlockCoord(w - 3, yBase, d - 2));
				reserved.add(new BlockCoord(w - 2, yBase, d - 3));
				totalH += plan.floors().get(i).height();
			}
		}
		return reserved;
	}

	private static int upperFloorBaseY(BuildPlan plan) {
		return (plan.floors().size() >= 2 && plan.floors().getFirst().height() >= 3)
				? (1 + plan.floors().getFirst().height())
				: -1;
	}

	private static boolean isInsideInterior(BlockCoord c, int w, int d) {
		return c.x() >= 1 && c.x() <= w - 2 && c.z() >= 1 && c.z() <= d - 2;
	}

	private static boolean isFreeFloorCell(
			BlockCoord c,
			int w,
			int d,
			Set<BlockCoord> reserved,
			Map<BlockCoord, String> map) {
		return isInsideInterior(c, w, d) && !reserved.contains(c) && !map.containsKey(c);
	}

	private static List<BlockCoord> buildSpacedSlots(int w, int d) {
		List<BlockCoord> slots = new ArrayList<>();
		slots.add(new BlockCoord(1, 1, 1));
		if (w >= 6) slots.add(new BlockCoord(w - 2, 1, 1));
		if (d >= 6) slots.add(new BlockCoord(1, 1, d - 2));

		for (int x = 3; x <= w - 3; x += 2) {
			slots.add(new BlockCoord(x, 1, 1));
		}
		for (int z = 3; z <= d - 3; z += 2) {
			slots.add(new BlockCoord(1, 1, z));
			slots.add(new BlockCoord(w - 2, 1, z));
		}
		for (int x = 1; x <= w - 2; x++) {
			for (int z = 1; z <= d - 2; z++) {
				BlockCoord p = new BlockCoord(x, 1, z);
				if (!slots.contains(p)) {
					slots.add(p);
				}
			}
		}
		return slots;
	}
}
