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
 * IDE-style AI Builder screen: natural-language prompt with quick clear, pre-plan size controls,
 * scouted plot picker, streaming step list, preview controls, chatbot shortcut, and inventory kit helpers.
 */
public final class AgentScreen extends Screen {
	private static final int PANEL_WIDTH = 432;
	private static final int PANEL_HEIGHT = 316;
	private static final List<String> ROOF_CYCLE = List.of("gable", "hip", "shed", "flat", "leaf_cone", "leaf_dome", "leaf_umbrella");
	private static final List<String> STYLE_CYCLE = List.of("rustic", "medieval", "modern");
	private static final List<String> SIZE_LABELS = List.of("S", "M", "L");

	private final AgentSessionState state;

	private EditBox promptBox;
	private EditBox widthBox;
	private EditBox depthBox;
	private Button clearPromptBtn;
	private Button planBtn;
	private Button scoutBtn;
	private Button seedsBtn;
	private Button chatBtn;
	private Button sizePresetBtn;
	private Button sizeWMinusBtn;
	private Button sizeWPlusBtn;
	private Button sizeDMinusBtn;
	private Button sizeDPlusBtn;
	private Button confirmBtn;
	private Button regenBtn;
	private Button editBtn;
	private Button cancelBtn;
	private Button undoBtn;
	private Button applyEditBtn;
	private Button roofCycleBtn;
	private Button styleCycleBtn;
	private Button viewJsonBtn;
	private Button giveBlocksBtn;
	private Button clearInvBtn;
	private final List<Button> plotButtons = new ArrayList<>();

	private boolean editMode = false;
	private boolean showJson = false;
	private boolean armedClearInv = false;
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

		// Row 1: Prompt Box + [X] Clear + [Plan] [Scout] [Seeds] [Chat]
		int row1Y = top + 24;
		promptBox = new EditBox(this.font, left + 12, row1Y, PANEL_WIDTH - 232, 20, Component.literal("Build or seed prompt"));
		promptBox.setMaxLength(200);
		promptBox.setValue(state.lastPrompt());
		addRenderableWidget(promptBox);

		clearPromptBtn = Button.builder(Component.literal("X"), btn -> {
			promptBox.setValue("");
			setFocused(promptBox);
		}).bounds(left + PANEL_WIDTH - 218, row1Y, 20, 20).build();
		planBtn = Button.builder(Component.literal("Plan"), btn -> submitPrompt())
				.bounds(left + PANEL_WIDTH - 194, row1Y, 42, 20)
				.build();
		scoutBtn = Button.builder(Component.literal("Scout"), btn -> AiBuilderClient.requestScout(96))
				.bounds(left + PANEL_WIDTH - 148, row1Y, 46, 20)
				.build();
		seedsBtn = Button.builder(Component.literal("Seeds"), btn -> submitSeedSearch())
				.bounds(left + PANEL_WIDTH - 98, row1Y, 44, 20)
				.build();
		chatBtn = Button.builder(Component.literal("Chat"), btn -> {
			if (this.minecraft != null) {
				this.minecraft.setScreen(new ChatbotScreen(state));
			}
		}).bounds(left + PANEL_WIDTH - 50, row1Y, 38, 20).build();
		addRenderableWidget(clearPromptBtn);
		addRenderableWidget(planBtn);
		addRenderableWidget(scoutBtn);
		addRenderableWidget(seedsBtn);
		addRenderableWidget(chatBtn);

		// Row 2: Pre-Plan Size Metrics Bar
		int row2Y = top + 48;
		sizePresetBtn = Button.builder(Component.literal("Size: " + SIZE_LABELS.get(state.sizePresetIdx())), btn -> {
			int next = (state.sizePresetIdx() + 1) % SIZE_LABELS.size();
			state.applySizePreset(next);
			btn.setMessage(Component.literal("Size: " + SIZE_LABELS.get(state.sizePresetIdx())));
		}).bounds(left + 12, row2Y, 56, 18).build();

		sizeWMinusBtn = Button.builder(Component.literal("-"), btn ->
				state.setTargetDimensions(state.targetWidth() - 2, state.targetDepth()))
				.bounds(left + 96, row2Y, 18, 18).build();
		sizeWPlusBtn = Button.builder(Component.literal("+"), btn ->
				state.setTargetDimensions(state.targetWidth() + 2, state.targetDepth()))
				.bounds(left + 136, row2Y, 18, 18).build();

		sizeDMinusBtn = Button.builder(Component.literal("-"), btn ->
				state.setTargetDimensions(state.targetWidth(), state.targetDepth() - 2))
				.bounds(left + 186, row2Y, 18, 18).build();
		sizeDPlusBtn = Button.builder(Component.literal("+"), btn ->
				state.setTargetDimensions(state.targetWidth(), state.targetDepth() + 2))
				.bounds(left + 226, row2Y, 18, 18).build();

