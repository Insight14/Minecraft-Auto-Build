package dev.you.aibuilder.compile;

import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure roof generators for gable, hip, shed, and flat styles.
 */
public final class RoofGenerators {
	@FunctionalInterface
	public interface RoofGenerator {
		List<Placement> generate(BuildPlan plan, BiomePalette palette);
	}

	private RoofGenerators() {
	}

	public static RoofGenerator get(String style) {
		String key = style == null ? "gable" : style.toLowerCase(Locale.ROOT);
		return switch (key) {
			case "hip" -> RoofGenerators::generateHip;
			case "shed" -> RoofGenerators::generateShed;
			case "flat" -> RoofGenerators::generateFlat;
			case "leaf_cone" -> (plan, pal) -> generateLeafCanopy(plan, pal, "leaf_cone");
			case "leaf_dome" -> (plan, pal) -> generateLeafCanopy(plan, pal, "leaf_dome");
			case "leaf_umbrella" -> (plan, pal) -> generateLeafCanopy(plan, pal, "leaf_umbrella");
			default -> RoofGenerators::generateGable;
		};
	}

	public static List<Placement> generateGable(BuildPlan plan, BiomePalette palette) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		int o = Math.max(0, Math.min(2, plan.roof().overhang()));
		int wallTop = wallTopY(plan);
		String stairBlock = FoundationGenerator.resolveBlock(plan.roof().block(), palette.roof());
		String slabBlock = Palettes.slabForRoofBlock(stairBlock, palette);
		String wallBlock = plan.floors().isEmpty()
				? palette.walls()
				: FoundationGenerator.resolveBlock(plan.floors().getLast().wallBlock(), palette.walls());

		boolean ridgeAlongZ = resolveRidgeAlongZ(w, d, plan.roof().ridgeAxis());
		Map<BlockCoord, String> map = new LinkedHashMap<>();

