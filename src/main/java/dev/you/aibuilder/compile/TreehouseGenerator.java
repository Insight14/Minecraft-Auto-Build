package dev.you.aibuilder.compile;

import dev.you.aibuilder.compile.Palettes.BiomePalette;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.BranchPod;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.TreeSpec;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Compiles organic sculpted treehouses with flared roots, climbable stem ladders or
 * wraparound spiral staircases, diagonal branches, multi-pod rooms, hanging chain
 * platforms, bridges, leaf canopy roofs, and hanging lanterns.
 */
public final class TreehouseGenerator {
	private record WoodSet(
			String log,
			String strippedLog,
			String planks,
			String stairs,
			String slab,
			String fence,
			String trapdoor,
			String door,
			String leaves) {
	}

	private TreehouseGenerator() {
	}

	public static List<Step> generate(BuildPlan plan, BiomePalette palette, long designSeed) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		TreeSpec spec = normalizeTreeSpec(plan, palette, designSeed);
		WoodSet wood = resolveWoodSet(spec.woodType(), spec.leafBlock());

		int cx = w / 2;
		int cz = d / 2;
		int deckY = Math.max(5, spec.trunkHeight() - 3);
		int deckH = plan.floors().isEmpty() ? 4 : Math.max(3, Math.min(5, plan.floors().getFirst().height()));

		Map<BlockCoord, String> trunkMap = new LinkedHashMap<>();
		Map<BlockCoord, String> branchPodsMap = new LinkedHashMap<>();
		Map<BlockCoord, String> canopyMap = new LinkedHashMap<>();

		// 1. Tapered root buttresses + sculpted trunk + base doorway/ladder OR exterior spiral stairs
		buildRootsAndTrunk(trunkMap, cx, cz, spec.trunkRadius(), spec.trunkHeight(), spec.stairStyle(), wood, palette);
		if ("spiral_outside".equalsIgnoreCase(spec.stairStyle()) || "both".equalsIgnoreCase(spec.stairStyle())) {
			buildSpiralStaircase(trunkMap, cx, cz, spec.trunkRadius(), deckY, wood);
		}

		// 2. Main elevated treetop room/platform perched around the upper trunk
		boolean mainOctagonal = "leaf_cone".equalsIgnoreCase(spec.canopyStyle())
				|| "leaf_dome".equalsIgnoreCase(spec.canopyStyle())
				|| (designSeed % 2L == 0L);
		int mainW = Math.max(7, w);
		int mainD = Math.max(7, d);
		int mainOriginX = cx - mainW / 2;
		int mainOriginZ = cz - mainD / 2;
		boolean mainGlass = !"leaf_umbrella".equalsIgnoreCase(spec.canopyStyle());
		buildElevatedPod(
				branchPodsMap,
				mainOriginX,
				deckY,
				mainOriginZ,
				mainW,
				mainD,
				deckH,
				mainOctagonal ? "octagonal" : "rect",
				mainGlass,
				wood,
				true,
				true,
				designSeed,
				plan.interior());

		// Carve access hole inside main deck around trunk/ladder or spiral landing
		if (!"spiral_outside".equalsIgnoreCase(spec.stairStyle())) {
			branchPodsMap.put(new BlockCoord(cx, deckY, cz - 1), "minecraft:ladder[facing=north,waterlogged=false]");
			branchPodsMap.put(new BlockCoord(cx, deckY - 1, cz - 1), "minecraft:ladder[facing=north,waterlogged=false]");
			branchPodsMap.put(new BlockCoord(cx, deckY + 1, cz - 1), "minecraft:air");
		}

		// 3. Diagonal branches + auxiliary elevated branch pods & hanging baskets
		int canopyCrownBaseY = deckY + deckH + 1;
		if ("leaf_umbrella".equalsIgnoreCase(spec.canopyStyle())) {
			// Add a crisp timber cross-gable / loft roof below the soaring umbrella canopy (treehouse3)
			addTimberCabinRoof(branchPodsMap, mainOriginX, deckY + deckH + 1, mainOriginZ, mainW, mainD, wood);
			canopyCrownBaseY = deckY + deckH + 5;
		} else if ("multi_canopy".equalsIgnoreCase(spec.canopyStyle())) {
			addTimberCabinRoof(branchPodsMap, mainOriginX, deckY + deckH + 1, mainOriginZ, mainW, mainD, wood);
			canopyCrownBaseY = deckY + deckH + 5;
		}

		if (spec.pods() != null) {
			for (BranchPod pod : spec.pods()) {
				int podOx = cx + pod.dx() - pod.width() / 2;
				int podOz = cz + pod.dz() - pod.depth() / 2;
				int podOy = Math.max(4, deckY + pod.dy());
				int targetCenterX = podOx + pod.width() / 2;
				int targetCenterZ = podOz + pod.depth() / 2;

				if (pod.hangingBasket()) {
					// Diagonal high oak branch with chains dropping down to a fenced chest balcony (treehouse2)
					int tipY = podOy + 5;
					int branchEndX = cx + (int) Math.round(pod.dx() * 1.15);
					int branchEndZ = cz + (int) Math.round(pod.dz() * 1.15);
					buildDiagonalBranch(branchPodsMap, cx, podOy + 1, cz, branchEndX, tipY, branchEndZ, wood.log());
					buildHangingBasket(branchPodsMap, targetCenterX, podOy, targetCenterZ, Math.min(5, pod.width()), tipY, wood);
				} else {
					// Diagonal log limb from trunk to pod floor + elevated branch pod + fenced walkway/bridge
					buildDiagonalBranch(branchPodsMap, cx, Math.max(2, podOy - 3), cz, targetCenterX, podOy - 1, targetCenterZ, wood.log());
					buildElevatedPod(
							branchPodsMap,
							podOx,
							podOy,
							podOz,
							pod.width(),
							pod.depth(),
							pod.height(),
							pod.shape(),
							pod.glassWalls(),
							wood,
							false,
							false,
							designSeed,
							List.of("chest", "lantern", "crafting_table"));
					buildFencedBridge(branchPodsMap, cx, deckY, cz, targetCenterX, podOy, targetCenterZ, wood);

					if ("canopy".equalsIgnoreCase(pod.roofStyle()) || "multi_canopy".equalsIgnoreCase(spec.canopyStyle())) {
						int pTop = podOy + pod.height() + 1;
						buildOrganicLeafDome(canopyMap, targetCenterX, pTop, targetCenterZ,
								pod.width() / 2.0 + 1.5, 4, pod.depth() / 2.0 + 1.5,
								wood.leaves(), spec.droopingVines(), false, false);
					} else if ("pagoda".equalsIgnoreCase(pod.roofStyle())) {
						addPagodaEaveRoof(branchPodsMap, podOx, podOy + pod.height() + 1, podOz, pod.width(), pod.depth(), wood);
					} else if ("gable".equalsIgnoreCase(pod.roofStyle())) {
						addTimberCabinRoof(branchPodsMap, podOx, podOy + pod.height() + 1, podOz, pod.width(), pod.depth(), wood);
					} else {
						for (int lx = 0; lx < pod.width(); lx++) {
							for (int lz = 0; lz < pod.depth(); lz++) {
								if (!"octagonal".equalsIgnoreCase(pod.shape()) || !isOctagonCorner(lx, lz, pod.width(), pod.depth())) {
									branchPodsMap.put(
											new BlockCoord(podOx + lx, podOy + pod.height() + 1, podOz + lz),
											wood.slab() + "[type=bottom,waterlogged=false]");
								}
							}
						}
					}
				}
			}
		}

