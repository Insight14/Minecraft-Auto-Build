package dev.you.aibuilder.llm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;

/**
 * Append-only summary logger writing LLM call timings and outcomes to {@code logs/aibuilder.log}.
 */
public final class LlmLog {
	private final Path logPath;

	public LlmLog() {
		this(Path.of("logs", "aibuilder.log"));
	}

	public LlmLog(Path logPath) {
		this.logPath = logPath;
	}

	public synchronized void log(String operation, String model, long durationMs, String outcome, String detail) {
		try {
			Path parent = logPath.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			String safeDetail = detail == null ? "" : detail.replace('\n', ' ').replace('\r', ' ');
			if (safeDetail.length() > 300) {
				safeDetail = safeDetail.substring(0, 300) + "...";
			}
			String line = String.format(
					"%s op=%s model=%s durationMs=%d outcome=%s detail=\"%s\"%n",
					Instant.now(), operation, model, durationMs, outcome, safeDetail);
			Files.writeString(logPath, line, StandardCharsets.UTF_8,
					StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException ignored) {
			// Logging failure must never break gameplay
		}
	}
}
