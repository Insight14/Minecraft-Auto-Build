package dev.you.aibuilder.plan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Deterministic validation of {@link BuildPlan} against Section 6.1 constraints.
 */
public final class PlanValidator {
	public static final int MIN_FOOTPRINT = 5;
	public static final int MAX_FOOTPRINT = 31;
	public static final int MIN_FLOORS = 1;
	public static final int MAX_FLOORS = 4;
	public static final int MIN_FLOOR_HEIGHT = 3;
	public static final int MAX_FLOOR_HEIGHT = 6;
	public static final int MAX_TOTAL_HEIGHT = 24;
	public static final int MIN_FOUNDATION_DEPTH = 1;
	public static final int MAX_FOUNDATION_DEPTH = 8;
	public static final int MAX_OVERHANG = 2;
	public static final int DEFAULT_MAX_BLOCKS = 6000;

	@FunctionalInterface
	public interface BlockRegistry {
		boolean containsBlock(String blockId);
	}

	public record ValidationResult(boolean valid, List<String> errors, List<String> warnings) {
		public ValidationResult {
			errors = List.copyOf(errors);
			warnings = List.copyOf(warnings);
		}

		public String formatErrors() {
			return String.join("; ", errors);
		}
	}

	private final BlockRegistry registry;
	private final Set<String> allowlist;
	private final int maxBlocks;

	public PlanValidator(BlockRegistry registry, Set<String> allowlist) {
		this(registry, allowlist, DEFAULT_MAX_BLOCKS);
	}

	public PlanValidator(BlockRegistry registry, Set<String> allowlist, int maxBlocks) {
		this.registry = Objects.requireNonNull(registry, "registry");
		this.allowlist = normalizeAll(Objects.requireNonNull(allowlist, "allowlist"));
		this.maxBlocks = maxBlocks;
	}

	public ValidationResult validate(BuildPlan plan) {
		List<String> errors = new ArrayList<>();
		List<String> warnings = new ArrayList<>();

		if (plan == null) {
			errors.add("plan must not be null");
			return new ValidationResult(false, errors, warnings);
		}
		if (plan.name() == null || plan.name().isBlank()) {
			errors.add("name must not be blank");
		}
		if (plan.style() == null || plan.style().isBlank()) {
			errors.add("style must not be blank");
		}

		validateFootprint(plan.footprint(), errors, warnings);
		validateFoundation(plan.foundation(), errors);
		int totalWallHeight = validateFloors(plan.floors(), errors);
		validateRoof(plan.roof(), plan.footprint(), totalWallHeight, errors);
		validateOpenings(plan.openings(), plan.footprint(), errors);
		validateInterior(plan.interior(), plan.footprint(), errors);
		validateWings(plan.wings(), errors);
		validatePorches(plan.porches(), errors);
		validateTreehouse(plan.treehouse(), errors);

		if (errors.isEmpty()) {
			int estimatedBlocks = estimateMaxBlocks(plan);
			if (estimatedBlocks > maxBlocks) {
				errors.add("estimated block count " + estimatedBlocks + " exceeds cap " + maxBlocks);
			}
		}

		return new ValidationResult(errors.isEmpty(), errors, warnings);
	}

	private void validateFootprint(Footprint fp, List<String> errors, List<String> warnings) {
		if (fp == null) {
			errors.add("footprint must not be null");
			return;
		}
		if (fp.width() < MIN_FOOTPRINT || fp.width() > MAX_FOOTPRINT) {
			errors.add("footprint.width must be in [" + MIN_FOOTPRINT + ", " + MAX_FOOTPRINT + "], got " + fp.width());
		}
		if (fp.depth() < MIN_FOOTPRINT || fp.depth() > MAX_FOOTPRINT) {
			errors.add("footprint.depth must be in [" + MIN_FOOTPRINT + ", " + MAX_FOOTPRINT + "], got " + fp.depth());
		}
		if (fp.width() % 2 == 0 || fp.depth() % 2 == 0) {
			warnings.add("odd footprint dimensions are preferred for symmetric roofs");
		}
	}

