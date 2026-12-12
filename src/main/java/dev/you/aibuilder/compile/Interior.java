package dev.you.aibuilder.compile;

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
 * Places allowlisted interior items on the ground floor while preserving doorway and stairwell clearance.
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
		if (plan.floors().size() > 1) {
			reserved.add(new BlockCoord(w - 2, 1, d - 2));
		}

		// Candidate perimeter-hugging interior floor slots (clockwise around interior edge, then center)
		List<BlockCoord> slots = new ArrayList<>();
		for (int x = 1; x <= w - 2; x++) {
			slots.add(new BlockCoord(x, 1, 1));
			if (d - 2 > 1) {
				slots.add(new BlockCoord(x, 1, d - 2));
			}
		}
		for (int z = 2; z <= d - 3; z++) {
			slots.add(new BlockCoord(1, 1, z));
			if (w - 2 > 1) {
				slots.add(new BlockCoord(w - 2, 1, z));
			}
		}
		for (int x = 2; x <= w - 3; x++) {
			for (int z = 2; z <= d - 3; z++) {
				slots.add(new BlockCoord(x, 1, z));
			}
		}

		Map<BlockCoord, String> map = new LinkedHashMap<>();
		int slotIdx = 0;
		for (String rawItem : plan.interior()) {
			String item = rawItem.toLowerCase(Locale.ROOT);
			while (slotIdx < slots.size() && (reserved.contains(slots.get(slotIdx)) || map.containsKey(slots.get(slotIdx)))) {
				slotIdx++;
			}
			if (slotIdx >= slots.size()) {
				break;
			}
			BlockCoord pos = slots.get(slotIdx++);
			switch (item) {
				case "bed" -> {
					// Attempt 2-block bed along X if adjacent slot is free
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
				case "table" -> map.put(pos, "minecraft:oak_fence");
				case "lantern" -> map.put(pos, "minecraft:lantern[hanging=false,waterlogged=false]");
				case "torch" -> map.put(pos, "minecraft:torch");
				case "bookshelf" -> map.put(pos, "minecraft:bookshelf");
				case "barrel" -> map.put(pos, "minecraft:barrel[facing=up,open=false]");
				case "anvil" -> map.put(pos, "minecraft:anvil[facing=north]");
				case "carpet" -> map.put(pos, "minecraft:red_carpet");
				default -> {
				}
			}
		}
		return FoundationGenerator.toSortedList(map);
	}
}
