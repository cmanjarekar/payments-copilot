package dev.chetan.copilot.logs;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LogParserTest {

    @Test
    void readsComposeOutputAndKeepsStackTracesTogether() {
        List<LogLine> lines = LogParser.parse("payments-platform", """
                payments-platform-1  |   .   ____          _
                payments-platform-1  | 2026-12-16T10:00:00.123Z  INFO 1 --- [payments-platform] [main] d.c.o.Application : Started Application in 5 seconds
                payments-platform-1  | 2026-12-16T10:00:01.000Z ERROR 1 --- [payments-platform] [virtual-7] d.c.o.SagaTimeoutJob                     : Could not time out payment 1
                payments-platform-1  | java.lang.IllegalStateException: broken
                payments-platform-1  | \tat dev.chetan.Something(Something.java:1)
                """);
        assertThat(lines).hasSize(2);
        assertThat(lines.getFirst()).isEqualTo(new LogLine("payments-platform",
                Instant.parse("2026-12-16T10:00:00.123Z"), "INFO", "d.c.o.Application",
                "Started Application in 5 seconds"));
        assertThat(lines.getLast().message()).startsWith("Could not time out payment 1\njava.lang.IllegalStateException")
                .endsWith("at dev.chetan.Something(Something.java:1)");
    }

    @Test
    void repeatsOfOneProblemHaveTheSamePattern() {
        assertThat(pattern("Payment 3f1c2d4e-0000-4000-8000-000000000001 failed after 120 ms"))
                .isEqualTo(pattern("Payment aaaaaaaa-0000-4000-8000-000000000002 failed after 7 ms"))
                .isNotEqualTo(pattern("Payment aaaaaaaa-0000-4000-8000-000000000002 was lost after 7 ms"));
    }

    private static String pattern(String message) {
        return LogParser.pattern(new LogLine("s", Instant.EPOCH, "WARN", "L", message));
    }
}
