package dev.you.aibuilder.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiBuilderConfigTest {
	@Test
	void createsDefaultConfigAndLoadsPartialCustomOverrides(@TempDir Path tempDir) throws Exception {
		Path cfgPath = tempDir.resolve("config").resolve("aibuilder.json");
		AiBuilderConfig created = AiBuilderConfig.loadOrCreate(cfgPath);

		assertTrue(Files.exists(cfgPath));
		assertEquals("qwen2.5:7b", created.ollama().model());
		assertEquals(40, created.build().blocksPerTick());
		assertEquals(0.20, created.build().minUniquenessRatio(), 1.0e-6);

		// Partial JSON + out-of-range clamp test
		String custom = """
				{
				  "ollama": { "model": "qwen2.5:14b", "temperature": 0.4 },
				  "build": { "blocksPerTick": 80, "minUniquenessRatio": 0.25 },
				  "render": { "ghostAlpha": 0.55, "maxDistance": 96 }
				}
				""";
		Files.writeString(cfgPath, custom, StandardCharsets.UTF_8);

		AiBuilderConfig reloaded = AiBuilderConfig.loadOrCreate(cfgPath);
		assertEquals("qwen2.5:14b", reloaded.ollama().model());
		assertEquals(0.4, reloaded.ollama().temperature(), 1.0e-6);
		assertEquals(80, reloaded.build().blocksPerTick());
		assertEquals(0.25, reloaded.build().minUniquenessRatio(), 1.0e-6);
		assertEquals(96, reloaded.scout().defaultRadius()); // Missing section preserves defaults
		assertEquals(0.55F, reloaded.render().ghostAlpha(), 1.0e-4F);
		assertEquals(96, reloaded.render().maxDistance());
	}

	@Test
	void rejectsMalformedJsonCleanly(@TempDir Path tempDir) throws Exception {
		Path cfgPath = tempDir.resolve("bad.json");
		Files.writeString(cfgPath, "{ not valid json", StandardCharsets.UTF_8);
		IllegalArgumentException ex = assertThrows(
				IllegalArgumentException.class,
				() -> AiBuilderConfig.loadOrCreate(cfgPath));
		assertTrue(ex.getMessage().contains("Invalid JSON"));
	}
}