		if (ridgeAlongZ) {
			int span = w + 2 * o;
			int maxLayer = (span - 1) / 2;
			for (int i = 0; i <= maxLayer; i++) {
				int y = wallTop + i;
				int leftX = -o + i;
				int rightX = w - 1 + o - i;
				if (leftX == rightX) {
					for (int z = -o; z <= d - 1 + o; z++) {
						map.put(new BlockCoord(leftX, y, z), slabSpec(slabBlock, "bottom"));
					}
				} else {
					for (int z = -o; z <= d - 1 + o; z++) {
						map.put(new BlockCoord(leftX, y, z), stairSpec(stairBlock, "east"));
						map.put(new BlockCoord(rightX, y, z), stairSpec(stairBlock, "west"));
					}
					for (int x = leftX + 1; x <= rightX - 1; x++) {
						map.put(new BlockCoord(x, y, 0), wallBlock);
						map.put(new BlockCoord(x, y, d - 1), wallBlock);
					}
				}
			}
		} else {
			int span = d + 2 * o;
			int maxLayer = (span - 1) / 2;
			for (int i = 0; i <= maxLayer; i++) {
				int y = wallTop + i;
				int northZ = -o + i;
				int southZ = d - 1 + o - i;
				if (northZ == southZ) {
					for (int x = -o; x <= w - 1 + o; x++) {
						map.put(new BlockCoord(x, y, northZ), slabSpec(slabBlock, "bottom"));
					}
				} else {
					for (int x = -o; x <= w - 1 + o; x++) {
						map.put(new BlockCoord(x, y, northZ), stairSpec(stairBlock, "south"));
						map.put(new BlockCoord(x, y, southZ), stairSpec(stairBlock, "north"));
					}
					for (int z = northZ + 1; z <= southZ - 1; z++) {
						map.put(new BlockCoord(0, y, z), wallBlock);
						map.put(new BlockCoord(w - 1, y, z), wallBlock);
					}
				}
			}
		}
		return FoundationGenerator.toSortedList(map);
	}

	public static List<Placement> generateHip(BuildPlan plan, BiomePalette palette) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		int o = Math.max(0, Math.min(2, plan.roof().overhang()));
		int wallTop = wallTopY(plan);
		String stairBlock = FoundationGenerator.resolveBlock(plan.roof().block(), palette.roof());
		String slabBlock = Palettes.slabForRoofBlock(stairBlock, palette);
		String wallBlock = plan.floors().isEmpty()
				? palette.walls()
				: FoundationGenerator.resolveBlock(plan.floors().getLast().wallBlock(), palette.walls());

		Map<BlockCoord, String> map = new LinkedHashMap<>();
		int layer = 0;
		while (true) {
			int minX = -o + layer;
			int maxX = w - 1 + o - layer;
			int minZ = -o + layer;
			int maxZ = d - 1 + o - layer;
			if (minX > maxX || minZ > maxZ) {
				break;
			}
			int y = wallTop + layer;
			if (minX == maxX && minZ == maxZ) {
				map.put(new BlockCoord(minX, y, minZ), slabSpec(slabBlock, "bottom"));
				break;
			} else if (minX == maxX) {
				for (int z = minZ; z <= maxZ; z++) {
					map.put(new BlockCoord(minX, y, z), slabSpec(slabBlock, "bottom"));
				}
				break;
			} else if (minZ == maxZ) {
				for (int x = minX; x <= maxX; x++) {
					map.put(new BlockCoord(x, y, minZ), slabSpec(slabBlock, "bottom"));
				}
				break;
			}

			for (int x = minX; x <= maxX; x++) {
				map.put(new BlockCoord(x, y, minZ), stairSpec(stairBlock, "south"));
				map.put(new BlockCoord(x, y, maxZ), stairSpec(stairBlock, "north"));
			}
			for (int z = minZ + 1; z <= maxZ - 1; z++) {
				map.put(new BlockCoord(minX, y, z), stairSpec(stairBlock, "east"));
				map.put(new BlockCoord(maxX, y, z), stairSpec(stairBlock, "west"));
			}
			// Corner blocks use full block or stair so corners meet cleanly without gaps
			map.put(new BlockCoord(minX, y, minZ), slabSpec(slabBlock, "top"));
			map.put(new BlockCoord(maxX, y, minZ), slabSpec(slabBlock, "top"));
			map.put(new BlockCoord(minX, y, maxZ), slabSpec(slabBlock, "top"));
			map.put(new BlockCoord(maxX, y, maxZ), slabSpec(slabBlock, "top"));

			// Inner support ring so the next layer's stairs never float over air
			if (minX + 1 <= maxX - 1 && minZ + 1 <= maxZ - 1) {
				for (int x = minX + 1; x <= maxX - 1; x++) {
					map.put(new BlockCoord(x, y, minZ + 1), wallBlock);
					map.put(new BlockCoord(x, y, maxZ - 1), wallBlock);
				}
				for (int z = minZ + 1; z <= maxZ - 1; z++) {
					map.put(new BlockCoord(minX + 1, y, z), wallBlock);
					map.put(new BlockCoord(maxX - 1, y, z), wallBlock);
				}
			}
			layer++;
		}
		return FoundationGenerator.toSortedList(map);
	}

	public static List<Placement> generateShed(BuildPlan plan, BiomePalette palette) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		int o = Math.max(0, Math.min(2, plan.roof().overhang()));
		int wallTop = wallTopY(plan);
		String stairBlock = FoundationGenerator.resolveBlock(plan.roof().block(), palette.roof());
		String slabBlock = Palettes.slabForRoofBlock(stairBlock, palette);
		String wallBlock = plan.floors().isEmpty()
				? palette.walls()
				: FoundationGenerator.resolveBlock(plan.floors().getLast().wallBlock(), palette.walls());

		boolean slopeAlongX = w <= d;
		Map<BlockCoord, String> map = new LinkedHashMap<>();

		if (slopeAlongX) {
			int steps = w + 2 * o;
			for (int s = 0; s < steps; s++) {
				int x = -o + s;
				int dy = s / 2;
				boolean halfTop = (s % 2) == 1;
				int y = wallTop + dy;
				String spec = halfTop ? slabSpec(slabBlock, "top") : slabSpec(slabBlock, "bottom");
				for (int z = -o; z <= d - 1 + o; z++) {
					map.put(new BlockCoord(x, y, z), spec);
				}
				// Fill side wall triangles and high back wall where inside footprint
				if (x >= 0 && x <= w - 1) {
					for (int wy = wallTop; wy < y; wy++) {
						map.put(new BlockCoord(x, wy, 0), wallBlock);
						map.put(new BlockCoord(x, wy, d - 1), wallBlock);
						if (x == w - 1) {
							for (int z = 1; z < d - 1; z++) {
								map.put(new BlockCoord(x, wy, z), wallBlock);
							}
						}
					}
				}
			}
		} else {
			int steps = d + 2 * o;
			for (int s = 0; s < steps; s++) {
				int z = -o + s;
				int dy = s / 2;
				boolean halfTop = (s % 2) == 1;
				int y = wallTop + dy;
				String spec = halfTop ? slabSpec(slabBlock, "top") : slabSpec(slabBlock, "bottom");
				for (int x = -o; x <= w - 1 + o; x++) {
					map.put(new BlockCoord(x, y, z), spec);
				}
				if (z >= 0 && z <= d - 1) {
					for (int wy = wallTop; wy < y; wy++) {
						map.put(new BlockCoord(0, wy, z), wallBlock);
						map.put(new BlockCoord(w - 1, wy, z), wallBlock);
						if (z == d - 1) {
							for (int x = 1; x < w - 1; x++) {
								map.put(new BlockCoord(x, wy, z), wallBlock);
							}
						}
					}
				}
			}
		}
		return FoundationGenerator.toSortedList(map);
	}

	public static List<Placement> generateFlat(BuildPlan plan, BiomePalette palette) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		int o = Math.max(0, Math.min(2, plan.roof().overhang()));
		int wallTop = wallTopY(plan);
		String slabBlock = Palettes.slabForRoofBlock(plan.roof().block(), palette);
		String wallBlock = plan.floors().isEmpty()
				? palette.walls()
				: FoundationGenerator.resolveBlock(plan.floors().getLast().wallBlock(), palette.walls());
		String cornerBlock = plan.floors().isEmpty()
				? palette.corners()
				: FoundationGenerator.resolveBlock(plan.floors().getLast().cornerBlock(), palette.corners());

		Map<BlockCoord, String> map = new LinkedHashMap<>();
		for (int x = -o; x <= w - 1 + o; x++) {
			for (int z = -o; z <= d - 1 + o; z++) {
				boolean insideFootprint = x >= 0 && x < w && z >= 0 && z < d;
				map.put(new BlockCoord(x, wallTop, z), insideFootprint ? wallBlock : slabSpec(slabBlock, "top"));
			}
		}
		// Parapet around footprint perimeter at wallTop + 1
		for (int x = 0; x < w; x++) {
			for (int z = 0; z < d; z++) {
				boolean onX = x == 0 || x == w - 1;
				boolean onZ = z == 0 || z == d - 1;
				if (!onX && !onZ) {
					continue;
				}
				boolean corner = onX && onZ;
				map.put(new BlockCoord(x, wallTop + 1, z), corner ? cornerBlock : slabSpec(slabBlock, "bottom"));
			}
		}
		return FoundationGenerator.toSortedList(map);
	}

	public static List<Placement> generateLeafCanopy(BuildPlan plan, BiomePalette palette, String canopyStyle) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		int wallTop = wallTopY(plan);
		String rawRoof = plan.roof().block();
		String leafBlock = (rawRoof != null && rawRoof.contains("leaves"))
				? FoundationGenerator.resolveBlock(rawRoof, "minecraft:azalea_leaves")
				: pickLeafForPalette(palette);
		Map<BlockCoord, String> map = new LinkedHashMap<>();
		double cx = (w - 1) / 2.0;
		double cz = (d - 1) / 2.0;
		double rx = w / 2.0 + ("leaf_umbrella".equals(canopyStyle) ? 3.0 : 1.5);
		double rz = d / 2.0 + ("leaf_umbrella".equals(canopyStyle) ? 3.0 : 1.5);
		int height = "leaf_cone".equals(canopyStyle)
				? Math.max(4, Math.min(w, d) / 2 + 2)
				: ("leaf_umbrella".equals(canopyStyle) ? 4 : Math.max(4, Math.min(w, d) / 2 + 1));
		int baseY = "leaf_umbrella".equals(canopyStyle) ? wallTop + 2 : wallTop;

		for (int dy = 0; dy <= height; dy++) {
			double t = (double) dy / height;
			double shrink = "leaf_cone".equals(canopyStyle)
					? (1.0 - t * 0.92)
					: Math.sqrt(Math.max(0.0, 1.0 - t * t));
			double layerRx = Math.max(1.0, rx * shrink);
			double layerRz = Math.max(1.0, rz * shrink);
			int minX = (int) Math.floor(cx - layerRx);
			int maxX = (int) Math.ceil(cx + layerRx);
			int minZ = (int) Math.floor(cz - layerRz);
			int maxZ = (int) Math.ceil(cz + layerRz);
			for (int x = minX; x <= maxX; x++) {
				for (int z = minZ; z <= maxZ; z++) {
					double nx = (x - cx) / layerRx;
					double nz = (z - cz) / layerRz;
					double distSq = nx * nx + nz * nz;
					if (distSq <= 1.05) {
						boolean hollow = dy == 0 && x >= 1 && x <= w - 2 && z >= 1 && z <= d - 2;
						if (!hollow) {
							String spec = leafSpec(leafBlock, x, baseY + dy, z);
							map.put(new BlockCoord(x, baseY + dy, z), spec);
							if (dy == 0 && distSq > 0.72 && ((Math.abs(x * 7 + z * 13) % 5) == 0)) {
								map.put(new BlockCoord(x, baseY - 1, z), spec);
							}
						}
					}
				}
			}
		}
		return FoundationGenerator.toSortedList(map);
	}

	public static String leafSpec(String baseLeafBlock, int x, int y, int z) {
		String leaf = FoundationGenerator.resolveBlock(baseLeafBlock, "minecraft:azalea_leaves");
		if (leaf.endsWith("azalea_leaves") && Math.abs((x * 17 + y * 31 + z * 11)) % 5 == 0) {
			leaf = "minecraft:flowering_azalea_leaves";
		}
		return leaf + "[distance=7,persistent=true,waterlogged=false]";
	}

	private static String pickLeafForPalette(BiomePalette palette) {
		for (String ex : palette.extras()) {
			if (ex.endsWith("_leaves")) {
				return ex;
			}
		}
		return "minecraft:oak_leaves";
	}

	static boolean resolveRidgeAlongZ(int w, int d, String ridgeAxis) {
		String axis = ridgeAxis == null ? "auto" : ridgeAxis.toLowerCase(Locale.ROOT);
		if ("z".equals(axis)) return true;
		if ("x".equals(axis)) return false;
		return d >= w;
	}

	static int wallTopY(BuildPlan plan) {
		int h = 0;
		for (int i = 0; i < plan.floors().size(); i++) {
			h += plan.floors().get(i).height();
		}
		return 1 + h;
	}

	private static String stairSpec(String blockId, String facing) {
		return blockId + "[facing=" + facing + ",half=bottom,shape=straight,waterlogged=false]";
	}

	private static String slabSpec(String slabId, String type) {
		return slabId + "[type=" + type + ",waterlogged=false]";
	}
}
