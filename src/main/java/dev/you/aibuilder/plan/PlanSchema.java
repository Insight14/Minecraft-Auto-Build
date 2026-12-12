package dev.you.aibuilder.plan;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;

import java.util.List;

/**
 * JSON serialization and JSON Schema generator for {@link BuildPlan}.
 */
public final class PlanSchema {
	public static final List<String> INTERIOR_ALLOWLIST = List.of(
			"bed", "crafting_table", "furnace", "chest", "table",
			"lantern", "torch", "bookshelf", "barrel", "anvil", "carpet");

	public static final List<String> ROOF_STYLES = List.of("gable", "hip", "flat", "shed");
	public static final List<String> RIDGE_AXES = List.of("x", "z", "auto");
	public static final List<String> OPENING_TYPES = List.of("door", "window");
	public static final List<String> OPENING_WALLS = List.of("north", "south", "east", "west");

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private PlanSchema() {
	}

	public static String toJson(BuildPlan plan) {
		return GSON.toJson(plan);
	}

	public static BuildPlan fromJson(String json) throws JsonSyntaxException {
		return GSON.fromJson(json, BuildPlan.class);
	}

	public static String toJsonSchemaString() {
		return GSON.toJson(toJsonSchema());
	}

	public static JsonObject toJsonSchema() {
		JsonObject root = new JsonObject();
		root.addProperty("type", "object");
		root.addProperty("additionalProperties", false);

		JsonObject props = new JsonObject();
		props.add("name", stringProp());
		props.add("style", stringProp());
		props.add("footprint", footprintSchema());
		props.add("foundation", foundationSchema());
		props.add("floors", arraySchema(floorSchema(), 1, 4));
		props.add("roof", roofSchema());
		props.add("openings", arraySchema(openingSchema(), 1, 12));
		props.add("interior", arraySchema(enumStringProp(INTERIOR_ALLOWLIST), 0, 24));
		root.add("properties", props);
		root.add("required", arrayOf("name", "style", "footprint", "foundation", "floors", "roof", "openings", "interior"));
		return root;
	}

	private static JsonObject footprintSchema() {
		JsonObject obj = objectSchema();
		JsonObject props = new JsonObject();
		props.add("width", intProp(5, 31));
		props.add("depth", intProp(5, 31));
		obj.add("properties", props);
		obj.add("required", arrayOf("width", "depth"));
		return obj;
	}

	private static JsonObject foundationSchema() {
		JsonObject obj = objectSchema();
		JsonObject props = new JsonObject();
		props.add("block", stringProp());
		props.add("depth", intProp(1, 8));
		props.add("stilts", boolProp());
		obj.add("properties", props);
		obj.add("required", arrayOf("block", "depth", "stilts"));
		return obj;
	}

	private static JsonObject floorSchema() {
		JsonObject obj = objectSchema();
		JsonObject props = new JsonObject();
		props.add("height", intProp(3, 6));
		props.add("wallBlock", stringProp());
		props.add("cornerBlock", stringProp());
		props.add("floorBlock", stringProp());
		obj.add("properties", props);
		obj.add("required", arrayOf("height", "wallBlock", "cornerBlock", "floorBlock"));
		return obj;
	}

	private static JsonObject roofSchema() {
		JsonObject obj = objectSchema();
		JsonObject props = new JsonObject();
		props.add("style", enumStringProp(ROOF_STYLES));
		props.add("block", stringProp());
		props.add("overhang", intProp(0, 2));
		props.add("ridgeAxis", enumStringProp(RIDGE_AXES));
		obj.add("properties", props);
		obj.add("required", arrayOf("style", "block", "overhang", "ridgeAxis"));
		return obj;
	}

	private static JsonObject openingSchema() {
		JsonObject obj = objectSchema();
		JsonObject props = new JsonObject();
		props.add("type", enumStringProp(OPENING_TYPES));
		props.add("wall", enumStringProp(OPENING_WALLS));
		props.add("count", intProp(0, 10));
		obj.add("properties", props);
		obj.add("required", arrayOf("type", "wall", "count"));
		return obj;
	}

	private static JsonObject objectSchema() {
		JsonObject obj = new JsonObject();
		obj.addProperty("type", "object");
		obj.addProperty("additionalProperties", false);
		return obj;
	}

	private static JsonObject arraySchema(JsonObject items, int minItems, int maxItems) {
		JsonObject arr = new JsonObject();
		arr.addProperty("type", "array");
		arr.add("items", items);
		arr.addProperty("minItems", minItems);
		arr.addProperty("maxItems", maxItems);
		return arr;
	}

	private static JsonObject stringProp() {
		JsonObject o = new JsonObject();
		o.addProperty("type", "string");
		return o;
	}

	private static JsonObject enumStringProp(List<String> values) {
		JsonObject o = new JsonObject();
		o.addProperty("type", "string");
		JsonArray arr = new JsonArray();
		values.forEach(arr::add);
		o.add("enum", arr);
		return o;
	}

	private static JsonObject intProp(int min, int max) {
		JsonObject o = new JsonObject();
		o.addProperty("type", "integer");
		o.addProperty("minimum", min);
		o.addProperty("maximum", max);
		return o;
	}

	private static JsonObject boolProp() {
		JsonObject o = new JsonObject();
		o.addProperty("type", "boolean");
		return o;
	}

	private static JsonArray arrayOf(String... names) {
		JsonArray arr = new JsonArray();
		for (String n : names) {
			arr.add(n);
		}
		return arr;
	}
}
