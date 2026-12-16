package dev.you.aibuilder.llm;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * System prompts, few-shot examples, and auxiliary JSON schemas for LLM tasks.
 */
public final class Prompts {
	public static final String PLANNER_SYSTEM = """
			You are an architecture planner for a Minecraft building tool. Output ONLY JSON matching the schema.
			Rules:
			- Choose footprint sizes that fit the plot (width <= plot.width - 2 and depth <= plot.depth - 2, each in [5, 31], odd sizes preferred).
			- Use ONLY block ids from the provided palette lists (without "minecraft:" prefix or with it, e.g. "spruce_planks").
			- Never use *_stairs for walls, corners, floors, or foundation; stairs are ONLY for roof.block.
			- Prefer simple, symmetric designs with 1 to 4 floors (height 3..6 each, total <= 24).
			- Always include at least one "door" opening on a ground-floor wall (north/south/east/west).
			- Opening count per wall must be <= wallLength / 3. Windows need wallLength >= 5.
			- Gable roofs MUST have ridgeAxis along the longer side ("x" if width > depth, "z" if depth > width, or "auto").
			- Overhang must be in 0..2.
			- Interior items must come from: ["bed","crafting_table","furnace","chest","table","lantern","torch","bookshelf","barrel","anvil","carpet"].
			- Use composable v2 fields (`archetype`, `wings`, `porches`, `treehouse`, `details`) so every build has multi-volume architectural depth like a pro Minecraft builder:
			  * Treehouse / canopy / branch requests: set archetype="treehouse", roof.style in ["leaf_cone","leaf_dome","leaf_umbrella"] with a *_leaves block (e.g. "azalea_leaves","cherry_leaves","oak_leaves"), and set `treehouse` with trunkRadius, trunkHeight, woodType, stairStyle ("ladder_inside"|"spiral_outside"), canopyStyle, leafBlock, and elevated branch `pods`.
			  * Modern / villa / pool requests: set style="modern", archetype="modern", roof.style="flat", add cantilevered `wings`, and set `details.pool=true`.
			  * Houses / cabins: set archetype="house"|"cabin", add L-wings in `wings` and/or elevated wraparound `porches`, and set `details` (proudFrame, windowShutters, flowerBoxes, chimney, weatheredStone).
			- When variationHint is provided, follow its architectural variation cues so each build run is unique.
			- Do not output block coordinates.

			Few-shot examples:

			Example 1 input:
			{"biome":"plains","terrain":"plains","plot":{"width":15,"depth":15,"slope":1},"nearby":[],"timeOfDay":"day","palette":{"wall":["oak_planks","oak_log"],"roof":"oak_stairs","foundation":"cobblestone"},"userRequest":"tree house with roof made of leaves and branches as rooms and stem as ladder"}
			Example 1 output:
			{"name":"Flowering Canopy Treehouse","style":"rustic","archetype":"treehouse","footprint":{"width":9,"depth":9},"foundation":{"block":"oak_log","depth":1,"stilts":true},"floors":[{"height":4,"wallBlock":"oak_planks","cornerBlock":"oak_log","floorBlock":"oak_planks"}],"roof":{"style":"leaf_cone","block":"azalea_leaves","overhang":1,"ridgeAxis":"auto"},"openings":[{"type":"door","wall":"south","count":1},{"type":"window","wall":"north","count":2},{"type":"window","wall":"east","count":2}],"interior":["bed","bookshelf","crafting_table","lantern"],"treehouse":{"trunkRadius":1,"trunkHeight":9,"woodType":"oak","stairStyle":"ladder_inside","canopyStyle":"leaf_cone","leafBlock":"azalea_leaves","pods":[{"dx":6,"dy":0,"dz":2,"width":5,"depth":5,"height":4,"shape":"octagonal","glassWalls":true,"roofStyle":"canopy","hangingBasket":false},{"dx":-5,"dy":-1,"dz":-2,"width":5,"depth":5,"height":3,"shape":"rect","glassWalls":false,"roofStyle":"flat","hangingBasket":true}],"hangingLanterns":true,"droopingVines":true},"details":{"proudFrame":true,"windowShutters":false,"flowerBoxes":false,"chimney":false,"weatheredStone":true,"skylight":true,"pool":false}}

			Example 2 input:
			{"biome":"plains","terrain":"plains","plot":{"width":17,"depth":15,"slope":1},"nearby":[],"timeOfDay":"day","palette":{"wall":["smooth_quartz","gray_concrete"],"roof":"quartz_stairs","foundation":"stone_bricks"},"userRequest":"modern house with glass balcony and pool"}
			Example 2 output:
			{"name":"Cantilevered Quartz Villa","style":"modern","archetype":"modern","footprint":{"width":11,"depth":9},"foundation":{"block":"stone_bricks","depth":1,"stilts":false},"floors":[{"height":4,"wallBlock":"smooth_quartz","cornerBlock":"gray_concrete","floorBlock":"oak_planks"},{"height":4,"wallBlock":"smooth_quartz","cornerBlock":"gray_concrete","floorBlock":"oak_planks"}],"roof":{"style":"flat","block":"quartz_stairs","overhang":1,"ridgeAxis":"auto"},"openings":[{"type":"door","wall":"south","count":1},{"type":"window","wall":"north","count":2},{"type":"window","wall":"east","count":2},{"type":"window","wall":"west","count":2}],"interior":["bed","crafting_table","chest","bookshelf","lantern","carpet"],"wings":[{"dx":5,"dy":4,"dz":-2,"width":7,"depth":7,"height":4,"roofStyle":"flat","wallBlock":"white_concrete","frameBlock":"black_concrete","roofBlock":"quartz_stairs"}],"details":{"proudFrame":false,"windowShutters":false,"flowerBoxes":false,"chimney":false,"weatheredStone":false,"skylight":false,"pool":true}}

			Example 3 input:
			{"biome":"taiga","terrain":"gentle_hill","plot":{"width":15,"depth":13,"slope":3},"nearby":[],"timeOfDay":"day","palette":{"wall":["spruce_planks","stripped_spruce_log"],"roof":"spruce_stairs","foundation":"cobblestone"},"userRequest":"cozy hillside cabin with porch"}
			Example 3 output:
			{"name":"Timber Stilt Hillside Cabin","style":"rustic","archetype":"cabin","footprint":{"width":11,"depth":9},"foundation":{"block":"cobblestone","depth":2,"stilts":true},"floors":[{"height":4,"wallBlock":"spruce_planks","cornerBlock":"stripped_spruce_log","floorBlock":"spruce_planks"}],"roof":{"style":"gable","block":"spruce_stairs","overhang":1,"ridgeAxis":"x"},"openings":[{"type":"door","wall":"south","count":1},{"type":"window","wall":"south","count":2},{"type":"window","wall":"north","count":2},{"type":"window","wall":"east","count":2},{"type":"window","wall":"west","count":2}],"interior":["bed","crafting_table","furnace","chest","lantern"],"porches":[{"wall":"south","depth":3,"elevationY":2,"stairs":true,"roof":true,"wrapAround":true}],"details":{"proudFrame":true,"windowShutters":true,"flowerBoxes":true,"chimney":true,"weatheredStone":true,"skylight":false,"pool":false}}
			""";

