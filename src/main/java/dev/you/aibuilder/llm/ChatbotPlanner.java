package dev.you.aibuilder.llm;

import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.PlanValidator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java chatbot intent fallback and deterministic region-edit generators for modifying
 * both AI-built and player-built structures in-game.
 */
public final class ChatbotPlanner {
	public record ChatAction(
			String action,
			String reply,
			String fromBlock,
			String toBlock,
			String direction,
			int radius,
			String targetFilter) {
	}

	public interface RegionWorld {
		String getBlockId(BlockCoord pos);

		boolean isAir(BlockCoord pos);
	}

	private static final Pattern REPLACE_PATTERN = Pattern.compile(
			"(?:replace|swap|change|turn)\\s+([a-z0-9_: ]+?)\\s+(?:with|to|into)\\s+([a-z0-9_: ]+?)(?:\\s+(?:around|near|in|here).*)?$");

	private static final Set<String> FOLIAGE_IDS = Set.of(
			"minecraft:short_grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
			"minecraft:dandelion", "minecraft:poppy", "minecraft:blue_orchid", "minecraft:allium",
			"minecraft:azure_bluet", "minecraft:red_tulip", "minecraft:orange_tulip", "minecraft:white_tulip",
			"minecraft:pink_tulip", "minecraft:oxeye_daisy", "minecraft:cornflower", "minecraft:lily_of_the_valley",
			"minecraft:dead_bush", "minecraft:vine", "minecraft:snow", "minecraft:wildflowers");

	private ChatbotPlanner() {
	}

	public static ChatAction parseDeterministicFallback(String rawMessage, boolean hasActiveAiBuild, String facing) {
		String text = rawMessage == null ? "" : rawMessage.trim().toLowerCase(Locale.ROOT);
		String dir = (facing == null || facing.isBlank()) ? "south" : facing.toLowerCase(Locale.ROOT);

		if (text.equals("undo") || text.startsWith("undo ") || text.contains("revert") || text.contains("undo last")) {
			return new ChatAction("UNDO", "Undoing the last build/edit batch.", null, null, dir, 8, null);
		}
		if (text.contains("give") && (text.contains("block") || text.contains("material") || text.contains("inventory"))) {
			return new ChatAction("GIVE_USED_BLOCKS", "Adding used build blocks to your inventory.", null, null, dir, 8, null);
		}
		if (text.contains("clear") && (text.contains("grass") || text.contains("flower") || text.contains("weed") || text.contains("snow") || text.contains("foliage"))) {
			return new ChatAction("CLEAR_BLOCKS", "Clearing foliage/grass around you.", null, null, dir, 10, "foliage");
		}
		Matcher rep = REPLACE_PATTERN.matcher(text);
		if (rep.find() && !text.contains("door") && !text.contains("roof") && !text.contains("pool") && !text.contains("porch")) {
			String fromId = toBlockId(rep.group(1));
			String toId = toBlockId(rep.group(2));
			return new ChatAction("REPLACE_BLOCK", "Replacing " + fromId + " with " + toId + " nearby.",
					fromId, toId, dir, 12, null);
		}
		if (text.contains("lantern") || text.contains("light up") || text.contains("lights")) {
			return new ChatAction("ADD_LANTERNS", "Placing lanterns around your build.", null, null, dir, 8, null);
		}
		if (text.contains("fence") || text.contains("railing")) {
			return new ChatAction("ADD_FENCE_PERIMETER", "Adding an oak fence perimeter nearby.", null, "minecraft:oak_fence", dir, 5, null);
		}
		if (text.contains("stair") && !hasActiveAiBuild) {
			return new ChatAction("ADD_STAIRS_UP", "Building a staircase forward.", null, "minecraft:oak_stairs", dir, 6, null);
		}
		if (hasActiveAiBuild) {
			return new ChatAction("MODIFY_AI_PLAN", "Adjusting your AI build as requested.", null, null, dir, 12, null);
		}
		if (text.contains("door") || text.contains("entrance")) {
			return new ChatAction("ADD_DOORWAY", "Cutting a doorway in front of you.", null, "minecraft:oak_door", dir, 4, null);
		}
		return new ChatAction("ANSWER_ONLY",
				"Try asking me to move/resize the AI build, replace blocks (e.g. 'replace oak_planks with spruce_planks'), clear grass, add lanterns, or undo.",
				null, null, dir, 8, null);
	}

	public static List<Placement> computeReplaceBlock(
			RegionWorld world,
			BlockCoord center,
			int radius,
			String fromBlock,
			String toBlock,
			int maxChanges) {
		String normFrom = PlanValidator.normalizeBlockId(fromBlock);
		String normTo = PlanValidator.normalizeBlockId(toBlock);
		int r = Math.max(2, Math.min(16, radius));
		List<Placement> out = new ArrayList<>();
		for (int dy = -6; dy <= 12 && out.size() < maxChanges; dy++) {
			for (int dx = -r; dx <= r && out.size() < maxChanges; dx++) {
				for (int dz = -r; dz <= r && out.size() < maxChanges; dz++) {
					BlockCoord p = center.offset(dx, dy, dz);
					String existing = world.getBlockId(p);
					if (normFrom.equals(existing)) {
						out.add(new Placement(p, normTo));
					}
				}
			}
		}
		return out;
	}

