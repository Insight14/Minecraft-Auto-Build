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
import java.util.Set;

/**
 * Distributes allowlisted interior furniture cleanly into zoned wall/corner/center spots
 * across ground and upper floors while keeping doorways and ladders clear.
 */
public final class Interior {
	private Interior() {
	}

	public static List<Placement> generate(BuildPlan plan, BiomePalette palette) {
		if (plan.interior() == null || plan.interior().isEmpty()) {
			return List.of();
		}
		int w = plan.footprint().width();
		int d = plan.footprint().depth();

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
			reserved.add(new BlockCoord(w - 2, 1, d - 2));
		}

		// Build well-spaced candidate perimeter/corner/center anchor points instead of packing sequentially
		List<BlockCoord> spacedSlots = buildSpacedSlots(w, d);
		Map<BlockCoord, String> map = new LinkedHashMap<>();

		int upperFloorY = (plan.floors().size() >= 2 && plan.floors().getFirst().height() >= 3)
				? (1 + plan.floors().getFirst().height())
				: -1;

		int slotIdx = 0;
		for (int idx = 0; idx < plan.interior().size(); idx++) {
			String item = plan.interior().get(idx).toLowerCase(Locale.ROOT);

			// Place center carpet & table directly in the middle of the room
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

			// Put upstairs items in multi-story builds for natural bedroom/study separation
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

	private static List<BlockCoord> buildSpacedSlots(int w, int d) {
		List<BlockCoord> slots = new ArrayList<>();
		// 1. Quiet corner anchors first (north-west, north-east, south-west)
		slots.add(new BlockCoord(1, 1, 1));
		if (w >= 6) slots.add(new BlockCoord(w - 2, 1, 1));
		if (d >= 6) slots.add(new BlockCoord(1, 1, d - 2));

		// 2. Spaced along north & side walls (step=2 so functional clusters breathe cleanly)
		for (int x = 3; x <= w - 3; x += 2) {
			slots.add(new BlockCoord(x, 1, 1));
		}
		for (int z = 3; z <= d - 3; z += 2) {
			slots.add(new BlockCoord(1, 1, z));
			slots.add(new BlockCoord(w - 2, 1, z));
		}
		// 3. Remaining fallback interior cells if crowded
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