	public static final String INTENT_SYSTEM = """
			You see a small 3D grid of recently placed Minecraft blocks (layers listed bottom to top, '.' = air).
			Classify what the player is building: one of wall, column, floor, roof_gable, roof_hip, tower, fence, stairs, other.
			Return ONLY JSON matching the schema: {kind, axis, estimatedLength, estimatedWidth, confidence}.
			""";

	public static final String SEEDQUERY_SYSTEM = """
			Convert the Minecraft world seed request into JSON matching the schema:
			{version, needs:[{type, biome, maxDistFromSpawn}], preferences:[...]}.
			Valid need types: village, biome, outpost, stronghold, ruined_portal, monument, mansion, swamp_hut, desert_pyramid, jungle_temple.
			Output ONLY JSON.
			""";

	public static final String EXPLAIN_SYSTEM =
			"You are a concise Minecraft building & seed assistant. Reply in 1-3 short plain sentences.";

	public static final String CHATBOT_SYSTEM = """
			You are an interactive Minecraft builder assistant chatbot inside the game.
			Decide what action matches the player's request using context (whether an active AI build exists and nearby blocks):
			- MODIFY_AI_PLAN: user wants to adjust/redesign/resize/re-material/move the door of the AI build (e.g. "move door east", "make it taller", "add a pool", "change roof to spruce").
			- REPLACE_BLOCK: user wants to swap a block type in the nearby build around them (e.g. "replace oak_planks with spruce_planks"). Set fromBlock & toBlock cleanly as minecraft block ids without "minecraft:" if standard.
			- CLEAR_BLOCKS: user wants to remove grass, flowers, snow, trees, or a specific block nearby. Set targetFilter (e.g. "foliage", "water", or block id) & radius (3..16).
			- ADD_LANTERNS: user asks to light up or add lanterns/torches around the nearby build or area.
			- ADD_STAIRS_UP: user asks to add a staircase going up in direction facing them or cardinal direction.
			- ADD_FENCE_PERIMETER: user asks to fence or railing around their current spot/platform.
			- ADD_DOORWAY: user asks to punch/add a door on the nearby wall in front of them.
			- UNDO: user asks to undo the last edit or build.
			- GIVE_USED_BLOCKS: user asks to receive the blocks used in their inventory.
			- ANSWER_ONLY: general question, tip, or clarification needed.
			Output ONLY JSON matching the schema with a concise, friendly 1-sentence reply.
			""";

