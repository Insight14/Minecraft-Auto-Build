package dev.you.aibuilder.llm;

import dev.you.aibuilder.compile.Palettes;
import dev.you.aibuilder.llm.SiteContext.PaletteSummary;
import dev.you.aibuilder.llm.SiteContext.PlotSummary;
import dev.you.aibuilder.plan.PlanValidator;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemplateFallbackTest {
	private final PlanValidator validator = new PlanValidator(
			id -> Palettes.allKnownBlocks().contains(PlanValidator.normalizeBlockId(id)),
			Palettes.allKnownBlocks());

	@Test
	void selectsAndScalesTemplatesToFitPlotAndPassValidation() {
		SiteContext tightTaiga = new SiteContext(
				"taiga",
				"gentle_hill",
				new PlotSummary(11, 11, 2),
				List.of(),
				"day",
				new PaletteSummary(List.of("spruce_planks", "stripped_spruce_log"), "spruce_stairs", "cobblestone"),
				"cozy cabin");

		for (String req : List.of("cozy cabin", "nordic longhouse", "stone watchtower", "two-story farmhouse", "desert courtyard", "swamp stilt hut", "small cottage")) {
			TemplateFallback.FallbackResult res = TemplateFallback.pickNearestAndScale(req, tightTaiga);
			assertTrue(res.plan().footprint().width() <= 9);
			assertTrue(res.plan().footprint().depth() <= 9);
			PlanValidator.ValidationResult val = validator.validate(res.plan());
			assertTrue(val.valid(), "Scaled fallback for '" + req + "' failed validation: " + val.formatErrors());
		}

		assertEquals("watchtower", TemplateFallback.chooseTemplateName("medieval stone watchtower", tightTaiga));
		assertEquals("cabin", TemplateFallback.chooseTemplateName("cozy log cabin", tightTaiga));
	}
}
