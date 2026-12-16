package dev.you.aibuilder.plan;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanSchemaTest {
	@Test
	void schemaContainsExpectedStructureAndConstraints() {
		JsonObject schema = PlanSchema.toJsonSchema();
		assertEquals("object", schema.get("type").getAsString());
		assertFalse(schema.get("additionalProperties").getAsBoolean());
		JsonObject props = schema.getAsJsonObject("properties");
		assertTrue(props.has("footprint"));
		assertTrue(props.has("foundation"));
		assertTrue(props.has("floors"));
		assertTrue(props.has("roof"));
		assertTrue(props.has("openings"));
		assertTrue(props.has("interior"));
		assertNotNull(PlanSchema.toJsonSchemaString());
	}

	@Test
	void roundTripsAllBuiltInTemplates() {
		assertEquals(TemplateLibrary.TEMPLATE_NAMES.size(), TemplateLibrary.all().size());
		for (String name : TemplateLibrary.TEMPLATE_NAMES) {
			BuildPlan plan = TemplateLibrary.get(name).orElseThrow(() -> new AssertionError("Missing template " + name));
			String json = PlanSchema.toJson(plan);
			BuildPlan reparsed = PlanSchema.fromJson(json);
			assertEquals(plan, reparsed, "Round-trip mismatch for template " + name);
		}
	}
}
