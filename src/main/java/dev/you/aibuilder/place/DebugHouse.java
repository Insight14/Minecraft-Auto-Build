package dev.you.aibuilder.place;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hardcoded 7x7 cottage used by Milestone 1 (/ai test) before the DSL compiler exists.
 * Emits placements sorted bottom-up so supporting blocks exist before dependent blocks.
 */
public final class DebugHouse {
	public static final int WIDTH = 7;
	public static final int DEPTH = 7;

	private static final String AIR = "minecraft:air";
	private static final String COBBLESTONE = "minecraft:cobblestone";
	private static final String OAK_PLANKS = "minecraft:oak_planks";
	private static final String STRIPPED_OAK_LOG = "minecraft:stripped_oak_log";
	private static final String GLASS = "minecraft:glass";
	private static final String DOOR_LOWER = "minecraft:oak_door[facing=south,half=lower,hinge=left,open=false,powered=false]";
	private static final String DOOR_UPPER = "minecraft:oak_door[facing=south,half=upper,hinge=left,open=false,powered=false]";
	private static final String STAIR_EAST = "minecraft:spruce_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]";
	private static final String STAIR_WEST = "minecraft:spruce_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]";
	private static final String RIDGE_SLAB = "minecraft:spruce_slab[type=bottom,waterlogged=false]";
	private static final String CRAFTING_TABLE = "minecraft:crafting_table";
	private static final String FURNACE = "minecraft:furnace[facing=south,lit=false]";
	private static final String CHEST = "minecraft:chest[facing=south,type=single,waterlogged=false]";
	private static final String TORCH = "minecraft:torch";

	private DebugHouse() {
	}

	public static List<Placement> generate(BlockCoord origin) {
		Map<BlockCoord, String> blocks = new LinkedHashMap<>();

		// 1. Foundation & floor (y = 0)
		for (int x = 0; x < WIDTH; x++) {
			for (int z = 0; z < DEPTH; z++) {
				put(blocks, origin, x, 0, z, COBBLESTONE);
			}
		}

		// 2. Clear interior air (y = 1..7 inside walls, plus doorway step at z = -1)
		for (int y = 1; y <= 7; y++) {
			for (int x = 1; x < WIDTH - 1; x++) {
				for (int z = 1; z < DEPTH - 1; z++) {
					put(blocks, origin, x, y, z, AIR);
				}
			}
		}
		put(blocks, origin, 3, 1, -1, AIR);
		put(blocks, origin, 3, 2, -1, AIR);

		// 3. Perimeter walls & corners (y = 1..3)
		for (int y = 1; y <= 3; y++) {
			for (int x = 0; x < WIDTH; x++) {
				for (int z = 0; z < DEPTH; z++) {
					boolean onXEdge = x == 0 || x == WIDTH - 1;
					boolean onZEdge = z == 0 || z == DEPTH - 1;
					if (!onXEdge && !onZEdge) {
						continue;
					}
					boolean isCorner = onXEdge && onZEdge;
					put(blocks, origin, x, y, z, isCorner ? STRIPPED_OAK_LOG : OAK_PLANKS);
				}
			}
		}

		// 4. Door (south-facing entry at z = 0, x = 3) & glass windows (y = 2)
		put(blocks, origin, 3, 1, 0, DOOR_LOWER);
		put(blocks, origin, 3, 2, 0, DOOR_UPPER);
		put(blocks, origin, 1, 2, 0, GLASS);
		put(blocks, origin, 5, 2, 0, GLASS);
		put(blocks, origin, 2, 2, 6, GLASS);
		put(blocks, origin, 4, 2, 6, GLASS);
		put(blocks, origin, 0, 2, 3, GLASS);
		put(blocks, origin, 6, 2, 3, GLASS);

		// 5. Gable roof along Z axis (overhang = 1, span = 9, y = 4..8)
		int wallTop = 4;
		int overhang = 1;
		int span = WIDTH + 2 * overhang; // 9
		int layers = (span - 1) / 2; // 4 sloped layers + 1 ridge layer
		for (int i = 0; i < layers; i++) {
			int y = wallTop + i;
			int leftX = -overhang + i;
			int rightX = WIDTH - 1 + overhang - i;
			for (int z = -overhang; z <= DEPTH - 1 + overhang; z++) {
				put(blocks, origin, leftX, y, z, STAIR_EAST);
				put(blocks, origin, rightX, y, z, STAIR_WEST);
			}
			// Gable end triangles at z = 0 and z = DEPTH - 1
			for (int x = leftX + 1; x <= rightX - 1; x++) {
				put(blocks, origin, x, y, 0, OAK_PLANKS);
				put(blocks, origin, x, y, DEPTH - 1, OAK_PLANKS);
			}
		}
		int ridgeY = wallTop + layers;
		int ridgeX = (WIDTH - 1) / 2;
		for (int z = -overhang; z <= DEPTH - 1 + overhang; z++) {
			put(blocks, origin, ridgeX, ridgeY, z, RIDGE_SLAB);
		}

		// 6. Simple interior fixtures on floor (y = 1)
		put(blocks, origin, 1, 1, 5, CRAFTING_TABLE);
		put(blocks, origin, 2, 1, 5, FURNACE);
		put(blocks, origin, 4, 1, 5, CHEST);
		put(blocks, origin, 5, 1, 5, TORCH);
		put(blocks, origin, 1, 1, 1, TORCH);

		List<Placement> result = new ArrayList<>(blocks.size());
		for (Map.Entry<BlockCoord, String> entry : blocks.entrySet()) {
			result.add(new Placement(entry.getKey(), entry.getValue()));
		}
		result.sort(Comparator.comparingInt((Placement p) -> p.pos().y())
				.thenComparingInt(p -> p.pos().z())
				.thenComparingInt(p -> p.pos().x()));
		return List.copyOf(result);
	}

	private static void put(Map<BlockCoord, String> blocks, BlockCoord origin, int dx, int dy, int dz, String stateSpec) {
		blocks.put(origin.offset(dx, dy, dz), stateSpec);
	}
}
