package dev.you.aibuilder.plan;

import dev.you.aibuilder.compile.Blueprint;
import dev.you.aibuilder.compile.Facing;
import dev.you.aibuilder.compile.Palettes;
import dev.you.aibuilder.compile.PlanCompiler;
import dev.you.aibuilder.llm.ChatbotPlanner;
import dev.you.aibuilder.llm.ChatbotPlanner.ChatAction;
import dev.you.aibuilder.llm.ChatbotPlanner.RegionWorld;
import dev.you.aibuilder.place.BlockCoord;
import dev.you.aibuilder.place.Placement;
import dev.you.aibuilder.plan.PromptTraitClassifier.TraitProfile;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraitAndChatbotAndDetailingTest {
	@Test
	void promptTraitClassifierGroupsKeywordsAndRespectsNegation() {
		TraitProfile modernNoPool = PromptTraitClassifier.classify(
				"sleek modern glass villa with glass balconies without pool");
		assertEquals("modern", modernNoPool.primaryArchetype());
		assertTrue(modernNoPool.glassBalcony());
		assertFalse(modernNoPool.pool());

		TraitProfile hillsideCabin = PromptTraitClassifier.classify(
				"cozy mossy hillside spruce lodge with wraparound deck and nature greenery");
		assertEquals("cabin", hillsideCabin.primaryArchetype());
		assertTrue(hillsideCabin.cozy());
		assertTrue(hillsideCabin.hillside());
		assertTrue(hillsideCabin.wraparound());
		assertTrue(hillsideCabin.nature());

		TraitProfile tree = PromptTraitClassifier.classify(
				"cherry tree house with leaf canopy and spiral staircase");
		assertEquals("treehouse", tree.primaryArchetype());
		assertTrue(tree.spiral());
		assertTrue(tree.nature());
	}

	@Test
	void proDetailingPreservesDoorwaysClearsPoolGrassAndLightsModernSecondFloor() {
		BuildPlan modern = TemplateLibrary.get("modern_villa").orElseThrow();
		Blueprint bp = PlanCompiler.compile(modern, "minecraft:plains", null, 444L);
		List<Placement> all = bp.allRelativePlacements(Facing.NORTH);

		// Door sits on south wall center (x = w/2, z = d-1); ensure NO water sits at z = d (right in front of door)
		int doorX = modern.footprint().width() / 2;
		int doorZ = modern.footprint().depth();
		assertFalse(all.stream().anyMatch(p -> p.pos().equals(new BlockCoord(doorX, 0, doorZ))
				&& p.stateSpec().contains("minecraft:water")));

		// Upper floor (y = 5..8) on modern walls has panoramic glass panes
		assertTrue(all.stream().anyMatch(p -> p.pos().y() >= 6
				&& p.stateSpec().contains("glass_pane")));

		// Interior spreads across floor 2 in multi-story builds
		assertTrue(all.stream().anyMatch(p -> p.pos().y() == 5
				&& (p.stateSpec().contains("red_bed") || p.stateSpec().contains("bookshelf"))));
	}

	@Test
	void chatbotPlannerRoutesCommandsAndComputesSafeRegionEdits() {
		ChatAction undo = ChatbotPlanner.parseDeterministicFallback("undo last edit", true, "north");
		assertEquals("UNDO", undo.action());

		ChatAction rep = ChatbotPlanner.parseDeterministicFallback("replace oak_planks with spruce_planks nearby", true, "south");
		assertEquals("REPLACE_BLOCK", rep.action());
		assertEquals("minecraft:oak_planks", rep.fromBlock());
		assertEquals("minecraft:spruce_planks", rep.toBlock());

		ChatAction clear = ChatbotPlanner.parseDeterministicFallback("clear the tall grass here", false, "east");
		assertEquals("CLEAR_BLOCKS", clear.action());

		Map<BlockCoord, String> worldMap = new HashMap<>();
		worldMap.put(new BlockCoord(0, 64, 0), "minecraft:oak_planks");
		worldMap.put(new BlockCoord(1, 64, 0), "minecraft:oak_planks");
		worldMap.put(new BlockCoord(0, 65, 1), "minecraft:short_grass");
		worldMap.put(new BlockCoord(-2, 63, -2), "minecraft:stone");

		RegionWorld world = new RegionWorld() {
			@Override
			public String getBlockId(BlockCoord pos) {
				return worldMap.getOrDefault(pos, "minecraft:air");
			}

			@Override
			public boolean isAir(BlockCoord pos) {
				return !worldMap.containsKey(pos);
			}
		};

		List<Placement> replaced = ChatbotPlanner.computeReplaceBlock(
				world, new BlockCoord(0, 64, 0), 4, "oak_planks", "spruce_planks", 100);
		assertEquals(2, replaced.size());
		assertTrue(replaced.stream().allMatch(p -> "minecraft:spruce_planks".equals(p.stateSpec())));

		List<Placement> cleared = ChatbotPlanner.computeClearFoliage(
				world, new BlockCoord(0, 64, 0), 4, "foliage", 100);
		assertEquals(1, cleared.size());
		assertEquals(new BlockCoord(0, 65, 1), cleared.getFirst().pos());
	}
}