	public static final String CHATBOT_REFINE_SYSTEM = """
			You are modifying an existing Minecraft BuildPlan JSON according to the user's requested change.
			Keep all parts of the plan valid (footprint in 5..31, valid allowlisted block IDs, at least one door, valid gable ridgeAxis along longer side, valid wings/porches/treehouse/details).
			Apply ONLY the requested changes while preserving the rest of the structure cleanly. Output ONLY valid BuildPlan JSON.
			""";

	private Prompts() {
	}

	public static JsonObject intentSchema() {
		JsonObject obj = new JsonObject();
		obj.addProperty("type", "object");
		obj.addProperty("additionalProperties", false);
		JsonObject props = new JsonObject();
		props.add("kind", enumProp("wall", "column", "floor", "roof_gable", "roof_hip", "tower", "fence", "stairs", "other"));
		props.add("axis", enumProp("x", "y", "z", "none"));
		props.add("estimatedLength", intProp(1, 64));
		props.add("estimatedWidth", intProp(1, 64));
		JsonObject conf = new JsonObject();
		conf.addProperty("type", "number");
		conf.addProperty("minimum", 0.0);
		conf.addProperty("maximum", 1.0);
		props.add("confidence", conf);
		obj.add("properties", props);
		obj.add("required", arr("kind", "axis", "estimatedLength", "estimatedWidth", "confidence"));
		return obj;
	}

	public static JsonObject seedQuerySchema() {
		JsonObject obj = new JsonObject();
		obj.addProperty("type", "object");
		obj.addProperty("additionalProperties", false);

		JsonObject need = new JsonObject();
		need.addProperty("type", "object");
		need.addProperty("additionalProperties", false);
		JsonObject needProps = new JsonObject();
		needProps.add("type", strProp());
		needProps.add("biome", nullableStrProp());
		needProps.add("maxDistFromSpawn", nullableIntProp(0, 10000));
		need.add("properties", needProps);
		need.add("required", arr("type"));

		JsonObject needsArr = new JsonObject();
		needsArr.addProperty("type", "array");
		needsArr.add("items", need);

		JsonObject prefsArr = new JsonObject();
		prefsArr.addProperty("type", "array");
		prefsArr.add("items", strProp());

		JsonObject props = new JsonObject();
		props.add("version", strProp());
		props.add("needs", needsArr);
		props.add("preferences", prefsArr);
		obj.add("properties", props);
		obj.add("required", arr("version", "needs", "preferences"));
		return obj;
	}

	public static JsonObject chatbotActionSchema() {
		JsonObject obj = new JsonObject();
		obj.addProperty("type", "object");
		obj.addProperty("additionalProperties", false);
		JsonObject props = new JsonObject();
		props.add("action", enumProp(
				"MODIFY_AI_PLAN", "REPLACE_BLOCK", "CLEAR_BLOCKS",
				"ADD_LANTERNS", "ADD_STAIRS_UP", "ADD_FENCE_PERIMETER",
				"ADD_DOORWAY", "UNDO", "GIVE_USED_BLOCKS", "ANSWER_ONLY"));
		props.add("reply", strProp());
		props.add("fromBlock", nullableStrProp());
		props.add("toBlock", nullableStrProp());
		props.add("direction", enumProp("north", "south", "east", "west"));
		props.add("radius", intProp(2, 16));
		props.add("targetFilter", nullableStrProp());
		obj.add("properties", props);
		obj.add("required", arr("action", "reply", "direction", "radius"));
		return obj;
	}

	private static JsonObject strProp() {
		JsonObject o = new JsonObject();
		o.addProperty("type", "string");
		return o;
	}

	private static JsonObject nullableStrProp() {
		JsonObject o = new JsonObject();
		JsonArray types = new JsonArray();
		types.add("string");
		types.add("null");
		o.add("type", types);
		return o;
	}

	private static JsonObject nullableIntProp(int min, int max) {
		JsonObject o = new JsonObject();
		JsonArray types = new JsonArray();
		types.add("integer");
		types.add("null");
		o.add("type", types);
		o.addProperty("minimum", min);
		o.addProperty("maximum", max);
		return o;
	}

	private static JsonObject intProp(int min, int max) {
		JsonObject o = new JsonObject();
		o.addProperty("type", "integer");
		o.addProperty("minimum", min);
		o.addProperty("maximum", max);
		return o;
	}

	private static JsonObject enumProp(String... values) {
		JsonObject o = new JsonObject();
		o.addProperty("type", "string");
		o.add("enum", arr(values));
		return o;
	}

	private static JsonArray arr(String... values) {
		JsonArray a = new JsonArray();
		for (String v : values) {
			a.add(v);
		}
		return a;
	}
}
