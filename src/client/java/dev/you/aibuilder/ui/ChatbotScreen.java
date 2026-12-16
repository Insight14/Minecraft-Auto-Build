package dev.you.aibuilder.ui;

import dev.you.aibuilder.AiBuilderClient;
import dev.you.aibuilder.ui.AgentSessionState.ChatEntry;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Interactive Minecraft-themed chatbot UI opened via {@code /chatbot} or Agent UI {@code [Chat]}.
 * Allows natural-language adjustments to either AI-generated builds or nearby user-built structures.
 */
public final class ChatbotScreen extends Screen {
	private static final int PANEL_WIDTH = 420;
	private static final int PANEL_HEIGHT = 290;

	private final AgentSessionState state;
	private EditBox inputBox;
	private Button sendBtn;
	private Button clearBtn;
	private Button undoBtn;
	private Button giveBlocksBtn;
	private Button clearInvBtn;
	private boolean armedClearInv = false;

	public ChatbotScreen(AgentSessionState state) {
		super(Component.literal("AI Builder Chatbot"));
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

		int inputY = top + PANEL_HEIGHT - 56;
		inputBox = new EditBox(this.font, left + 12, inputY, PANEL_WIDTH - 122, 20, Component.literal("Ask chatbot"));
		inputBox.setMaxLength(220);
		addRenderableWidget(inputBox);

		clearBtn = Button.builder(Component.literal("X"), btn -> {
			inputBox.setValue("");
			setFocused(inputBox);
		}).bounds(left + PANEL_WIDTH - 106, inputY, 22, 20).build();

		sendBtn = Button.builder(Component.literal("Send"), btn -> submitChat())
				.bounds(left + PANEL_WIDTH - 80, inputY, 68, 20)
				.build();

		int utilY = top + PANEL_HEIGHT - 30;
		undoBtn = Button.builder(Component.literal("Undo Edit"), btn -> AiBuilderClient.sendUndoRequest())
				.bounds(left + 12, utilY, 82, 20)
				.build();
		giveBlocksBtn = Button.builder(Component.literal("Give Blocks"), btn -> {
			armedClearInv = false;
			updateClearInvLabel();
			AiBuilderClient.sendInventoryAction("give_used_blocks");
		}).bounds(left + 98, utilY, 96, 20).build();
		clearInvBtn = Button.builder(Component.literal("Clear Inv"), btn -> {
			if (!armedClearInv) {
				armedClearInv = true;
				updateClearInvLabel();
			} else {
				armedClearInv = false;
				updateClearInvLabel();
				AiBuilderClient.sendInventoryAction("clear_inventory");
			}
		}).bounds(left + 198, utilY, 102, 20).build();
		Button backBtn = Button.builder(Component.literal("Agent UI"), btn -> {
			if (this.minecraft != null) {
				this.minecraft.setScreen(new AgentScreen(state));
			}
		}).bounds(left + PANEL_WIDTH - 96, utilY, 84, 20).build();

		addRenderableWidget(clearBtn);
		addRenderableWidget(sendBtn);
		addRenderableWidget(undoBtn);
		addRenderableWidget(giveBlocksBtn);
		addRenderableWidget(clearInvBtn);
		addRenderableWidget(backBtn);
		setInitialFocus(inputBox);
	}

	@Override
	public void tick() {
		super.tick();
		sendBtn.active = !state.isChatBusy();
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && inputBox.isFocused()) {
			submitChat();
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		int left = (this.width - PANEL_WIDTH) / 2;
		int top = (this.height - PANEL_HEIGHT) / 2;

		g.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xDC131820);
		g.renderOutline(left, top, PANEL_WIDTH, PANEL_HEIGHT, 0xFF3E6B52);

		super.render(g, mouseX, mouseY, partialTick);

		g.drawString(this.font, "MC AI Builder Chatbot  [/chatbot | ESC close]", left + 12, top + 10, 0xFF7CE89E, false);
		g.drawString(this.font,
				"Examples: \"move door east\" | \"replace oak_planks with spruce_planks\" | \"clear tall grass\"",
				left + 12, top + 24, 0xFF93A4B8, false);

		int logTop = top + 40;
		int logBottom = top + PANEL_HEIGHT - 64;
		g.fill(left + 10, logTop, left + PANEL_WIDTH - 10, logBottom, 0x800B0E14);
		g.renderOutline(left + 10, logTop, PANEL_WIDTH - 20, logBottom - logTop, 0xFF2B3844);

		List<ChatEntry> entries = state.chatEntriesSnapshot();
		List<RenderedLine> lines = new ArrayList<>();
		int maxTextW = PANEL_WIDTH - 32;
		if (entries.isEmpty()) {
			lines.add(new RenderedLine(Component.literal("Ask me to change the AI build OR modify nearby blocks around you.").getVisualOrderText(), 0xFFB8C4D4));
		} else {
			for (ChatEntry entry : entries) {
				String prefix = entry.user() ? "You: " : "AI: ";
				int color = entry.user() ? 0xFF77B7FF : 0xFF7CE89E;
				for (FormattedCharSequence seq : this.font.split(Component.literal(prefix + entry.text()), maxTextW)) {
					lines.add(new RenderedLine(seq, color));
				}
			}
		}
		if (state.isChatBusy()) {
			lines.add(new RenderedLine(Component.literal("AI: thinking...").getVisualOrderText(), 0xFFFFD866));
		}

		int maxLines = Math.max(1, (logBottom - logTop - 8) / 11);
		int startIdx = Math.max(0, lines.size() - maxLines);
		int y = logTop + 5;
		for (int i = startIdx; i < lines.size(); i++) {
			RenderedLine rl = lines.get(i);
			g.drawString(this.font, rl.seq(), left + 16, y, rl.color(), false);
			y += 11;
		}
	}

	private void submitChat() {
		String text = inputBox.getValue().trim();
		if (text.isEmpty() || state.isChatBusy()) {
			return;
		}
		armedClearInv = false;
		updateClearInvLabel();
		inputBox.setValue("");
		AiBuilderClient.sendChatMessage(text);
	}

	private void updateClearInvLabel() {
		clearInvBtn.setMessage(Component.literal(armedClearInv ? "Confirm Clear!" : "Clear Inv"));
	}

	private record RenderedLine(FormattedCharSequence seq, int color) {
	}
}
