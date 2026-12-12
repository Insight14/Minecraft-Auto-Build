package dev.you.aibuilder;

import net.fabricmc.api.ClientModInitializer;

public class AiBuilderClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		AiBuilderMod.LOGGER.info("Minecraft AI Builder initialized (client).");
	}
}
