package dev.you.aibuilder.track.predictors;

import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.track.WorldQuery;

import java.util.Locale;

/**
 * Shared pure-Java helpers for inspecting block state specs, directional properties, and safe placement targets.
 */
public final class BlockStateUtil {
	private BlockStateUtil() {
	}

	public static String baseBlockId(String stateSpec) {
		if (stateSpec == null) {
			return "";
		}
		int bracket = stateSpec.indexOf('[');
		String raw = bracket >= 0 ? stateSpec.substring(0, bracket) : stateSpec;
		return raw.trim().toLowerCase(Locale.ROOT);
	}

	public static boolean sameBaseBlock(String a, String b) {
		String ba = baseBlockId(a);
		String bb = baseBlockId(b);
		return !ba.isEmpty() && ba.equals(bb);
	}

	public static boolean isStair(String stateSpec) {
		return baseBlockId(stateSpec).endsWith("_stairs");
	}

	public static String property(String stateSpec, String key) {
		if (stateSpec == null) {
			return "";
		}
		int start = stateSpec.indexOf('[');
		int end = stateSpec.lastIndexOf(']');
		if (start < 0 || end <= start) {
			return "";
		}
		String inner = stateSpec.substring(start + 1, end);
		for (String part : inner.split(",")) {
			int eq = part.indexOf('=');
			if (eq > 0 && part.substring(0, eq).trim().equalsIgnoreCase(key)) {
				return part.substring(eq + 1).trim().toLowerCase(Locale.ROOT);
			}
		}
		return "";
	}

	public static String mirrorStateSpec(String stateSpec, boolean mirrorX, boolean mirrorZ) {
		if (stateSpec == null || !stateSpec.contains("[") || (!mirrorX && !mirrorZ)) {
			return stateSpec;
		}
		int start = stateSpec.indexOf('[');
		int end = stateSpec.lastIndexOf(']');
		if (end <= start) {
			return stateSpec;
		}
		String base = stateSpec.substring(0, start);
		String[] parts = stateSpec.substring(start + 1, end).split(",");
		StringBuilder sb = new StringBuilder(base).append('[');
		for (int i = 0; i < parts.length; i++) {
			if (i > 0) {
				sb.append(',');
			}
			String part = parts[i].trim();
			int eq = part.indexOf('=');
			if (eq > 0) {
				String key = part.substring(0, eq).trim();
				String val = part.substring(eq + 1).trim();
				if ("facing".equals(key)) {
					val = mirrorDirection(val, mirrorX, mirrorZ);
				}
				sb.append(key).append('=').append(val);
			} else {
				sb.append(part);
			}
		}
		return sb.append(']').toString();
	}

	private static String mirrorDirection(String dir, boolean mirrorX, boolean mirrorZ) {
		if (mirrorX) {
			if ("east".equals(dir)) {
				return "west";
			}
			if ("west".equals(dir)) {
				return "east";
			}
		}
		if (mirrorZ) {
			if ("north".equals(dir)) {
				return "south";
			}
			if ("south".equals(dir)) {
				return "north";
			}
		}
		return dir;
	}

	public static boolean canPlaceSafely(WorldQuery world, BlockCoord pos) {
		return world != null
				&& pos != null
				&& world.isWithinBuildHeight(pos)
				&& !world.isProtected(pos)
				&& world.isEmptyOrReplaceable(pos);
	}

	public static int directionStepX(String facing) {
		return switch (facing) {
			case "east" -> 1;
			case "west" -> -1;
			default -> 0;
		};
	}

	public static int directionStepZ(String facing) {
		return switch (facing) {
			case "south" -> 1;
			case "north" -> -1;
			default -> 0;
		};
	}
}
