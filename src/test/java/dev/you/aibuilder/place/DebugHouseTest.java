package dev.you.aibuilder.place;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DebugHouseTest {
	@Test
	void generatesBottomUpWithoutDuplicateCoordinates() {
		BlockCoord origin = new BlockCoord(10, 64, 20);
		List<Placement> placements = DebugHouse.generate(origin);

		assertTrue(placements.size() > 200);

		Set<BlockCoord> uniqueCoords = new HashSet<>();
		int prevY = Integer.MIN_VALUE;
		for (Placement p : placements) {
			assertTrue(uniqueCoords.add(p.pos()), "Duplicate coordinate: " + p.pos());
			assertTrue(p.pos().y() >= prevY, "Placements must be sorted bottom-up");
			prevY = p.pos().y();
		}

		Map<BlockCoord, String> byPos = placements.stream()
				.collect(Collectors.toMap(Placement::pos, Placement::stateSpec));

		// Doorway exists at front center
		assertEquals("minecraft:oak_door[facing=south,half=lower,hinge=left,open=false,powered=false]",
				byPos.get(origin.offset(3, 1, 0)));
		assertEquals("minecraft:oak_door[facing=south,half=upper,hinge=left,open=false,powered=false]",
				byPos.get(origin.offset(3, 2, 0)));
		// Foundation under doorway
		assertEquals("minecraft:cobblestone", byPos.get(origin.offset(3, 0, 0)));
		// Symmetric gable roof ridge slab at top
		assertEquals("minecraft:spruce_slab[type=bottom,waterlogged=false]",
				byPos.get(origin.offset(3, 8, 3)));
	}
}
