package dev.you.aibuilder.ui;

import dev.you.aibuilder.AiBuilderClient;
import dev.you.aibuilder.net.AiBuilderPackets.PlotInfo;
import dev.you.aibuilder.net.AiBuilderPackets.SeedEntryDto;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.ui.AgentSessionState.StepEntry;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * IDE-style AI Builder screen: natural-language prompt, scouted plot picker, streaming step list,
 * preview confirm/cancel/regenerate, mid-build cancel, and quick plan-field edits.
 */
public final class AgentScreen extends Screen {
	private static final int PANEL_WIDTH = 400;
	private static final int PANEL_HEIGHT = 290;
	private static final List<String> ROOF_CYCLE = List.of("gable", "hip", "shed", "flat");
	private static final List<String> STYLE_CYCLE = List.of("rustic", "medieval", "modern");

	private final AgentSessionState state;

	private EditBox promptBox;
	private EditBox widthBox;
	private EditBox depthBox;
	private Button planBtn;
	private Button scoutBtn;
	private Button seedsBtn;
	private Button confirmBtn;
	private Button regenBtn;
	private Button editBtn;
	private Button cancelBtn;
	private Button undoBtn;
	private Button applyEditBtn;
	private Button roofCycleBtn;
	private Button styleCycleBtn;
	private Button viewJsonBtn;
	private final List<Button> plotButtons = new ArrayList<>();

	private boolean editMode = false;
	private boolean showJson = false;
	private int roofIdx = 0;
	private int styleIdx = 0;

	public AgentScreen(AgentSessionState state) {
		super(Component.literal("AI Builder Agent"));
		this.state = state;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		int left = (this.width - PANEL_WIDTH) / 2;
		int top = (this.height - PANEL_HEIGHT) / 2;

		promptBox = new EditBox(this.font, left + 12, top + 28, PANEL_WIDTH - 196, 20, Component.literal("Build or seed prompt"));
		promptBox.setMaxLength(200);
		promptBox.setValue(state.lastPrompt());
		addRenderableWidget(promptBox);

		planBtn = Button.builder(Component.literal("Plan"), btn -> submitPrompt())
				.bounds(left + PANEL_WIDTH - 178, top + 28, 48, 20)
				.build();
		scoutBtn = Button.builder(Component.literal("Scout"), btn -> AiBuilderClient.requestScout(96))
				.bounds(left + PANEL_WIDTH - 126, top + 28, 54, 20)
				.build();
		seedsBtn = Button.builder(Component.literal("Seeds"), btn -> submitSeedSearch())
				.bounds(left + PANEL_WIDTH - 68, top + 28, 56, 20)
				.build();
		addRenderableWidget(planBtn);
		addRenderableWidget(scoutBtn);
		addRenderableWidget(seedsBtn);

		int btnY = top + 54;
		confirmBtn = Button.builder(Component.literal("Confirm"), btn -> AiBuilderClient.confirmActivePreview())
				.bounds(left + 12, btnY, 64, 20)
				.build();
		regenBtn = Button.builder(Component.literal("Regen"), btn -> submitPrompt())
				.bounds(left + 80, btnY, 54, 20)
				.build();
		editBtn = Button.builder(Component.literal("Edit"), btn -> toggleEditMode())
				.bounds(left + 138, btnY, 44, 20)
				.build();
		viewJsonBtn = Button.builder(Component.literal("JSON"), btn -> showJson = !showJson)
				.bounds(left + 186, btnY, 44, 20)
				.build();
		cancelBtn = Button.builder(Component.literal("Cancel"), btn -> AiBuilderClient.cancelActiveOrPreview())
				.bounds(left + 234, btnY, 64, 20)
				.build();
		undoBtn = Button.builder(Component.literal("Undo"), btn -> AiBuilderClient.sendUndoRequest())
				.bounds(left + 302, btnY, 86, 20)
				.build();

		addRenderableWidget(confirmBtn);
		addRenderableWidget(regenBtn);
		addRenderableWidget(editBtn);
		addRenderableWidget(viewJsonBtn);
		addRenderableWidget(cancelBtn);
		addRenderableWidget(undoBtn);

		int editY = top + 80;
		widthBox = new EditBox(this.font, left + 48, editY, 34, 18, Component.literal("Width"));
		widthBox.setMaxLength(2);
		depthBox = new EditBox(this.font, left + 122, editY, 34, 18, Component.literal("Depth"));
		depthBox.setMaxLength(2);

		roofCycleBtn = Button.builder(Component.literal("gable"), btn -> {
			roofIdx = (roofIdx + 1) % ROOF_CYCLE.size();
			btn.setMessage(Component.literal(ROOF_CYCLE.get(roofIdx)));
		}).bounds(left + 162, editY, 58, 18).build();

		styleCycleBtn = Button.builder(Component.literal("rustic"), btn -> {
			styleIdx = (styleIdx + 1) % STYLE_CYCLE.size();
			btn.setMessage(Component.literal(STYLE_CYCLE.get(styleIdx)));
		}).bounds(left + 224, editY, 62, 18).build();

		applyEditBtn = Button.builder(Component.literal("Recompile"), btn -> applyQuickEdits())
				.bounds(left + 290, editY, 98, 18)
				.build();

		addRenderableWidget(widthBox);
		addRenderableWidget(depthBox);
		addRenderableWidget(roofCycleBtn);
		addRenderableWidget(styleCycleBtn);
		addRenderableWidget(applyEditBtn);

		plotButtons.clear();
		for (int i = 0; i < 3; i++) {
			final int slot = i;
			Button b = Button.builder(Component.literal("#" + (i + 1)), btn -> selectPlotSlot(slot))
					.bounds(left + 12 + (i * 126), top + 256, 122, 20)
					.build();
			plotButtons.add(b);
			addRenderableWidget(b);
		}

		syncEditFieldsFromPlan();
		refreshButtonStates();
		setInitialFocus(promptBox);
	}

