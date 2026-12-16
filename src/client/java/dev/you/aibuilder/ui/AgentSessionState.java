package dev.you.aibuilder.ui;

import dev.you.aibuilder.net.AiBuilderPackets.PlotInfo;
import dev.you.aibuilder.net.AiBuilderPackets.SeedEntryDto;
import dev.you.aibuilder.place.PendingPreviewStore.StepSummary;
import dev.you.aibuilder.plan.BuildPlan;
import dev.you.aibuilder.plan.PlanSchema;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java client session model driving {@link AgentScreen} and {@link ProgressHud}.
 */
public final class AgentSessionState {
	public enum StepStatus {
		PENDING,
		IN_PROGRESS,
		DONE,
		FAILED,
		CANCELLED
	}

	public static final class StepEntry {
		private final String label;
		private final int blockCount;
		private StepStatus status;

		public StepEntry(String label, int blockCount, StepStatus status) {
			this.label = label;
			this.blockCount = blockCount;
			this.status = status;
		}

		public String label() {
			return label;
		}

		public int blockCount() {
			return blockCount;
		}

		public StepStatus status() {
			return status;
		}

		public String marker() {
			return switch (status) {
				case PENDING -> "[ ]";
				case IN_PROGRESS -> "[*]";
				case DONE -> "[x]";
				case FAILED, CANCELLED -> "[!]";
			};
		}
	}

	private String lastPrompt = "cozy cabin";
	private String activePlanId;
	private String planName = "";
	private String planJson = "";
	private String statusText = "Enter a house description to plan.";
	private boolean planning = false;
	private boolean previewReady = false;
	private boolean building = false;
	private int blocksPlaced = 0;
	private int blocksTotal = 0;
	private long terminalStateTimestampMs = 0L;
	private final List<StepEntry> steps = new ArrayList<>();
	private final List<PlotInfo> scoutPlots = new ArrayList<>();
	private final List<SeedEntryDto> seedResults = new ArrayList<>();
	private String selectedPlotId = "";
	private boolean scouting = false;
	private boolean searchingSeeds = false;
	private boolean autocompleteEnabled = true;
	private String autocompleteScope = "Section";
	private String activeSuggestionLabel = "";
	private String inferredIntentLabel = "";
	private long autocompleteNoticeTimestampMs = 0L;
	private int targetWidth = 15;
	private int targetDepth = 13;
	private int sizePresetIdx = 1; // 0=Small, 1=Medium, 2=Large
	private final List<ChatEntry> chatEntries = new ArrayList<>();
	private boolean chatBusy = false;

	public record ChatEntry(boolean user, String text) {
	}

	public synchronized void onPlanningStarted(String prompt, String status) {
		this.lastPrompt = prompt == null ? "" : prompt;
		this.planning = true;
		this.previewReady = false;
		this.building = false;
		this.activePlanId = null;
		this.statusText = status == null || status.isBlank() ? "Planning..." : status;
		this.steps.clear();
		this.blocksPlaced = 0;
		this.blocksTotal = 0;
		this.terminalStateTimestampMs = 0L;
	}

	public synchronized void onPreviewReceived(
			String planId,
			List<StepSummary> summaries,
			String planJson,
			String statusNote,
			int totalBlocks) {
		this.activePlanId = planId;
		this.planning = false;
		this.previewReady = true;
		this.building = false;
		this.planJson = planJson == null ? "" : planJson;
		this.planName = parsePlanName(this.planJson, planId);
		this.blocksPlaced = 0;
		this.blocksTotal = totalBlocks;
		this.terminalStateTimestampMs = 0L;
		this.statusText = (statusNote == null || statusNote.isBlank())
				? String.format("Preview ready (%d blocks)", totalBlocks)
				: statusNote;

		this.steps.clear();
		for (StepSummary s : summaries) {
			this.steps.add(new StepEntry(s.label(), s.blockCount(), StepStatus.PENDING));
		}
	}

	public synchronized void onConfirmSent() {
		if (activePlanId == null) {
			return;
		}
		this.previewReady = false;
		this.building = true;
		this.statusText = "Building " + planName + "...";
		this.terminalStateTimestampMs = 0L;
	}

