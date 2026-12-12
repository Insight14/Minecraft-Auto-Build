package dev.you.aibuilder.llm;

/**
 * Checked exception thrown by {@link PlannerBackend} implementations on transport, timeout, or parse errors.
 */
public class PlannerException extends Exception {
	public PlannerException(String message) {
		super(message);
	}

	public PlannerException(String message, Throwable cause) {
		super(message, cause);
	}
}