	@Override
	public void tick() {
		super.tick();
		refreshButtonStates();
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && promptBox.isFocused()) {
			submitPrompt();
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		int left = (this.width - PANEL_WIDTH) / 2;
		int top = (this.height - PANEL_HEIGHT) / 2;

		g.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xD8141820);
		g.renderOutline(left, top, PANEL_WIDTH, PANEL_HEIGHT, 0xFF3E6B52);

		super.render(g, mouseX, mouseY, partialTick);

		g.drawString(this.font, "Minecraft AI Builder  [K to close]", left + 12, top + 10, 0xFF7CE89E, false);

		int statusY = editMode ? top + 104 : top + 82;
		if (editMode) {
			g.drawString(this.font, "W:", left + 34, top + 85, 0xFFCCCCCC, false);
			g.drawString(this.font, "D:", left + 108, top + 85, 0xFFCCCCCC, false);
		}

		g.drawString(this.font, trimToWidth(state.statusText(), PANEL_WIDTH - 24), left + 12, statusY, 0xFFEAEAEA, false);

		int barY = statusY + 14;
		if (state.blocksTotal() > 0) {
			int barW = PANEL_WIDTH - 24;
			g.fill(left + 12, barY, left + 12 + barW, barY + 6, 0xFF2B313C);
			float ratio = Math.min(1.0F, (float) state.blocksPlaced() / state.blocksTotal());
			int fillW = (int) (barW * ratio);
			int barColor = state.isBuilding() ? 0xFF55D47A : 0xFF4CA8FF;
			g.fill(left + 12, barY, left + 12 + fillW, barY + 6, barColor);
			String counts = state.blocksPlaced() + " / " + state.blocksTotal() + " blocks";
			g.drawString(this.font, counts, left + 12, barY + 9, 0xFFB0BAC9, false);
		}

