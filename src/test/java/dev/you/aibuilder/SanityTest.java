package dev.you.aibuilder;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SanityTest {
	@Test
	void modIdMatchesSpec() {
		assertEquals("aibuilder", AiBuilderMod.MOD_ID);
	}
}