	public synchronized void onProgressEvent(
			String planId,
			String eventType,
			int stepIndex,
			int placed,
			int total,
			String status) {
		if ("PLANNING_STATUS".equals(eventType)) {
			this.planning = true;
			this.statusText = status;
			return;
		}
		if (planId != null && !planId.isEmpty() && activePlanId != null && !planId.equals(activePlanId)) {
			return;
		}
		this.blocksPlaced = placed;
		this.blocksTotal = total;
		if (status != null && !status.isBlank()) {
			this.statusText = status;
		}

		switch (eventType) {
			case "STEP_STARTED" -> {
				this.building = true;
				if (stepIndex >= 0 && stepIndex < steps.size()) {
					for (int i = 0; i < stepIndex; i++) {
						if (steps.get(i).status == StepStatus.IN_PROGRESS || steps.get(i).status == StepStatus.PENDING) {
							steps.get(i).status = StepStatus.DONE;
						}
					}
					steps.get(stepIndex).status = StepStatus.IN_PROGRESS;
				}
			}
			case "STEP_DONE" -> {
				if (stepIndex >= 0 && stepIndex < steps.size()) {
					steps.get(stepIndex).status = StepStatus.DONE;
				}
			}
			case "STEP_FAILED" -> {
				if (stepIndex >= 0 && stepIndex < steps.size()) {
					steps.get(stepIndex).status = StepStatus.FAILED;
				}
			}
			case "BUILD_DONE" -> {
				this.building = false;
				this.previewReady = false;
				this.terminalStateTimestampMs = System.currentTimeMillis();
				for (StepEntry entry : steps) {
					if (entry.status != StepStatus.FAILED && entry.status != StepStatus.CANCELLED) {
						entry.status = StepStatus.DONE;
					}
				}
			}
			case "BUILD_CANCELLED" -> {
				this.building = false;
				this.previewReady = false;
				this.terminalStateTimestampMs = System.currentTimeMillis();
				for (StepEntry entry : steps) {
					if (entry.status == StepStatus.IN_PROGRESS || entry.status == StepStatus.PENDING) {
						entry.status = StepStatus.CANCELLED;
					}
				}
			}
			default -> {
			}
		}
	}

	public synchronized void onPreviewCleared(String planId) {
		if (planId == null || planId.isEmpty() || planId.equals(activePlanId)) {
			this.previewReady = false;
			if (!this.building) {
				this.statusText = "Preview cleared.";
			}
		}
	}

	public synchronized void onScoutStarted(int radius) {
		this.scouting = true;
		this.statusText = "Scouting within " + radius + " blocks...";
	}

	public synchronized void onScoutResult(String note, List<PlotInfo> plots) {
		this.scouting = false;
		this.scoutPlots.clear();
		if (plots != null) {
			this.scoutPlots.addAll(plots);
		}
		this.selectedPlotId = plots != null && !plots.isEmpty() ? plots.getFirst().id() : "";
		if (note != null && !note.isBlank()) {
			this.statusText = note;
		}
	}

	public synchronized void selectPlot(String plotId) {
		this.selectedPlotId = plotId == null ? "" : plotId;
		for (PlotInfo p : scoutPlots) {
			if (p.id().equals(this.selectedPlotId)) {
				this.lastPrompt = p.suggestedStyle();
				this.statusText = "Selected #" + p.rank() + " (" + p.summary() + ")";
				break;
			}
		}
	}

	public synchronized String selectedPlotId() {
		return selectedPlotId;
	}

	public synchronized boolean isScouting() {
		return scouting;
	}

	public synchronized List<PlotInfo> scoutPlotsSnapshot() {
		return List.copyOf(scoutPlots);
	}

	public synchronized void onSeedSearchStarted(String query) {
		this.searchingSeeds = true;
		this.seedResults.clear();
		this.statusText = "Searching seeds for '" + query + "'...";
	}

	public synchronized void onSeedSearchResult(String status, boolean done, List<SeedEntryDto> results) {
		this.searchingSeeds = !done;
		if (results != null && !results.isEmpty()) {
			this.seedResults.clear();
			this.seedResults.addAll(results);
		}
		if (status != null && !status.isBlank()) {
			this.statusText = status;
		}
	}

	public synchronized boolean isSearchingSeeds() {
		return searchingSeeds;
	}

	public synchronized List<SeedEntryDto> seedResultsSnapshot() {
		return List.copyOf(seedResults);
	}

	public synchronized void reset() {
		this.activePlanId = null;
		this.planName = "";
		this.planJson = "";
		this.planning = false;
		this.scouting = false;
		this.searchingSeeds = false;
		this.previewReady = false;
		this.building = false;
		this.blocksPlaced = 0;
		this.blocksTotal = 0;
		this.terminalStateTimestampMs = 0L;
		this.selectedPlotId = "";
		this.statusText = "Enter a house description to plan.";
		this.steps.clear();
		this.scoutPlots.clear();
		this.seedResults.clear();
		this.activeSuggestionLabel = "";
		this.inferredIntentLabel = "";
		this.autocompleteNoticeTimestampMs = 0L;
		this.chatEntries.clear();
		this.chatBusy = false;
	}

	public synchronized int targetWidth() {
		return targetWidth;
	}

