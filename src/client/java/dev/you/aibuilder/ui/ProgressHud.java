package dev.you.aibuilder.ui;

import dev.you.aibuilder.ui.AgentSessionState.StepEntry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;

/**
 * Compact in-game HUD showing live step progress and build counts outside {@link AgentScreen}.
 */
public final class ProgressHud {
	private final AgentSessionState state;

	public ProgressHud(AgentSessionState state) {
		this.state = state;
	}

	public void register() {
		HudRenderCallback.EVENT.register(this::render);
	}

	private void render(GuiGraphics g, DeltaTracker deltaTracker) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.options.hideGui || mc.screen instanceof AgentScreen) {
			return;
		}
		long nowMs = System.currentTimeMillis();
		if (state.shouldShowAutocompleteHud(nowMs)) {
			renderAutocompletePill(g, mc);
		}
		if (!state.shouldShowHud(nowMs)) {
			return;
		}

		Font font = mc.font;
		int x = 10;
		int y = 10;
		int width = 220;
		List<StepEntry> steps = state.stepsSnapshot();
		int shownSteps = Math.min(4, steps.size());
		int height = 44 + (shownSteps * 11);

		g.fill(x, y, x + width, y + height, 0xB8141820);
		g.renderOutline(x, y, width, height, 0xFF3E6B52);

		String title = state.planName().isBlank() ? "AI Builder" : "AI Builder: " + state.planName();
		g.drawString(font, font.plainSubstrByWidth(title, width - 12), x + 6, y + 5, 0xFF7CE89E, false);
		g.drawString(font, font.plainSubstrByWidth(state.statusText(), width - 12), x + 6, y + 16, 0xFFEAEAEA, false);

		int barW = width - 12;
		g.fill(x + 6, y + 28, x + 6 + barW, y + 33, 0xFF2B313C);
		if (state.blocksTotal() > 0) {
			float ratio = Math.min(1.0F, (float) state.blocksPlaced() / state.blocksTotal());
			g.fill(x + 6, y + 28, x + 6 + (int) (barW * ratio), y + 33, state.isBuilding() ? 0xFF55D47A : 0xFF4CA8FF);
		}

		int stepY = y + 37;
		int startIdx = 0;
		for (int i = 0; i < steps.size(); i++) {
			if (steps.get(i).status() == AgentSessionState.StepStatus.IN_PROGRESS) {
				startIdx = Math.max(0, i - 1);
				break;
			}
		}
		for (int i = startIdx; i < Math.min(steps.size(), startIdx + shownSteps); i++) {
			StepEntry s = steps.get(i);
			int color = switch (s.status()) {
				case DONE -> 0xFF6FE38B;
				case IN_PROGRESS -> 0xFFFFD866;
				case FAILED, CANCELLED -> 0xFFFF6B6B;
				case PENDING -> 0xFFCBD2DC;
			};
			String line = s.marker() + " " + s.label();
			g.drawString(font, font.plainSubstrByWidth(line, width - 12), x + 6, stepY, color, false);
			stepY += 11;
		}
	}

	private void renderAutocompletePill(GuiGraphics g, Minecraft mc) {
		Font font = mc.font;
		String label = state.activeSuggestionLabel();
		String intentTag = state.inferredIntentLabel().isEmpty() ? "" : " (" + state.inferredIntentLabel() + ")";
		String text;
		int borderColor;
		int textColor;
		if (!label.isEmpty()) {
			text = String.format("[P] %s%s  [O] Dismiss  [[ / ]]: %s", label, intentTag, state.autocompleteScope());
			borderColor = 0xFF55D47A;
			textColor = 0xFFE8FFF0;
		} else {
			text = String.format("Autocomplete: %s  (Scope: %s)",
					state.isAutocompleteEnabled() ? "ON" : "OFF", state.autocompleteScope());
			borderColor = state.isAutocompleteEnabled() ? 0xFF4CA8FF : 0xFF8C95A6;
			textColor = 0xFFD9E1EE;
		}
		int maxW = Math.min(340, g.guiWidth() - 24);
		String clipped = font.plainSubstrByWidth(text, maxW - 12);
		int boxW = font.width(clipped) + 12;
		int boxH = 16;
		int x = (g.guiWidth() - boxW) / 2;
		int y = g.guiHeight() - 56;
		g.fill(x, y, x + boxW, y + boxH, 0xC4141820);
		g.renderOutline(x, y, boxW, boxH, borderColor);
		g.drawString(font, clipped, x + 6, y + 4, textColor, false);
	}
}