	private void validateFoundation(Foundation f, List<String> errors) {
		if (f == null) {
			errors.add("foundation must not be null");
			return;
		}
		if (f.depth() < MIN_FOUNDATION_DEPTH || f.depth() > MAX_FOUNDATION_DEPTH) {
			errors.add("foundation.depth must be in [" + MIN_FOUNDATION_DEPTH + ", " + MAX_FOUNDATION_DEPTH + "], got " + f.depth());
		}
		validateBlockId("foundation.block", f.block(), false, errors);
	}

	private int validateFloors(List<Floor> floors, List<String> errors) {
		if (floors == null || floors.size() < MIN_FLOORS || floors.size() > MAX_FLOORS) {
			errors.add("floors count must be in [" + MIN_FLOORS + ", " + MAX_FLOORS + "]");
			return 0;
		}
		int totalHeight = 0;
		for (int i = 0; i < floors.size(); i++) {
			Floor floor = floors.get(i);
			if (floor == null) {
				errors.add("floors[" + i + "] must not be null");
				continue;
			}
			if (floor.height() < MIN_FLOOR_HEIGHT || floor.height() > MAX_FLOOR_HEIGHT) {
				errors.add("floors[" + i + "].height must be in [" + MIN_FLOOR_HEIGHT + ", " + MAX_FLOOR_HEIGHT + "], got " + floor.height());
			}
			totalHeight += floor.height();
			validateBlockId("floors[" + i + "].wallBlock", floor.wallBlock(), false, errors);
			validateBlockId("floors[" + i + "].cornerBlock", floor.cornerBlock(), false, errors);
			validateBlockId("floors[" + i + "].floorBlock", floor.floorBlock(), false, errors);
		}
		if (totalHeight > MAX_TOTAL_HEIGHT) {
			errors.add("total floor height " + totalHeight + " exceeds " + MAX_TOTAL_HEIGHT);
		}
		return totalHeight;
	}

	private void validateRoof(Roof roof, Footprint fp, int totalWallHeight, List<String> errors) {
		if (roof == null) {
			errors.add("roof must not be null");
			return;
		}
		String style = roof.style() == null ? "" : roof.style().toLowerCase(Locale.ROOT);
		if (!PlanSchema.ROOF_STYLES.contains(style)) {
			errors.add("roof.style must be one of " + PlanSchema.ROOF_STYLES + ", got '" + roof.style() + "'");
		}
		if (roof.overhang() < 0 || roof.overhang() > MAX_OVERHANG) {
			errors.add("roof.overhang must be in [0, " + MAX_OVERHANG + "], got " + roof.overhang());
		}
		String axis = roof.ridgeAxis() == null ? "" : roof.ridgeAxis().toLowerCase(Locale.ROOT);
		if (!PlanSchema.RIDGE_AXES.contains(axis)) {
			errors.add("roof.ridgeAxis must be one of " + PlanSchema.RIDGE_AXES + ", got '" + roof.ridgeAxis() + "'");
		}
		if ("gable".equals(style) && fp != null) {
			if ("x".equals(axis) && fp.depth() > fp.width()) {
				errors.add("gable roof ridgeAxis 'x' must run along the longer side (depth " + fp.depth() + " > width " + fp.width() + ")");
			} else if ("z".equals(axis) && fp.width() > fp.depth()) {
				errors.add("gable roof ridgeAxis 'z' must run along the longer side (width " + fp.width() + " > depth " + fp.depth() + ")");
			}
		}
		validateBlockId("roof.block", roof.block(), true, errors);
		if (totalWallHeight > MAX_TOTAL_HEIGHT) {
			errors.add("total height exceeds " + MAX_TOTAL_HEIGHT);
		}
	}

	private void validateWings(List<WingSpec> wings, List<String> errors) {
		if (wings == null) {
			return;
		}
		if (wings.size() > 6) {
			errors.add("wings count " + wings.size() + " exceeds max 6");
		}
		for (int i = 0; i < wings.size(); i++) {
			WingSpec w = wings.get(i);
			if (w == null) {
				errors.add("wings[" + i + "] must not be null");
				continue;
			}
			if (w.width() < 4 || w.width() > 21 || w.depth() < 4 || w.depth() > 21) {
				errors.add("wings[" + i + "] size must be in [4, 21]");
			}
			if (w.height() < 3 || w.height() > 6) {
				errors.add("wings[" + i + "].height must be in [3, 6]");
			}
			if (w.wallBlock() != null && !w.wallBlock().isBlank()) {
				validateBlockId("wings[" + i + "].wallBlock", w.wallBlock(), false, errors);
			}
			if (w.frameBlock() != null && !w.frameBlock().isBlank()) {
				validateBlockId("wings[" + i + "].frameBlock", w.frameBlock(), false, errors);
			}
			if (w.roofBlock() != null && !w.roofBlock().isBlank()) {
				validateBlockId("wings[" + i + "].roofBlock", w.roofBlock(), true, errors);
			}
		}
	}

