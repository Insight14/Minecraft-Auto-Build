package dev.you.aibuilder.compile;

import dev.you.aibuilder.place.BlockCoord;

/**
 * Cardinal orientation for rotating local blueprint coordinates and block properties.
 * {@link #NORTH} is the identity orientation (local -Z = world north, +X = world east).
 */
public enum Facing {
	NORTH(0),
	EAST(1),
	SOUTH(2),
	WEST(3);

	private final int quarterTurnsCw;

	Facing(int quarterTurnsCw) {
		this.quarterTurnsCw = quarterTurnsCw;
	}

	public int quarterTurnsCw() {
		return quarterTurnsCw;
	}

	public BlockCoord rotateLocal(BlockCoord local, int width, int depth) {
		int x = local.x();
		int y = local.y();
		int z = local.z();
		return switch (quarterTurnsCw) {
			case 0 -> local;
			case 1 -> new BlockCoord(depth - 1 - z, y, x);
			case 2 -> new BlockCoord(width - 1 - x, y, depth - 1 - z);
			case 3 -> new BlockCoord(z, y, width - 1 - x);
			default -> local;
		};
	}

	public String rotateStateSpec(String stateSpec) {
		if (quarterTurnsCw == 0 || !stateSpec.contains("[")) {
			return stateSpec;
		}
		int bracket = stateSpec.indexOf('[');
		int end = stateSpec.lastIndexOf(']');
		if (end <= bracket) {
			return stateSpec;
		}
		String block = stateSpec.substring(0, bracket);
		String propsStr = stateSpec.substring(bracket + 1, end);
		String[] parts = propsStr.split(",");
		StringBuilder sb = new StringBuilder(block).append('[');
		for (int i = 0; i < parts.length; i++) {
			if (i > 0) sb.append(',');
			String part = parts[i].trim();
			int eq = part.indexOf('=');
			if (eq < 0) {
				sb.append(part);
				continue;
			}
			String key = part.substring(0, eq);
			String val = part.substring(eq + 1);
			if ("facing".equals(key)) {
				sb.append("facing=").append(rotateDirectionName(val));
			} else if ("north".equals(key) || "east".equals(key) || "south".equals(key) || "west".equals(key)) {
				sb.append(rotateDirectionName(key)).append('=').append(val);
			} else {
				sb.append(key).append('=').append(val);
			}
		}
		sb.append(']');
		return sb.toString();
	}

	private String rotateDirectionName(String dir) {
		int idx = switch (dir) {
			case "north" -> 0;
			case "east" -> 1;
			case "south" -> 2;
			case "west" -> 3;
			default -> -1;
		};
		if (idx < 0) {
			return dir;
		}
		int rotated = (idx + quarterTurnsCw) & 3;
		return switch (rotated) {
			case 0 -> "north";
			case 1 -> "east";
			case 2 -> "south";
			case 3 -> "west";
			default -> dir;
		};
	}

	public static Facing fromName(String name) {
		if (name == null) {
			return NORTH;
		}
		return switch (name.toLowerCase()) {
			case "east" -> EAST;
			case "south" -> SOUTH;
			case "west" -> WEST;
			default -> NORTH;
		};
	}
}
