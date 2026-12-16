package dev.chetan.copilot.logs;

import java.time.Instant;

public record LogLine(String service, Instant at, String level, String logger, String message) {

    boolean isProblem() {
        return level.equals("WARN") || level.equals("ERROR");
    }
}