	public synchronized int targetDepth() {
		return targetDepth;
	}

	public synchronized int sizePresetIdx() {
		return sizePresetIdx;
	}

	public synchronized void setTargetDimensions(int w, int d) {
		this.targetWidth = Math.max(5, Math.min(31, w));
		this.targetDepth = Math.max(5, Math.min(31, d));
	}

	public synchronized void applySizePreset(int idx) {
		this.sizePresetIdx = Math.max(0, Math.min(2, idx));
		switch (this.sizePresetIdx) {
			case 0 -> {
				this.targetWidth = 9;
				this.targetDepth = 7;
			}
			case 2 -> {
				this.targetWidth = 19;
				this.targetDepth = 15;
			}
			default -> {
				this.targetWidth = 15;
				this.targetDepth = 13;
			}
		}
	}

	public synchronized void onChatMessageSent(String text) {
		if (text == null || text.isBlank()) return;
		chatEntries.add(new ChatEntry(true, text));
		trimChat();
		chatBusy = true;
	}

	public synchronized void onChatResponseReceived(String reply) {
		chatBusy = false;
		if (reply != null && !reply.isBlank()) {
			chatEntries.add(new ChatEntry(false, reply));
			trimChat();
		}
	}

	public synchronized boolean isChatBusy() {
		return chatBusy;
	}

	public synchronized List<ChatEntry> chatEntriesSnapshot() {
		return List.copyOf(chatEntries);
	}

	private void trimChat() {
		while (chatEntries.size() > 40) {
			chatEntries.removeFirst();
		}
	}

	public synchronized void updateAutocomplete(
			boolean enabled,
			String scopeName,
			String suggestionLabel,
			String intentLabel,
			boolean touchNoticeTimestamp) {
		this.autocompleteEnabled = enabled;
		this.autocompleteScope = scopeName == null ? "Section" : scopeName;
		this.activeSuggestionLabel = suggestionLabel == null ? "" : suggestionLabel;
		this.inferredIntentLabel = intentLabel == null ? "" : intentLabel;
		if (touchNoticeTimestamp) {
			this.autocompleteNoticeTimestampMs = System.currentTimeMillis();
		}
	}

	public synchronized String inferredIntentLabel() {
		return inferredIntentLabel;
	}

	public synchronized boolean isAutocompleteEnabled() {
		return autocompleteEnabled;
	}

	public synchronized String autocompleteScope() {
		return autocompleteScope;
	}

	public synchronized String activeSuggestionLabel() {
		return activeSuggestionLabel;
	}

	public synchronized boolean shouldShowAutocompleteHud(long nowMs) {
		if (!activeSuggestionLabel.isEmpty()) {
			return true;
		}
		return autocompleteNoticeTimestampMs > 0L && (nowMs - autocompleteNoticeTimestampMs) < 2500L;
	}

	public synchronized String lastPrompt() {
		return lastPrompt;
	}

	public synchronized String activePlanId() {
		return activePlanId;
	}

	public synchronized String planName() {
		return planName;
	}

	public synchronized String planJson() {
		return planJson;
	}

	public synchronized String statusText() {
		return statusText;
	}

	public synchronized boolean isPlanning() {
		return planning;
	}

	public synchronized boolean isPreviewReady() {
		return previewReady;
	}

	public synchronized boolean isBuilding() {
		return building;
	}

	public synchronized int blocksPlaced() {
		return blocksPlaced;
	}

	public synchronized int blocksTotal() {
		return blocksTotal;
	}

	public synchronized List<StepEntry> stepsSnapshot() {
		List<StepEntry> copy = new ArrayList<>(steps.size());
		for (StepEntry e : steps) {
			copy.add(new StepEntry(e.label, e.blockCount, e.status));
		}
		return List.copyOf(copy);
	}

	public synchronized boolean shouldShowHud(long nowMs) {
		if (planning || previewReady || building) {
			return true;
		}
		return terminalStateTimestampMs > 0 && (nowMs - terminalStateTimestampMs) < 5000L;
	}

	public synchronized BuildPlan parsedPlanOrNull() {
		if (planJson == null || planJson.isBlank()) {
			return null;
		}
		try {
			return PlanSchema.fromJson(planJson);
		} catch (Exception e) {
			return null;
		}
	}

	private static String parsePlanName(String json, String fallback) {
		if (json == null || json.isBlank()) {
			return fallback == null ? "" : fallback;
		}
		try {
			BuildPlan plan = PlanSchema.fromJson(json);
			return (plan != null && plan.name() != null && !plan.name().isBlank()) ? plan.name() : fallback;
		} catch (Exception e) {
			return fallback == null ? "" : fallback;
		}
	}
}