		// 4. Main crown boughs + lush organic leaf roof canopy + hanging chains/lanterns
		buildUpperCrownAndCanopy(
				canopyMap,
				trunkMap,
				cx,
				canopyCrownBaseY,
				cz,
				mainW,
				mainD,
				spec,
				wood,
				plan.details() != null && plan.details().skylight());

		// 5. Ceiling foliage, glowing cave vines, spore blossoms & hanging lanterns inside the main treetop pod
		addInteriorCanopyFoliage(canopyMap, mainOriginX, deckY, mainOriginZ, mainW, mainD, deckH, mainOctagonal, wood, designSeed);

		List<Step> steps = new ArrayList<>();
		if (!trunkMap.isEmpty()) {
			steps.add(new Step("Treehouse trunk & stairs", FoundationGenerator.toSortedList(trunkMap)));
		}
		if (!branchPodsMap.isEmpty()) {
			steps.add(new Step("Branch rooms & bridges", FoundationGenerator.toSortedList(branchPodsMap)));
		}
		if (!canopyMap.isEmpty()) {
			steps.add(new Step("Leaf canopy & lanterns", FoundationGenerator.toSortedList(canopyMap)));
		}
		return steps;
	}

	private static void buildRootsAndTrunk(
			Map<BlockCoord, String> map,
			int cx,
			int cz,
			int radius,
			int height,
			String stairStyle,
			WoodSet wood,
			BiomePalette palette) {
		boolean ladderInside = "ladder_inside".equalsIgnoreCase(stairStyle) || "both".equalsIgnoreCase(stairStyle);
		int effectiveRadius = ladderInside ? Math.max(1, radius) : radius;

		// Tapered organic flared roots in 4 cardinal + 4 diagonal directions
		int[][] rootDirs = {
				{ 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 },
				{ 1, 1 }, { 1, -1 }, { -1, 1 }, { -1, -1 }
		};
		for (int i = 0; i < rootDirs.length; i++) {
			int dx = rootDirs[i][0];
			int dz = rootDirs[i][1];
			boolean diag = dx != 0 && dz != 0;
			int len = effectiveRadius + (diag ? 2 : 3);
			for (int r = effectiveRadius; r <= len; r++) {
				int rx = cx + dx * r;
				int rz = cz + dz * r;
				int rootTop = Math.max(0, 3 - (r - effectiveRadius));
				for (int y = 0; y <= rootTop; y++) {
					map.put(new BlockCoord(rx, y, rz), wood.log());
				}
			}
		}

		// Main sculpted vertical trunk with corner chamfers when radius >= 2
		for (int y = 0; y <= height; y++) {
			for (int dx = -effectiveRadius; dx <= effectiveRadius; dx++) {
				for (int dz = -effectiveRadius; dz <= effectiveRadius; dz++) {
					boolean outerCorner = Math.abs(dx) == effectiveRadius && Math.abs(dz) == effectiveRadius;
					if (effectiveRadius >= 2 && outerCorner && (y > 2 || y % 2 == 0)) {
						continue;
					}
					boolean hollowCenter = ladderInside && dx == 0 && dz == 0 && y >= 1 && y < height;
					if (hollowCenter) {
						map.put(new BlockCoord(cx + dx, y, cz + dz), "minecraft:air");
					} else {
						String block = (Math.abs(dx) + Math.abs(dz) == effectiveRadius * 2) ? wood.strippedLog() : wood.log();
						map.put(new BlockCoord(cx + dx, y, cz + dz), block);
					}
				}
			}
		}

		// Stone/cobble arched entrance + climbable central stem ladder up inside the trunk
		if (ladderInside) {
			String archBlock = FoundationGenerator.resolveBlock(palette.foundation(), "minecraft:stone_bricks");
			for (int y = 1; y <= 3; y++) {
				map.put(new BlockCoord(cx - 1, y, cz + effectiveRadius + 1), archBlock);
				map.put(new BlockCoord(cx + 1, y, cz + effectiveRadius + 1), archBlock);
			}
			map.put(new BlockCoord(cx, 3, cz + effectiveRadius + 1), archBlock);
			map.put(new BlockCoord(cx, 1, cz + effectiveRadius), "minecraft:air");
			map.put(new BlockCoord(cx, 2, cz + effectiveRadius), "minecraft:air");
			map.put(new BlockCoord(cx, 1, cz + effectiveRadius + 1),
					wood.door() + "[facing=south,half=lower,hinge=left,open=false,powered=false]");
			map.put(new BlockCoord(cx, 2, cz + effectiveRadius + 1),
					wood.door() + "[facing=south,half=upper,hinge=left,open=false,powered=false]");
			map.put(new BlockCoord(cx, 1, cz + effectiveRadius + 2), "minecraft:air");
			map.put(new BlockCoord(cx, 2, cz + effectiveRadius + 2), "minecraft:air");
			map.put(new BlockCoord(cx, 3, cz + effectiveRadius + 2), "minecraft:lantern[hanging=true,waterlogged=false]");

			for (int y = 1; y <= height; y++) {
				// Solid backing on north side of central shaft so ladders attach securely
				map.put(new BlockCoord(cx, y, cz - 1), wood.strippedLog());
				map.put(new BlockCoord(cx, y, cz), "minecraft:ladder[facing=south,waterlogged=false]");
			}
		}
	}

	private static void buildSpiralStaircase(
			Map<BlockCoord, String> map,
			int cx,
			int cz,
			int radius,
			int targetDeckY,
			WoodSet wood) {
		int ring = radius + 1;
		// Perimeter ring steps clockwise around trunk: South (+Z), West (-X), North (-Z), East (+X)
		List<int[]> loop = new ArrayList<>();
		for (int dx = -ring; dx <= ring; dx++) loop.add(new int[] { dx, ring, 0 });   // walk west
		for (int dz = ring - 1; dz >= -ring; dz--) loop.add(new int[] { -ring, dz, 1 }); // walk north
		for (int dx = -ring + 1; dx <= ring; dx++) loop.add(new int[] { dx, -ring, 2 }); // walk east
		for (int dz = -ring + 1; dz < ring; dz++) loop.add(new int[] { ring, dz, 3 });  // walk south

		int stepIdx = 0;
		for (int y = 1; y <= targetDeckY; y++) {
			for (int sub = 0; sub < 2; sub++) {
				int[] cell = loop.get(stepIdx % loop.size());
				int[] outerCell = loop.get(stepIdx % loop.size());
				int sx = cx + cell[0];
				int sz = cz + cell[1];
				String dir = switch (cell[2]) {
					case 0 -> "west";
					case 1 -> "north";
					case 2 -> "east";
					default -> "south";
				};
				if (sub == 0) {
					map.put(new BlockCoord(sx, y, sz), wood.slab() + "[type=bottom,waterlogged=false]");
				} else {
					map.put(new BlockCoord(sx, y, sz), wood.stairs() + "[facing=" + dir + ",half=bottom,shape=straight,waterlogged=false]");
				}
				// Outer guardrail fence on every landing step + lantern every 4 steps
				int fx = sx + Integer.compare(outerCell[0], 0);
				int fz = sz + Integer.compare(outerCell[1], 0);
				map.put(new BlockCoord(fx, y, fz), wood.slab() + "[type=top,waterlogged=false]");
				map.put(new BlockCoord(fx, y + 1, fz), wood.fence() + "[east=false,north=false,south=false,west=false,waterlogged=false]");
				if (stepIdx % 5 == 0) {
					map.put(new BlockCoord(fx, y + 2, fz), "minecraft:lantern[hanging=false,waterlogged=false]");
				}
				stepIdx++;
			}
		}
	}

	private static void buildDiagonalBranch(
			Map<BlockCoord, String> map,
			int x0, int y0, int z0,
			int x1, int y1, int z1,
			String logBlock) {
		int steps = Math.max(Math.abs(x1 - x0), Math.max(Math.abs(y1 - y0), Math.abs(z1 - z0)));
		if (steps <= 0) {
			return;
		}
		for (int i = 0; i <= steps; i++) {
			double t = (double) i / steps;
			int x = (int) Math.round(x0 + (x1 - x0) * t);
			int y = (int) Math.round(y0 + (y1 - y0) * t);
			int z = (int) Math.round(z0 + (z1 - z0) * t);
			map.put(new BlockCoord(x, y, z), logBlock);
			map.put(new BlockCoord(x, y - 1, z), logBlock);
		}
	}

	private static void buildHangingBasket(
			Map<BlockCoord, String> map,
			int cx,
			int platformY,
			int cz,
			int size,
			int topBranchY,
			WoodSet wood) {
		int r = Math.max(1, size / 2);
		for (int dx = -r; dx <= r; dx++) {
			for (int dz = -r; dz <= r; dz++) {
				boolean corner = Math.abs(dx) == r && Math.abs(dz) == r;
				boolean edge = Math.abs(dx) == r || Math.abs(dz) == r;
				int px = cx + dx;
				int pz = cz + dz;
				map.put(new BlockCoord(px, platformY, pz), edge ? wood.strippedLog() : wood.planks());
				if (corner) {
					for (int cy = platformY + 1; cy <= topBranchY; cy++) {
						map.put(new BlockCoord(px, cy, pz), "minecraft:chain[axis=y,waterlogged=false]");
					}
					map.put(new BlockCoord(px, topBranchY + 1, pz), wood.log());
				} else if (edge) {
					map.put(new BlockCoord(px, platformY + 1, pz), wood.trapdoor() + "[facing=north,half=bottom,open=false,powered=false,waterlogged=false]");
				}
			}
		}
		map.put(new BlockCoord(cx, platformY + 1, cz), "minecraft:chest[facing=south,type=single,waterlogged=false]");
		map.put(new BlockCoord(cx + 1, platformY + 1, cz), "minecraft:lantern[hanging=false,waterlogged=false]");
	}

	private static void buildElevatedPod(
			Map<BlockCoord, String> map,
			int ox,
			int baseY,
			int oz,
			int w,
			int d,
			int h,
			String shape,
			boolean glassWalls,
			WoodSet wood,
			boolean balconyDeck,
			boolean isMainPod,
			long designSeed,
			List<String> interior) {
		boolean octagonal = "octagonal".equalsIgnoreCase(shape) && w >= 7 && d >= 7;

		// Cantilevered support rim below floor + balcony ledge
		int pad = balconyDeck ? 1 : 0;
		for (int lx = -pad; lx < w + pad; lx++) {
			for (int lz = -pad; lz < d + pad; lz++) {
				if (octagonal && isOctagonCorner(lx, lz, w, d)) {
					continue;
				}
				boolean outerDeck = lx < 0 || lx >= w || lz < 0 || lz >= d;
				BlockCoord floorPos = new BlockCoord(ox + lx, baseY, oz + lz);
				map.put(floorPos, outerDeck ? wood.slab() + "[type=top,waterlogged=false]" : wood.planks());
				if (!outerDeck) {
					map.put(new BlockCoord(ox + lx, baseY - 1, oz + lz), wood.strippedLog());
				} else if (balconyDeck) {
					boolean rim = lx == -pad || lx == w + pad - 1 || lz == -pad || lz == d + pad - 1;
					if (rim) {
						map.put(new BlockCoord(ox + lx, baseY + 1, oz + lz),
								wood.fence() + "[east=false,north=false,south=false,west=false,waterlogged=false]");
					}
				}
			}
		}

		// Walls: log pillars at corners & mid-spans, panoramic glass_pane or framed timber walls
		for (int dy = 1; dy <= h; dy++) {
			int y = baseY + dy;
			for (int lx = 0; lx < w; lx++) {
				for (int lz = 0; lz < d; lz++) {
					if (octagonal && isOctagonCorner(lx, lz, w, d)) {
						continue;
					}
					boolean onWall = isPodWallCell(lx, lz, w, d, octagonal);
					if (!onWall) {
						map.put(new BlockCoord(ox + lx, y, oz + lz), "minecraft:air");
						continue;
					}
					boolean isPillar = isPodPillar(lx, lz, w, d, octagonal);
					if (isPillar || dy == h) {
						map.put(new BlockCoord(ox + lx, y, oz + lz), wood.log());
					} else if (dy == 1 && !glassWalls) {
						map.put(new BlockCoord(ox + lx, y, oz + lz), wood.planks());
					} else if (glassWalls) {
						map.put(new BlockCoord(ox + lx, y, oz + lz), "minecraft:glass_pane[east=true,west=true,north=true,south=true,waterlogged=false]");
					} else {
						boolean windowCol = (lx % 2 == 1) || (lz % 2 == 1);
						map.put(new BlockCoord(ox + lx, y, oz + lz),
								windowCol && dy == 2
										? "minecraft:glass_pane[east=true,west=true,north=true,south=true,waterlogged=false]"
										: wood.planks());
					}
				}
			}
			// Top rim overhang beams
			if (dy == h) {
				for (int lx = 0; lx < w; lx++) {
					for (int lz = 0; lz < d; lz++) {
						if (!octagonal || !isOctagonCorner(lx, lz, w, d)) {
							if (isPodWallCell(lx, lz, w, d, octagonal)) {
								map.put(new BlockCoord(ox + lx, y, oz + lz), wood.strippedLog());
							}
						}
					}
				}
			}
		}

		// Front doorway opening on south face of pod
		int doorX = ox + w / 2;
		int doorZ = oz + d - 1;
		map.put(new BlockCoord(doorX, baseY + 1, doorZ),
				wood.door() + "[facing=south,half=lower,hinge=left,open=false,powered=false]");
		map.put(new BlockCoord(doorX, baseY + 2, doorZ),
				wood.door() + "[facing=south,half=upper,hinge=left,open=false,powered=false]");
		map.put(new BlockCoord(doorX, baseY + 3, doorZ + 1), "minecraft:lantern[hanging=true,waterlogged=false]");

		// Pod interior furnishings
		if (isMainPod) {
			populateTreehouseInterior(map, ox, baseY, oz, w, d, h, octagonal, wood, designSeed, interior);
		} else if (interior != null && !interior.isEmpty()) {
			int ix = ox + 2;
			int iz = oz + 2;
			for (int i = 0; i < Math.min(interior.size(), 3); i++) {
				int px = ix + (i % 2);
				int pz = iz + (i / 2);
				if (px >= ox + w - 2 || pz >= oz + d - 2) {
					continue;
				}
				String item = interior.get(i).toLowerCase(Locale.ROOT);
				String itemSpec = switch (item) {
					case "chest" -> "minecraft:chest[facing=south,type=single,waterlogged=false]";
					case "crafting_table" -> "minecraft:crafting_table";
					default -> "minecraft:lantern[hanging=false,waterlogged=false]";
				};
				map.put(new BlockCoord(px, baseY + 1, pz), itemSpec);
			}
		}
	}

	private enum TreeInteriorMode {
		BASIC_TREETOP,
		COZY_NATURE_NEST,
		CANOPY_STUDY_LOUNGE,
		SKY_CONSERVATORY
	}

	private static long mixTreeSeed(long z) {
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}

	private static TreeInteriorMode selectTreeInteriorMode(long designSeed) {
		long seed = designSeed == 0L ? 0x13572468L : designSeed;
		Random rng = new Random(mixTreeSeed(seed ^ 0x6A09E667F3BCC908L));
		if (rng.nextInt(4) == 0) {
			return TreeInteriorMode.BASIC_TREETOP;
		}
		return switch (rng.nextInt(3)) {
			case 0 -> TreeInteriorMode.COZY_NATURE_NEST;
			case 1 -> TreeInteriorMode.CANOPY_STUDY_LOUNGE;
			default -> TreeInteriorMode.SKY_CONSERVATORY;
		};
	}

	private static void populateTreehouseInterior(
			Map<BlockCoord, String> map,
			int ox,
			int baseY,
			int oz,
			int w,
			int d,
			int h,
			boolean octagonal,
			WoodSet wood,
			long designSeed,
			List<String> interior) {
		long seed = designSeed == 0L ? 0x13572468L : designSeed;
		Random rng = new Random(mixTreeSeed(seed ^ 0x243F6A8885A308D3L));
		TreeInteriorMode mode = selectTreeInteriorMode(designSeed);

		int cx = ox + w / 2;
		int cz = oz + d / 2;
		int doorX = ox + w / 2;
		int doorZ = oz + d - 1;

		// Keep central trunk/ladder hub + doorway clear on all Y levels
		Set<BlockCoord> reserved = new HashSet<>();
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				reserved.add(new BlockCoord(cx + dx, baseY + 1, cz + dz));
			}
		}
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 0; dz++) {
				reserved.add(new BlockCoord(doorX + dx, baseY + 1, doorZ + dz));
			}
		}

		boolean isCherry = wood.planks().contains("cherry");
		String bedColor = isCherry ? "minecraft:pink_bed" : (rng.nextBoolean() ? "minecraft:green_bed" : "minecraft:red_bed");
		String carpetMain = isCherry ? "minecraft:white_carpet" : "minecraft:moss_carpet";
		String carpetAccent = isCherry ? "minecraft:pink_carpet" : (rng.nextBoolean() ? "minecraft:green_carpet" : "minecraft:red_carpet");
		String potted = isCherry ? "minecraft:potted_cherry_sapling"
				: (rng.nextBoolean() ? "minecraft:potted_flowering_azalea_bush" : "minecraft:potted_azalea_bush");

		// 1. Quiet bed corner in NW or NE interior
		BlockCoord bedFoot = findSafePodCell(ox, baseY + 1, oz, w, d, octagonal, reserved, map,
				List.of(new BlockCoord(ox + 1, baseY + 1, oz + 2), new BlockCoord(ox + w - 3, baseY + 1, oz + 2)));
		if (bedFoot != null && isPodInteriorFree(bedFoot.offset(1, 0, 0), ox, oz, w, d, octagonal, reserved, map)) {
			map.put(bedFoot, bedColor + "[facing=east,part=foot,occupied=false]");
			map.put(bedFoot.offset(1, 0, 0), bedColor + "[facing=east,part=head,occupied=false]");
			reserved.add(bedFoot);
			reserved.add(bedFoot.offset(1, 0, 0));

			BlockCoord nightstand = bedFoot.offset(0, 0, -1);
			if (isPodInteriorFree(nightstand, ox, oz, w, d, octagonal, reserved, map)) {
				map.put(nightstand, "minecraft:barrel[facing=up,open=false]");
				map.put(nightstand.offset(0, 1, 0), mode == TreeInteriorMode.BASIC_TREETOP
						? "minecraft:lantern[hanging=false,waterlogged=false]"
						: potted);
				reserved.add(nightstand);
			}
		}

		// 2. Core crafting / storage utilities along east or west side
		List<BlockCoord> utilSlots = List.of(
				new BlockCoord(ox + w - 2, baseY + 1, oz + 2),
				new BlockCoord(ox + w - 2, baseY + 1, oz + 3),
				new BlockCoord(ox + 1, baseY + 1, oz + d - 3),
				new BlockCoord(ox + 2, baseY + 1, oz + 1));
		String[] utilBlocks = mode == TreeInteriorMode.BASIC_TREETOP
				? new String[] { "minecraft:crafting_table", "minecraft:chest[facing=west,type=single,waterlogged=false]", "minecraft:lantern[hanging=false,waterlogged=false]" }
				: new String[] {
						"minecraft:crafting_table",
						rng.nextBoolean() ? "minecraft:smoker[facing=west,lit=false]" : "minecraft:furnace[facing=west,lit=false]",
						"minecraft:chest[facing=north,type=single,waterlogged=false]",
						"minecraft:bookshelf" };
		int placedUtil = 0;
		for (BlockCoord slot : utilSlots) {
			if (placedUtil >= utilBlocks.length) {
				break;
			}
			if (isPodInteriorFree(slot, ox, oz, w, d, octagonal, reserved, map)) {
				map.put(slot, utilBlocks[placedUtil++]);
				reserved.add(slot);
			}
		}

		if (mode == TreeInteriorMode.BASIC_TREETOP) {
			// Keep uncluttered: small moss/leaf rug strip only
			BlockCoord rug = new BlockCoord(cx + 2, baseY + 1, cz);
			if (isPodInteriorFree(rug, ox, oz, w, d, octagonal, reserved, map)) {
				map.put(rug, carpetMain);
			}
			return;
		}

		// 3. Creative theme accents inspired by Archive 3 treehouse interiors
		switch (mode) {
			case CANOPY_STUDY_LOUNGE -> {
				// Glass floor peek window looking down at the forest canopy (treehouseint3)
				BlockCoord g1 = new BlockCoord(ox + 2, baseY, oz + d - 3);
				BlockCoord g2 = g1.offset(1, 0, 0);
				if (isPodInteriorCell(g1.x() - ox, g1.z() - oz, w, d, octagonal)
						&& isPodInteriorCell(g2.x() - ox, g2.z() - oz, w, d, octagonal)
						&& !reserved.contains(g1.offset(0, 1, 0))
						&& !reserved.contains(g2.offset(0, 1, 0))) {
					map.put(g1, "minecraft:glass");
					map.put(g2, "minecraft:glass");
					map.put(g1.offset(0, -1, 0), "minecraft:air");
					map.put(g2.offset(0, -1, 0), "minecraft:air");
				}
				// Tucked reading armchair + bookshelf pillar
				BlockCoord chair = new BlockCoord(ox + w - 3, baseY + 1, oz + d - 3);
				if (isPodInteriorFree(chair, ox, oz, w, d, octagonal, reserved, map)) {
					map.put(chair, wood.stairs() + "[facing=south,half=bottom,shape=straight,waterlogged=false]");
					reserved.add(chair);
					BlockCoord shelf = chair.offset(0, 0, -1);
					if (isPodInteriorFree(shelf, ox, oz, w, d, octagonal, reserved, map)) {
						map.put(shelf, "minecraft:bookshelf");
						map.put(shelf.offset(0, 1, 0), potted);
						reserved.add(shelf);
					}
				}
			}
			case SKY_CONSERVATORY -> {
				// Twin scenic lounge chairs flanking a lantern/plant side table (treehouseint4)
				BlockCoord c1 = new BlockCoord(ox + w - 3, baseY + 1, oz + d - 3);
				BlockCoord tbl = new BlockCoord(ox + w - 2, baseY + 1, oz + d - 3);
				if (isPodInteriorFree(c1, ox, oz, w, d, octagonal, reserved, map)
						&& isPodInteriorFree(tbl, ox, oz, w, d, octagonal, reserved, map)) {
					map.put(c1, wood.stairs() + "[facing=south,half=bottom,shape=straight,waterlogged=false]");
					map.put(tbl, wood.fence() + "[east=false,north=false,south=false,west=false,waterlogged=false]");
					map.put(tbl.offset(0, 1, 0), "minecraft:lantern[hanging=false,waterlogged=false]");
					reserved.add(c1);
					reserved.add(tbl);
				}
				BlockCoord planter = new BlockCoord(ox + 1, baseY + 1, oz + 3);
				if (isPodInteriorFree(planter, ox, oz, w, d, octagonal, reserved, map)) {
					map.put(planter, "minecraft:moss_block");
					map.put(planter.offset(0, 1, 0), isCherry ? "minecraft:cherry_leaves" : "minecraft:flowering_azalea");
					reserved.add(planter);
				}
			}
			case COZY_NATURE_NEST -> {
				// Nature storage alcove + azalea planter + lantern post
				BlockCoord cornerPlanter = new BlockCoord(ox + 1, baseY + 1, oz + d - 2);
				if (isPodInteriorFree(cornerPlanter, ox, oz, w, d, octagonal, reserved, map)) {
					map.put(cornerPlanter, "minecraft:moss_block");
					map.put(cornerPlanter.offset(0, 1, 0), "minecraft:flowering_azalea");
					reserved.add(cornerPlanter);
				}
				BlockCoord shelf = new BlockCoord(ox + 2, baseY + 1, oz + 1);
				if (isPodInteriorFree(shelf, ox, oz, w, d, octagonal, reserved, map)) {
					map.put(shelf, "minecraft:bookshelf");
					map.put(shelf.offset(0, 1, 0), "minecraft:lantern[hanging=false,waterlogged=false]");
					reserved.add(shelf);
				}
			}
			default -> {
			}
		}

		// 4. Woven organic moss & colored carpet walkway tiles
		for (int oxOff = -1; oxOff <= 2; oxOff++) {
			for (int ozOff = -1; ozOff <= 1; ozOff++) {
				BlockCoord rp = new BlockCoord(cx + 2 + oxOff, baseY + 1, cz + ozOff);
				if (isPodInteriorFree(rp, ox, oz, w, d, octagonal, reserved, map)) {
					boolean accent = (oxOff + ozOff) % 2 == 0;
					map.put(rp, accent ? carpetAccent : carpetMain);
				}
			}
		}
	}

	private static void addInteriorCanopyFoliage(
			Map<BlockCoord, String> canopyMap,
			int ox,
			int baseY,
			int oz,
			int w,
			int d,
			int h,
			boolean octagonal,
			WoodSet wood,
			long designSeed) {
		if (h < 4 || selectTreeInteriorMode(designSeed) == TreeInteriorMode.BASIC_TREETOP) {
			return;
		}
		Random rng = new Random(mixTreeSeed((designSeed == 0L ? 0x13572468L : designSeed) ^ 0xB7E151628AED2A6BL));
		int ceilY = baseY + h;
		List<BlockCoord> ceilingHooks = List.of(
				new BlockCoord(ox + 2, ceilY, oz + 2),
				new BlockCoord(ox + w - 3, ceilY, oz + 2),
				new BlockCoord(ox + 2, ceilY, oz + d - 3),
				new BlockCoord(ox + w - 3, ceilY, oz + d - 3));
		for (int i = 0; i < ceilingHooks.size(); i++) {
			BlockCoord hook = ceilingHooks.get(i);
			if (!isPodInteriorCell(hook.x() - ox, hook.z() - oz, w, d, octagonal)) {
				continue;
			}
			canopyMap.put(hook, wood.leaves());
			BlockCoord drop = hook.offset(0, -1, 0);
			if (drop.y() >= baseY + 3 && !canopyMap.containsKey(drop)) {
				if (i % 2 == 0) {
					canopyMap.put(drop, "minecraft:lantern[hanging=true,waterlogged=false]");
				} else if (rng.nextBoolean()) {
					canopyMap.put(drop, "minecraft:cave_vines[age=0,berries=true]");
				}
			}
		}
	}

	private static BlockCoord findSafePodCell(
			int ox,
			int y,
			int oz,
			int w,
			int d,
			boolean octagonal,
			Set<BlockCoord> reserved,
			Map<BlockCoord, String> map,
			List<BlockCoord> candidates) {
		for (BlockCoord c : candidates) {
			if (isPodInteriorFree(c, ox, oz, w, d, octagonal, reserved, map)) {
				return c;
			}
		}
		return null;
	}

	private static boolean isPodInteriorCell(int lx, int lz, int w, int d, boolean octagonal) {
		if (lx <= 0 || lx >= w - 1 || lz <= 0 || lz >= d - 1) {
			return false;
		}
		if (octagonal && isOctagonCorner(lx, lz, w, d)) {
			return false;
		}
		return !isPodWallCell(lx, lz, w, d, octagonal);
	}

	private static boolean isPodInteriorFree(
			BlockCoord c,
			int ox,
			int oz,
			int w,
			int d,
			boolean octagonal,
			Set<BlockCoord> reserved,
			Map<BlockCoord, String> map) {
		if (!isPodInteriorCell(c.x() - ox, c.z() - oz, w, d, octagonal)) {
			return false;
		}
		if (reserved.contains(c)) {
			return false;
		}
		String existing = map.get(c);
		return existing == null || "minecraft:air".equals(existing);
	}

	private static void buildFencedBridge(
			Map<BlockCoord, String> map,
			int x0, int y0, int z0,
			int x1, int y1, int z1,
			WoodSet wood) {
		int steps = Math.max(Math.abs(x1 - x0), Math.abs(z1 - z0));
		if (steps < 3) {
			return;
		}
		for (int i = 2; i <= steps - 2; i++) {
			double t = (double) i / steps;
			int x = (int) Math.round(x0 + (x1 - x0) * t);
			int y = (int) Math.round(y0 + (y1 - y0) * t);
			int z = (int) Math.round(z0 + (z1 - z0) * t);
			map.put(new BlockCoord(x, y, z), wood.planks());
			boolean moveX = Math.abs(x1 - x0) >= Math.abs(z1 - z0);
			int rx = moveX ? 0 : 1;
			int rz = moveX ? 1 : 0;
			map.put(new BlockCoord(x + rx, y, z + rz), wood.slab() + "[type=top,waterlogged=false]");
			map.put(new BlockCoord(x + rx, y + 1, z + rz), wood.fence() + "[east=false,north=false,south=false,west=false,waterlogged=false]");
			map.put(new BlockCoord(x - rx, y, z - rz), wood.slab() + "[type=top,waterlogged=false]");
			map.put(new BlockCoord(x - rx, y + 1, z - rz), wood.fence() + "[east=false,north=false,south=false,west=false,waterlogged=false]");
		}
	}

	private static void buildUpperCrownAndCanopy(
			Map<BlockCoord, String> canopyMap,
			Map<BlockCoord, String> trunkMap,
			int cx,
			int canopyBaseY,
			int cz,
			int mainW,
			int mainD,
			TreeSpec spec,
			WoodSet wood,
			boolean skylight) {
		// Upper trunk crown inside canopy + 4 boughs
		for (int y = canopyBaseY - 4; y <= canopyBaseY + 2; y++) {
			trunkMap.put(new BlockCoord(cx, y, cz), wood.log());
		}

		String style = spec.canopyStyle() == null ? "leaf_cone" : spec.canopyStyle().toLowerCase(Locale.ROOT);
		double rx = mainW / 2.0 + ("leaf_umbrella".equals(style) ? 4.0 : 2.0);
		double rz = mainD / 2.0 + ("leaf_umbrella".equals(style) ? 4.0 : 2.0);
		int height = switch (style) {
			case "leaf_cone" -> Math.max(5, Math.max(mainW, mainD) / 2 + 2);
			case "leaf_umbrella" -> 4;
			default -> Math.max(5, Math.max(mainW, mainD) / 2 + 1);
		};

		if ("leaf_cone".equals(style)) {
			buildOrganicLeafCone(canopyMap, cx, canopyBaseY, cz, rx, height, rz, wood.leaves(), skylight);
		} else {
			buildOrganicLeafDome(canopyMap, cx, canopyBaseY, cz, rx, height, rz,
					wood.leaves(), spec.droopingVines(), spec.hangingLanterns(), "leaf_umbrella".equals(style));
		}

		// Ring of hanging chain lanterns under deck / eave rim (iconic in all 5 reference treehouses!)
		if (spec.hangingLanterns()) {
			int ringY = Math.max(4, spec.trunkHeight() - 4);
			int off = Math.max(3, Math.min(mainW, mainD) / 2);
			int[][] hooks = {
					{ cx - off, cz - off + 1 },
					{ cx + off, cz - off + 1 },
					{ cx - off, cz + off - 1 },
					{ cx + off, cz + off - 1 }
			};
			for (int i = 0; i < hooks.length; i++) {
				int hx = hooks[i][0];
				int hz = hooks[i][1];
				int drop = 1 + (i % 2);
				for (int c = 1; c <= drop; c++) {
					canopyMap.put(new BlockCoord(hx, ringY - c, hz), "minecraft:chain[axis=y,waterlogged=false]");
				}
				canopyMap.put(new BlockCoord(hx, ringY - drop - 1, hz), "minecraft:lantern[hanging=true,waterlogged=false]");
			}
		}
	}

	private static void buildOrganicLeafCone(
			Map<BlockCoord, String> map,
			int cx, int baseY, int cz,
			double rx, int height, double rz,
			String leafBlock,
			boolean skylight) {
		for (int dy = 0; dy <= height; dy++) {
			double t = (double) dy / height;
			double scale = Math.max(0.12, 1.0 - t * 0.92);
			double lrX = rx * scale;
			double lrZ = rz * scale;
			for (int x = cx - (int) Math.ceil(lrX); x <= cx + (int) Math.ceil(lrX); x++) {
				for (int z = cz - (int) Math.ceil(lrZ); z <= cz + (int) Math.ceil(lrZ); z++) {
					double nx = (x - cx) / Math.max(1.0, lrX);
					double nz = (z - cz) / Math.max(1.0, lrZ);
					if (nx * nx + nz * nz <= 1.08) {
						if (skylight && dy >= 2 && dy <= 3 && Math.abs(x - cx) <= 1 && z >= cz + 1) {
							map.put(new BlockCoord(x, baseY + dy, z), "minecraft:glass");
						} else {
							map.put(new BlockCoord(x, baseY + dy, z), RoofGenerators.leafSpec(leafBlock, x, baseY + dy, z));
						}
					}
				}
			}
		}
	}

	private static void buildOrganicLeafDome(
			Map<BlockCoord, String> map,
			int cx, int baseY, int cz,
			double rx, int height, double rz,
			String leafBlock,
			boolean droopingVines,
			boolean hangingLanterns,
			boolean wideUmbrella) {
		for (int dy = 0; dy <= height; dy++) {
			double t = (double) dy / height;
			double scale = Math.sqrt(Math.max(0.04, 1.0 - t * t));
			double lrX = rx * scale;
			double lrZ = rz * scale;
			for (int x = cx - (int) Math.ceil(lrX); x <= cx + (int) Math.ceil(lrX); x++) {
				for (int z = cz - (int) Math.ceil(lrZ); z <= cz + (int) Math.ceil(lrZ); z++) {
					double nx = (x - cx) / Math.max(1.0, lrX);
					double nz = (z - cz) / Math.max(1.0, lrZ);
					double distSq = nx * nx + nz * nz;
					if (distSq <= 1.04) {
						map.put(new BlockCoord(x, baseY + dy, z), RoofGenerators.leafSpec(leafBlock, x, baseY + dy, z));
						if (dy == 0 && distSq > 0.78) {
							int hash = Math.abs(x * 19 + z * 23);
							if (droopingVines && hash % 4 == 0) {
								int droop = wideUmbrella ? 1 : (1 + (hash % 3));
								for (int v = 1; v <= droop; v++) {
									map.put(new BlockCoord(x, baseY - v, z), RoofGenerators.leafSpec(leafBlock, x, baseY - v, z));
								}
							}
							if (hangingLanterns && hash % 7 == 0) {
								map.put(new BlockCoord(x, baseY - 1, z), "minecraft:chain[axis=y,waterlogged=false]");
								map.put(new BlockCoord(x, baseY - 2, z), "minecraft:lantern[hanging=true,waterlogged=false]");
							}
						}
					}
				}
			}
		}
	}

	private static void addTimberCabinRoof(
			Map<BlockCoord, String> map,
			int ox, int wallTop, int oz,
			int w, int d,
			WoodSet wood) {
		int o = 1;
		int span = d + 2 * o;
		int maxLayer = (span - 1) / 2;
		for (int i = 0; i <= maxLayer; i++) {
			int y = wallTop + i;
			int northZ = oz - o + i;
			int southZ = oz + d - 1 + o - i;
			if (northZ == southZ) {
				for (int x = ox - o; x <= ox + w - 1 + o; x++) {
					map.put(new BlockCoord(x, y, northZ), wood.slab() + "[type=bottom,waterlogged=false]");
				}
			} else {
				for (int x = ox - o; x <= ox + w - 1 + o; x++) {
					map.put(new BlockCoord(x, y, northZ), wood.stairs() + "[facing=south,half=bottom,shape=straight,waterlogged=false]");
					map.put(new BlockCoord(x, y, southZ), wood.stairs() + "[facing=north,half=bottom,shape=straight,waterlogged=false]");
				}
				for (int z = northZ + 1; z <= southZ - 1; z++) {
					map.put(new BlockCoord(ox, y, z), wood.planks());
					map.put(new BlockCoord(ox + w - 1, y, z), wood.planks());
				}
			}
		}
	}

	private static void addPagodaEaveRoof(
			Map<BlockCoord, String> map,
			int ox, int wallTop, int oz,
			int w, int d,
			WoodSet wood) {
		for (int lx = -1; lx <= w; lx++) {
			for (int lz = -1; lz <= d; lz++) {
				boolean outer = lx == -1 || lx == w || lz == -1 || lz == d;
				boolean corner = (lx == -1 || lx == w) && (lz == -1 || lz == d);
				map.put(new BlockCoord(ox + lx, wallTop, oz + lz),
						outer ? wood.slab() + "[type=top,waterlogged=false]" : wood.planks());
				if (corner) {
					map.put(new BlockCoord(ox + lx, wallTop + 1, oz + lz), wood.slab() + "[type=bottom,waterlogged=false]");
				}
			}
		}
	}

	private static boolean isOctagonCorner(int lx, int lz, int w, int d) {
		boolean onXEdge = lx <= 1 || lx >= w - 2;
		boolean onZEdge = lz <= 1 || lz >= d - 2;
		int distCorner = (lx <= 1 ? (1 - lx) : Math.max(0, lx - (w - 2)))
				+ (lz <= 1 ? (1 - lz) : Math.max(0, lz - (d - 2)));
		return onXEdge && onZEdge && distCorner >= 1;
	}

	private static boolean isPodWallCell(int lx, int lz, int w, int d, boolean octagonal) {
		if (!octagonal) {
			return lx == 0 || lx == w - 1 || lz == 0 || lz == d - 1;
		}
		if (lx == 0 || lx == w - 1 || lz == 0 || lz == d - 1) {
			return true;
		}
		return (lx == 1 || lx == w - 2) && (lz == 1 || lz == d - 2);
	}

	private static boolean isPodPillar(int lx, int lz, int w, int d, boolean octagonal) {
		if (octagonal) {
			return (lx == 1 || lx == w - 2) && (lz == 1 || lz == d - 2)
					|| ((lx == 0 || lx == w - 1) && (lz == 2 || lz == d - 3))
					|| ((lz == 0 || lz == d - 1) && (lx == 2 || lx == w - 3));
		}
		return (lx == 0 || lx == w - 1) && (lz == 0 || lz == d - 1);
	}

	private static TreeSpec normalizeTreeSpec(BuildPlan plan, BiomePalette palette, long seed) {
		if (plan.treehouse() != null) {
			return plan.treehouse();
		}
		String wood = inferWoodFromPalette(palette);
		String leaf = (plan.roof().block() != null && plan.roof().block().contains("leaves"))
				? plan.roof().block()
				: ("cherry".equals(wood) ? "minecraft:cherry_leaves" : "minecraft:azalea_leaves");
		String canopy = switch ((int) Math.abs(seed % 3L)) {
			case 0 -> "leaf_cone";
			case 1 -> "leaf_umbrella";
			default -> "leaf_dome";
		};
		String stairs = (Math.abs(seed) % 2L == 0L) ? "ladder_inside" : "spiral_outside";
		List<BranchPod> pods = List.of(
				new BranchPod(6, 1, 2, 5, 5, 4, "octagonal", true, "canopy", false),
				new BranchPod(-5, -1, -2, 4, 4, 3, "rect", false, "flat", true));
		return new TreeSpec(2, 10, wood, stairs, canopy, leaf, pods, true, true);
	}

	private static String inferWoodFromPalette(BiomePalette palette) {
		String walls = palette.walls() == null ? "" : palette.walls();
		if (walls.contains("cherry")) return "cherry";
		if (walls.contains("spruce")) return "spruce";
		if (walls.contains("dark_oak")) return "dark_oak";
		if (walls.contains("mangrove")) return "mangrove";
		if (walls.contains("jungle")) return "jungle";
		if (walls.contains("acacia")) return "acacia";
		if (walls.contains("birch")) return "birch";
		return "oak";
	}

	private static WoodSet resolveWoodSet(String woodType, String explicitLeaves) {
		String w = (woodType == null || woodType.isBlank()) ? "oak" : woodType.toLowerCase(Locale.ROOT);
		String defaultLeaf = switch (w) {
			case "cherry" -> "minecraft:cherry_leaves";
			case "spruce" -> "minecraft:spruce_leaves";
			case "mangrove" -> "minecraft:mangrove_leaves";
			case "jungle" -> "minecraft:jungle_leaves";
			case "acacia" -> "minecraft:acacia_leaves";
			default -> "minecraft:azalea_leaves";
		};
		String leaf = (explicitLeaves != null && !explicitLeaves.isBlank()) ? explicitLeaves : defaultLeaf;
		return new WoodSet(
				"minecraft:" + w + "_log",
				"minecraft:stripped_" + w + "_log",
				"minecraft:" + w + "_planks",
				"minecraft:" + w + "_stairs",
				"minecraft:" + w + "_slab",
				"minecraft:" + w + "_fence",
				"minecraft:" + w + "_trapdoor",
				"minecraft:" + w + "_door",
				leaf);
	}
}
