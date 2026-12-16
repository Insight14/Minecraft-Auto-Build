package dev.you.aibuilder.compile;

import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.DetailSpec;
import dev.you.aibuilder.plan.Floor;
import dev.you.aibuilder.plan.Opening;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Adds pro-builder facade depth, timber cross-beams, window shutters/planters, weathered stone
 * texture mixes, brick/campfire chimneys, hanging lanterns, and modern pools.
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

		Map<BlockCoord, String> map = new LinkedHashMap<>();
		Random rng = new Random(designSeed == 0L ? 42L : designSeed);
		String frameLog = palette.corners();
		String slab = Palettes.slabForRoofBlock(plan.roof().block(), palette);
		String trapdoor = trapdoorForPalette(palette);

		// 1. Proud Timber Frame Bands & Lanterns (for houses & cabins)
		if (detail.proudFrame() && !modern) {
			int yBand = 1;
			for (int i = 0; i < plan.floors().size(); i++) {
				Floor f = plan.floors().get(i);
				int beamY = yBand + f.height() - 1;
				for (int x = -1; x <= w; x++) {
					map.put(new BlockCoord(x, beamY, -1), frameLog);
					map.put(new BlockCoord(x, beamY, d), frameLog);
				}
				for (int z = 0; z < d; z++) {
					map.put(new BlockCoord(-1, beamY, z), frameLog);
					map.put(new BlockCoord(w, beamY, z), frameLog);
				}
				yBand += f.height();
			}
			// Corner hanging lanterns under upper overhang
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

		// 3. Flower Boxes & Window Planter Trim on non-door walls
		if ((detail.flowerBoxes() || detail.windowShutters()) && !modern) {
			for (Opening o : plan.openings()) {
				if (!"window".equalsIgnoreCase(o.type()) || o.count() <= 0) {
					continue;
				}
				String wall = o.wall().toLowerCase(Locale.ROOT);
				int len = ("north".equals(wall) || "south".equals(wall)) ? w : d;
				int slot = len / 2;
				BlockCoord outside = switch (wall) {
					case "north" -> new BlockCoord(slot, 1, -1);
					case "south" -> new BlockCoord(slot, 1, d);
					case "west" -> new BlockCoord(-1, 1, slot);
					default -> new BlockCoord(w, 1, slot);
				};
				if (detail.flowerBoxes()) {
					map.put(new BlockCoord(outside.x(), 0, outside.z()), frameLog);
					map.put(outside, "minecraft:flowering_azalea");
				}
				if (detail.windowShutters()) {
					map.put(outside.offset(0, 1, 0), trapdoor + "[facing=" + wall + ",half=bottom,open=true,powered=false,waterlogged=false]");
				}
			}
		}

		// 4. Brick/Stone Chimney with Campfire Smoke
		if (detail.chimney() && !modern) {
			int cx = -1;
			int cz = Math.max(1, d / 2);
			for (int y = 0; y <= wallTop + 3; y++) {
				String block = (y <= 2) ? "minecraft:bricks" : "minecraft:stone_bricks";
				map.put(new BlockCoord(cx, y, cz), block);
			}
			map.put(new BlockCoord(cx, wallTop + 4, cz), "minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]");
			map.put(new BlockCoord(cx, wallTop + 5, cz), "minecraft:brick_slab[type=top,waterlogged=false]");
		}

		// 5. Modern Recessed Swimming Pool + Quartz Coping Deck
		if (detail.pool() || (modern && w >= 7 && designSeed % 3L != 0L)) {
			int poolW = Math.min(7, Math.max(4, w - 2));
			int poolD = 4;
			int px0 = 1;
			int pz0 = d + 1;
			for (int x = px0 - 1; x <= px0 + poolW; x++) {
				for (int z = pz0 - 1; z <= pz0 + poolD; z++) {
					boolean rim = x == px0 - 1 || x == px0 + poolW || z == pz0 - 1 || z == pz0 + poolD;
					map.put(new BlockCoord(x, -1, z), "minecraft:smooth_quartz");
					map.put(new BlockCoord(x, 0, z), rim ? "minecraft:smooth_quartz" : "minecraft:water[level=0]");
					if (rim && (x == px0 - 1 || x == px0 + poolW) && z == pz0 + poolD / 2) {
						map.put(new BlockCoord(x, 1, z), "minecraft:lantern[hanging=false,waterlogged=false]");
					}
				}
			}
		}

		return FoundationGenerator.toSortedList(map);
	}

	private static String trapdoorForPalette(BiomePalette palette) {
		String w = palette.walls() == null ? "" : palette.walls();
		if (w.contains("spruce")) return "minecraft:spruce_trapdoor";
		if (w.contains("cherry")) return "minecraft:cherry_trapdoor";
		if (w.contains("dark_oak")) return "minecraft:dark_oak_trapdoor";
		return "minecraft:oak_trapdoor";
	}
}