	private void validatePorches(List<PorchSpec> porches, List<String> errors) {
		if (porches == null) {
			return;
		}
		if (porches.size() > 4) {
			errors.add("porches count exceeds max 4");
		}
		for (int i = 0; i < porches.size(); i++) {
			PorchSpec p = porches.get(i);
			if (p == null) {
				continue;
			}
			if (p.depth() < 1 || p.depth() > 6) {
				errors.add("porches[" + i + "].depth must be in [1, 6]");
			}
			if (p.elevationY() < 0 || p.elevationY() > 16) {
				errors.add("porches[" + i + "].elevationY must be in [0, 16]");
			}
		}
	}

	private void validateTreehouse(TreeSpec tree, List<String> errors) {
		if (tree == null) {
			return;
		}
		if (tree.trunkRadius() < 1 || tree.trunkRadius() > 2) {
			errors.add("treehouse.trunkRadius must be in [1, 2]");
		}
		if (tree.trunkHeight() < 4 || tree.trunkHeight() > 16) {
			errors.add("treehouse.trunkHeight must be in [4, 16]");
		}
		if (tree.leafBlock() != null && !tree.leafBlock().isBlank()) {
			validateBlockId("treehouse.leafBlock", tree.leafBlock(), false, errors);
		}
		if (tree.pods() != null) {
			if (tree.pods().size() > 6) {
				errors.add("treehouse.pods count exceeds max 6");
			}
			for (int i = 0; i < tree.pods().size(); i++) {
				BranchPod pod = tree.pods().get(i);
				if (pod == null) {
					continue;
				}
				if (pod.width() < 4 || pod.width() > 15 || pod.depth() < 4 || pod.depth() > 15) {
					errors.add("treehouse.pods[" + i + "] size must be in [4, 15]");
				}
				if (pod.height() < 3 || pod.height() > 6) {
					errors.add("treehouse.pods[" + i + "].height must be in [3, 6]");
				}
			}
		}
	}

	private void validateOpenings(List<Opening> openings, Footprint fp, List<String> errors) {
		if (openings == null || openings.isEmpty()) {
			errors.add("openings must contain at least one door");
			return;
		}
		int totalDoors = 0;
		Map<String, Integer> openingsPerWall = new HashMap<>();
		for (int i = 0; i < openings.size(); i++) {
			Opening opening = openings.get(i);
			if (opening == null) {
				errors.add("openings[" + i + "] must not be null");
				continue;
			}
			String type = opening.type() == null ? "" : opening.type().toLowerCase(Locale.ROOT);
			String wall = opening.wall() == null ? "" : opening.wall().toLowerCase(Locale.ROOT);
			if (!PlanSchema.OPENING_TYPES.contains(type)) {
				errors.add("openings[" + i + "].type must be door or window, got '" + opening.type() + "'");
			}
			if (!PlanSchema.OPENING_WALLS.contains(wall)) {
				errors.add("openings[" + i + "].wall must be north/south/east/west, got '" + opening.wall() + "'");
			}
			if (opening.count() < 0) {
				errors.add("openings[" + i + "].count must be >= 0");
			}
			if ("door".equals(type)) {
				totalDoors += opening.count();
			}
			if (fp != null && PlanSchema.OPENING_WALLS.contains(wall)) {
				int wallLen = ("north".equals(wall) || "south".equals(wall)) ? fp.width() : fp.depth();
				int maxOnWall = Math.max(1, wallLen / 3);
				if (opening.count() > wallLen / 3) {
					errors.add("openings[" + i + "] count " + opening.count() + " exceeds wall length / 3 (" + (wallLen / 3) + ") on " + wall);
				}
				if ("window".equals(type) && opening.count() > 0 && wallLen < 5) {
					errors.add("window cannot be placed within 1 block of corners on wall of length " + wallLen);
				}
				int combined = openingsPerWall.merge(wall, opening.count(), Integer::sum);
				int interiorSlots = Math.max(0, wallLen - 2);
				if (combined > Math.max(1, (interiorSlots + 1) / 2) && combined > maxOnWall) {
					errors.add("too many combined openings (" + combined + ") on " + wall + " wall");
				}
			}
		}
		if (totalDoors < 1) {
			errors.add("openings must include at least one door with ground-level access");
		}
	}