	public static List<Placement> computeClearFoliage(
			RegionWorld world,
			BlockCoord center,
			int radius,
			String filter,
			int maxChanges) {
		int r = Math.max(2, Math.min(16, radius));
		String explicit = (filter == null || filter.isBlank() || "foliage".equalsIgnoreCase(filter))
				? null
				: PlanValidator.normalizeBlockId(filter);
		List<Placement> out = new ArrayList<>();
		for (int dy = -3; dy <= 8 && out.size() < maxChanges; dy++) {
			for (int dx = -r; dx <= r && out.size() < maxChanges; dx++) {
				for (int dz = -r; dz <= r && out.size() < maxChanges; dz++) {
					BlockCoord p = center.offset(dx, dy, dz);
					String existing = world.getBlockId(p);
					if (explicit != null ? explicit.equals(existing) : FOLIAGE_IDS.contains(existing)) {
						out.add(new Placement(p, "minecraft:air"));
					}
				}
			}
		}
		return out;
	}

	public static List<Placement> computePerimeterFences(
			RegionWorld world,
			BlockCoord center,
			int radius,
			String fenceBlock) {
		int r = Math.max(2, Math.min(8, radius));
		String fence = PlanValidator.normalizeBlockId((fenceBlock == null || fenceBlock.isBlank()) ? "oak_fence" : fenceBlock);
		List<Placement> out = new ArrayList<>();
		for (int dx = -r; dx <= r; dx++) {
			for (int dz = -r; dz <= r; dz++) {
				boolean onEdge = Math.abs(dx) == r || Math.abs(dz) == r;
				if (!onEdge) continue;
				BlockCoord pos = center.offset(dx, 0, dz);
				BlockCoord below = pos.offset(0, -1, 0);
				if (world.isAir(pos) && !world.isAir(below)) {
					boolean corner = Math.abs(dx) == r && Math.abs(dz) == r;
					out.add(new Placement(pos, fence + "[east=false,north=false,south=false,west=false,waterlogged=false]"));
					if (corner && world.isAir(pos.offset(0, 1, 0))) {
						out.add(new Placement(pos.offset(0, 1, 0), "minecraft:lantern[hanging=false,waterlogged=false]"));
					}
				}
			}
		}
		return out;
	}

	public static List<Placement> computeLanternRing(RegionWorld world, BlockCoord center, int radius) {
		int r = Math.max(2, Math.min(8, radius));
		List<Placement> out = new ArrayList<>();
		int[][] corners = { { -r, -r }, { r, -r }, { -r, r }, { r, r }, { 0, -r }, { 0, r }, { -r, 0 }, { r, 0 } };
		for (int[] c : corners) {
			for (int dy = -2; dy <= 3; dy++) {
				BlockCoord p = center.offset(c[0], dy, c[1]);
				if (world.isAir(p) && !world.isAir(p.offset(0, -1, 0))) {
					out.add(new Placement(p, "minecraft:lantern[hanging=false,waterlogged=false]"));
					break;
				}
			}
		}
		return out;
	}

	public static List<Placement> computeStairsForward(
			RegionWorld world,
			BlockCoord origin,
			String direction,
			int length,
			String stairBlock) {
		String dir = direction == null ? "south" : direction.toLowerCase(Locale.ROOT);
		int dx = "east".equals(dir) ? 1 : ("west".equals(dir) ? -1 : 0);
		int dz = "south".equals(dir) ? 1 : ("north".equals(dir) ? -1 : 0);
		String stair = PlanValidator.normalizeBlockId((stairBlock == null || stairBlock.isBlank()) ? "oak_stairs" : stairBlock);
		if (!stair.endsWith("_stairs")) stair = "minecraft:oak_stairs";
		int count = Math.max(3, Math.min(10, length));
		List<Placement> out = new ArrayList<>();
		for (int i = 1; i <= count; i++) {
			BlockCoord p = origin.offset(dx * i, i - 1, dz * i);
			out.add(new Placement(p, stair + "[facing=" + dir + ",half=bottom,shape=straight,waterlogged=false]"));
			if (!world.isAir(p.offset(0, 1, 0))) out.add(new Placement(p.offset(0, 1, 0), "minecraft:air"));
			if (!world.isAir(p.offset(0, 2, 0))) out.add(new Placement(p.offset(0, 2, 0), "minecraft:air"));
		}
		return out;
	}

	public static List<Placement> computeDoorwayAhead(
			RegionWorld world,
			BlockCoord origin,
			String direction,
			String doorBlock) {
		String dir = direction == null ? "south" : direction.toLowerCase(Locale.ROOT);
		int dx = "east".equals(dir) ? 1 : ("west".equals(dir) ? -1 : 0);
		int dz = "south".equals(dir) ? 1 : ("north".equals(dir) ? -1 : 0);
		String door = PlanValidator.normalizeBlockId((doorBlock == null || doorBlock.isBlank()) ? "oak_door" : doorBlock);
		if (!door.endsWith("_door")) door = "minecraft:oak_door";
		List<Placement> out = new ArrayList<>();
		for (int dist = 1; dist <= 4; dist++) {
			BlockCoord pos = origin.offset(dx * dist, 0, dz * dist);
			if (!world.isAir(pos) || !world.isAir(pos.offset(0, 1, 0))) {
				out.add(new Placement(pos, door + "[facing=" + dir + ",half=lower,hinge=left,open=false,powered=false]"));
				out.add(new Placement(pos.offset(0, 1, 0), door + "[facing=" + dir + ",half=upper,hinge=left,open=false,powered=false]"));
				break;
			}
		}
		return out;
	}

	public static String toBlockId(String raw) {
		if (raw == null || raw.isBlank()) return "minecraft:oak_planks";
		String s = raw.trim().toLowerCase(Locale.ROOT)
				.replace("oak wood", "oak_planks")
				.replace("spruce wood", "spruce_planks")
				.replace("stone brick", "stone_bricks")
				.replace("white quartz", "smooth_quartz")
				.replace(' ', '_');
		if ("stone_brick".equals(s)) s = "stone_bricks";
		return PlanValidator.normalizeBlockId(s);
	}
}