		int listTop = barY + 24;
		int listBottom = state.scoutPlotsSnapshot().isEmpty() ? (top + PANEL_HEIGHT - 14) : (top + 250);
		if (showJson && !state.planJson().isBlank()) {
			String[] lines = state.planJson().split("\n");
			int y = listTop;
			for (int i = 0; i < lines.length && y < listBottom; i++) {
				g.drawString(this.font, trimToWidth(lines[i], PANEL_WIDTH - 24), left + 12, y, 0xFFA8D8B9, false);
				y += 10;
			}
		} else {
			List<StepEntry> steps = state.stepsSnapshot();
			int y = listTop;
			if (!steps.isEmpty()) {
				for (int i = 0; i < steps.size() && y < listBottom; i++) {
					StepEntry step = steps.get(i);
					int color = switch (step.status()) {
						case DONE -> 0xFF6FE38B;
						case IN_PROGRESS -> 0xFFFFD866;
						case FAILED, CANCELLED -> 0xFFFF6B6B;
						case PENDING -> 0xFFCBD2DC;
					};
					String line = String.format("%s %s (%d)", step.marker(), step.label(), step.blockCount());
					g.drawString(this.font, trimToWidth(line, PANEL_WIDTH - 24), left + 12, y, color, false);
					y += 12;
				}
			} else if (!state.seedResultsSnapshot().isEmpty()) {
				List<SeedEntryDto> seeds = state.seedResultsSnapshot();
				for (int i = 0; i < seeds.size() && y < listBottom - 10; i++) {
					SeedEntryDto s = seeds.get(i);
					String header = String.format("Seed %d (MC %s, %.2f): %s", s.seed(), s.mcVersion(), s.score(), s.hitsSummary());
					g.drawString(this.font, trimToWidth(header, PANEL_WIDTH - 24), left + 12, y, 0xFF7CE89E, false);
					y += 10;
					if (!s.pitch().isBlank() && y < listBottom) {
						g.drawString(this.font, trimToWidth("  " + s.pitch(), PANEL_WIDTH - 24), left + 12, y, 0xFFCBD2DC, false);
						y += 12;
					}
				}
			} else {
				List<PlotInfo> plots = state.scoutPlotsSnapshot();
				for (int i = 0; i < plots.size() && y < listBottom; i++) {
					PlotInfo p = plots.get(i);
					boolean sel = p.id().equals(state.selectedPlotId());
					int color = sel ? 0xFF7CE89E : 0xFF9EC5FF;
					String prefix = sel ? "[*] " : "[ ] ";
					String line = String.format("%s#%d (%d) %s | %s", prefix, p.rank(), p.score(), p.terrain(), p.suggestedStyle());
					g.drawString(this.font, trimToWidth(line, PANEL_WIDTH - 24), left + 12, y, color, false);
					y += 13;
				}
			}
		}
	}

	private void submitPrompt() {
		String prompt = promptBox.getValue().trim();
		if (prompt.isEmpty()) {
			return;
		}
		editMode = false;
		showJson = false;
		AiBuilderClient.requestPlan(prompt);
		refreshButtonStates();
	}

	private void submitSeedSearch() {
		String query = promptBox.getValue().trim();
		if (query.isEmpty()) {
			query = "desert village near mountains within 500 blocks";
		}
		editMode = false;
		showJson = false;
		AiBuilderClient.requestSeedSearch(query);
		refreshButtonStates();
	}

	private void selectPlotSlot(int slot) {
		List<PlotInfo> plots = state.scoutPlotsSnapshot();
		if (slot < 0 || slot >= plots.size()) {
			return;
		}
		PlotInfo p = plots.get(slot);
		state.selectPlot(p.id());
		promptBox.setValue(p.suggestedStyle());
		refreshButtonStates();
	}

	private void toggleEditMode() {
		editMode = !editMode;
		if (editMode) {
			syncEditFieldsFromPlan();
		}
		refreshButtonStates();
	}

	private void syncEditFieldsFromPlan() {
		BuildPlan plan = state.parsedPlanOrNull();
		if (plan == null) {
			widthBox.setValue("9");
			depthBox.setValue("7");
			return;
		}
		widthBox.setValue(String.valueOf(plan.footprint().width()));
		depthBox.setValue(String.valueOf(plan.footprint().depth()));
		int rIdx = ROOF_CYCLE.indexOf(plan.roof().style().toLowerCase());
		roofIdx = rIdx >= 0 ? rIdx : 0;
		roofCycleBtn.setMessage(Component.literal(ROOF_CYCLE.get(roofIdx)));

		int sIdx = STYLE_CYCLE.indexOf(plan.style().toLowerCase());
		styleIdx = sIdx >= 0 ? sIdx : 0;
		styleCycleBtn.setMessage(Component.literal(STYLE_CYCLE.get(styleIdx)));
	}

	private void applyQuickEdits() {
		String planId = state.activePlanId();
		if (planId == null) {
			return;
		}
		int w = parseOr(widthBox.getValue(), 9);
		int d = parseOr(depthBox.getValue(), 7);
		AiBuilderClient.recompilePreview(planId, w, d, ROOF_CYCLE.get(roofIdx), STYLE_CYCLE.get(styleIdx));
	}

	private void refreshButtonStates() {
		boolean canConfirm = state.isPreviewReady() && !state.isBuilding();
		boolean canEdit = canConfirm && state.parsedPlanOrNull() != null;
		confirmBtn.active = canConfirm;
		regenBtn.active = !state.isPlanning() && !state.isBuilding();
		editBtn.active = canEdit;
		viewJsonBtn.active = !state.planJson().isBlank();
		cancelBtn.active = state.isPreviewReady() || state.isBuilding();
		planBtn.active = !state.isPlanning() && !state.isBuilding();
		scoutBtn.active = !state.isScouting() && !state.isBuilding();
		seedsBtn.active = !state.isSearchingSeeds() && !state.isBuilding();

		boolean showEditWidgets = editMode && canEdit;
		widthBox.visible = showEditWidgets;
		depthBox.visible = showEditWidgets;
		roofCycleBtn.visible = showEditWidgets;
		styleCycleBtn.visible = showEditWidgets;
		applyEditBtn.visible = showEditWidgets;

		List<PlotInfo> plots = state.scoutPlotsSnapshot();
		for (int i = 0; i < plotButtons.size(); i++) {
			Button b = plotButtons.get(i);
			if (i < plots.size()) {
				PlotInfo p = plots.get(i);
				b.visible = true;
				b.active = !state.isPlanning() && !state.isBuilding();
				String mark = p.id().equals(state.selectedPlotId()) ? "*" : "";
				b.setMessage(Component.literal(String.format("%s#%d (%d) %s", mark, p.rank(), p.score(), p.terrain())));
			} else {
				b.visible = false;
			}
		}
	}

	private String trimToWidth(String text, int maxPx) {
		if (text == null) return "";
		if (this.font.width(text) <= maxPx) return text;
		String ellipsis = "...";
		int target = Math.max(0, maxPx - this.font.width(ellipsis));
		return this.font.plainSubstrByWidth(text, target) + ellipsis;
	}

	private static int parseOr(String s, int fallback) {
		try {
			return Integer.parseInt(s.trim());
		} catch (NumberFormatException e) {
			return fallback;
		}
	}
}