	private void validateInterior(List<String> interior, Footprint fp, List<String> errors) {
		if (interior == null) {
			errors.add("interior must not be null");
			return;
		}
		for (int i = 0; i < interior.size(); i++) {
			String item = interior.get(i);
			if (item == null || !PlanSchema.INTERIOR_ALLOWLIST.contains(item.toLowerCase(Locale.ROOT))) {
				errors.add("interior[" + i + "] '" + item + "' is not in allowlist " + PlanSchema.INTERIOR_ALLOWLIST);
			}
		}
		if (fp != null && fp.width() >= 5 && fp.depth() >= 5) {
			int interiorArea = (fp.width() - 2) * (fp.depth() - 2);
			int maxItems = Math.max(1, interiorArea / 2);
			if (interior.size() > maxItems) {
				errors.add("interior item count " + interior.size() + " exceeds free floor capacity " + maxItems);
			}
		}
	}

	private void validateBlockId(String field, String rawId, boolean allowStairs, List<String> errors) {
		if (rawId == null || rawId.isBlank()) {
			errors.add(field + " must not be blank");
			return;
		}
		String normalized = normalizeBlockId(rawId);
		if (!allowStairs && normalized.endsWith("_stairs")) {
			errors.add(field + " cannot use stairs block '" + rawId + "' (stairs allowed only for roof.block)");
		}
		if (!registry.containsBlock(normalized)) {
			errors.add(field + " block '" + rawId + "' does not exist in block registry");
		}
		if (!allowlist.isEmpty() && !allowlist.contains(normalized)) {
			errors.add(field + " block '" + rawId + "' is not in the palette allowlist");
		}
	}

	public static int estimateMaxBlocks(BuildPlan plan) {
		int w = plan.footprint().width();
		int d = plan.footprint().depth();
		int foundationBlocks = w * d * plan.foundation().depth();
		int totalFloorH = plan.floors().stream().mapToInt(Floor::height).sum();
		int perimeter = 2 * w + 2 * d - 4;
		int wallBlocks = perimeter * totalFloorH;
		int floorSlabs = w * d * plan.floors().size();
		int o = plan.roof().overhang();
		int rw = w + 2 * o;
		int rd = d + 2 * o;
		int roofHeight = Math.max(1, (Math.min(rw, rd) + 1) / 2);
		int roofBlocks = rw * rd + (roofHeight * Math.max(rw, rd));
		int wingBlocks = 0;
		if (plan.wings() != null) {
			for (WingSpec wing : plan.wings()) {
				wingBlocks += (2 * wing.width() + 2 * wing.depth()) * wing.height() + wing.width() * wing.depth();
			}
		}
		int treeBlocks = 0;
		if (plan.treehouse() != null) {
			TreeSpec t = plan.treehouse();
			treeBlocks += t.trunkHeight() * 12 + 120;
			if (t.pods() != null) {
				for (BranchPod pod : t.pods()) {
					treeBlocks += pod.width() * pod.depth() * 2 + (2 * pod.width() + 2 * pod.depth()) * pod.height();
				}
			}
		}
		return foundationBlocks + wallBlocks + floorSlabs + roofBlocks + wingBlocks + treeBlocks + plan.interior().size() + 32;
	}

	public static String normalizeBlockId(String id) {
		String trimmed = id.trim().toLowerCase(Locale.ROOT);
		return trimmed.contains(":") ? trimmed : "minecraft:" + trimmed;
	}

	private static Set<String> normalizeAll(Set<String> raw) {
		Set<String> out = new HashSet<>(raw.size());
		for (String s : raw) {
			out.add(normalizeBlockId(s));
		}
		return Set.copyOf(out);
	}
}