		giveBlocksBtn = Button.builder(Component.literal("Give Blocks"), btn -> {
			armedClearInv = false;
			updateClearInvLabel();
			AiBuilderClient.sendInventoryAction("give_used_blocks");
		}).bounds(left + PANEL_WIDTH - 178, row2Y, 80, 18).build();
		clearInvBtn = Button.builder(Component.literal("Clear Inv"), btn -> {
			if (!armedClearInv) {
				armedClearInv = true;
				updateClearInvLabel();
			} else {
				armedClearInv = false;
				updateClearInvLabel();
				AiBuilderClient.sendInventoryAction("clear_inventory");
			}
		}).bounds(left + PANEL_WIDTH - 94, row2Y, 82, 18).build();

		addRenderableWidget(sizePresetBtn);
		addRenderableWidget(sizeWMinusBtn);
		addRenderableWidget(sizeWPlusBtn);
		addRenderableWidget(sizeDMinusBtn);
		addRenderableWidget(sizeDPlusBtn);
		addRenderableWidget(giveBlocksBtn);
		addRenderableWidget(clearInvBtn);

		// Row 3: Build Preview Actions
		int btnY = top + 70;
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
				.bounds(left + 302, btnY, 118, 20)
				.build();

		addRenderableWidget(confirmBtn);
		addRenderableWidget(regenBtn);
		addRenderableWidget(editBtn);
		addRenderableWidget(viewJsonBtn);
		addRenderableWidget(cancelBtn);
		addRenderableWidget(undoBtn);

		// Optional inline preview edit bar (Row 4)
		int editY = top + 96;
		widthBox = new EditBox(this.font, left + 48, editY, 34, 18, Component.literal("Width"));
		widthBox.setMaxLength(2);
		depthBox = new EditBox(this.font, left + 122, editY, 34, 18, Component.literal("Depth"));
		depthBox.setMaxLength(2);

		roofCycleBtn = Button.builder(Component.literal("gable"), btn -> {
			roofIdx = (roofIdx + 1) % ROOF_CYCLE.size();
			btn.setMessage(Component.literal(ROOF_CYCLE.get(roofIdx)));
		}).bounds(left + 162, editY, 72, 18).build();

		styleCycleBtn = Button.builder(Component.literal("rustic"), btn -> {
			styleIdx = (styleIdx + 1) % STYLE_CYCLE.size();
			btn.setMessage(Component.literal(STYLE_CYCLE.get(styleIdx)));
		}).bounds(left + 238, editY, 64, 18).build();

		applyEditBtn = Button.builder(Component.literal("Recompile"), btn -> applyQuickEdits())
				.bounds(left + 306, editY, 114, 18)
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
					.bounds(left + 12 + (i * 138), top + PANEL_HEIGHT - 28, 134, 20)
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

		g.drawString(this.font, "Minecraft AI Builder  [K close | /chatbot]", left + 12, top + 9, 0xFF7CE89E, false);

		// Render Size values cleanly inside Row 2
		int sizeLabelY = top + 53;
		g.drawString(this.font, "W:", left + 80, sizeLabelY, 0xFFCCCCCC, false);
		g.drawString(this.font, String.valueOf(state.targetWidth()), left + 118, sizeLabelY, 0xFF7CE89E, false);
		g.drawString(this.font, "D:", left + 170, sizeLabelY, 0xFFCCCCCC, false);
		g.drawString(this.font, String.valueOf(state.targetDepth()), left + 208, sizeLabelY, 0xFF7CE89E, false);

		int statusY = editMode ? top + 120 : top + 98;
		if (editMode) {
			g.drawString(this.font, "W:", left + 34, top + 101, 0xFFCCCCCC, false);
			g.drawString(this.font, "D:", left + 108, top + 101, 0xFFCCCCCC, false);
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
		int listBottom = state.scoutPlotsSnapshot().isEmpty() ? (top + PANEL_HEIGHT - 12) : (top + PANEL_HEIGHT - 34);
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
		armedClearInv = false;
		updateClearInvLabel();
		AiBuilderClient.requestPlan(prompt, state.targetWidth(), state.targetDepth());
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
			widthBox.setValue(String.valueOf(state.targetWidth()));
			depthBox.setValue(String.valueOf(state.targetDepth()));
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
		int w = parseOr(widthBox.getValue(), state.targetWidth());
		int d = parseOr(depthBox.getValue(), state.targetDepth());
		state.setTargetDimensions(w, d);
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

	private void updateClearInvLabel() {
		clearInvBtn.setMessage(Component.literal(armedClearInv ? "Confirm Clear!" : "Clear Inv"));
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
