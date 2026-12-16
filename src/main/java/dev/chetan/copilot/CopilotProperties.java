package dev.chetan.copilot;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

@ConfigurationProperties("copilot")
public record CopilotProperties(String model, String effort, int maxTokens, String paymentsUrl, Path logsDir,
                                int questionsPerHour) {
}
