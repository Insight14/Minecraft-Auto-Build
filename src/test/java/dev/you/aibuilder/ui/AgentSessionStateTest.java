package dev.you.aibuilder.ui;

import dev.you.aibuilder.place.PendingPreviewStore.StepSummary;
import dev.you.aibuilder.plan.PlanSchema;
import dev.you.aibuilder.plan.TemplateLibrary;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentSessionStateTest {
	@Test
	void transitionsThroughPlanPreviewBuildStepsAndMidBuildCancel() {
		AgentSessionState state = new AgentSessionState();
		String cottageJson = PlanSchema.toJson(TemplateLibrary.get("cottage").orElseThrow());

		state.onPlanningStarted("cozy cottage", "Planning...");
		assertTrue(state.isPlanning());
		assertTrue(state.shouldShowHud(1000L));

		state.onPreviewReceived(
				"plan-7",
				List.of(new StepSummary("Foundation", 20), new StepSummary("Walls", 30), new StepSummary("Roof", 25)),
				cottageJson,
				"Preview ready",
				75);
		assertFalse(state.isPlanning());
		assertTrue(state.isPreviewReady());
		assertEquals("Cozy Cottage", state.planName());
		assertEquals(3, state.stepsSnapshot().size());

		state.onConfirmSent();
		assertFalse(state.isPreviewReady());
		assertTrue(state.isBuilding());

		state.onProgressEvent("plan-7", "STEP_STARTED", 0, 0, 75, "Building: Foundation");
		assertEquals(AgentSessionState.StepStatus.IN_PROGRESS, state.stepsSnapshot().get(0).status());

		state.onProgressEvent("plan-7", "STEP_DONE", 0, 20, 75, "Completed: Foundation");
		state.onProgressEvent("plan-7", "STEP_STARTED", 1, 20, 75, "Building: Walls");
		assertEquals(AgentSessionState.StepStatus.DONE, state.stepsSnapshot().get(0).status());
		assertEquals(AgentSessionState.StepStatus.IN_PROGRESS, state.stepsSnapshot().get(1).status());

		state.onProgressEvent("plan-7", "BUILD_CANCELLED", 1, 35, 75, "Build cancelled");
		assertFalse(state.isBuilding());
		assertEquals(AgentSessionState.StepStatus.DONE, state.stepsSnapshot().get(0).status());
		assertEquals(AgentSessionState.StepStatus.CANCELLED, state.stepsSnapshot().get(1).status());
		assertEquals(AgentSessionState.StepStatus.CANCELLED, state.stepsSnapshot().get(2).status());
	}
}
