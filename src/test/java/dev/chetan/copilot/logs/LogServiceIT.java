package dev.chetan.copilot.logs;

import dev.chetan.copilot.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LogServiceIT extends IntegrationTest {

    @Autowired
    LogService logs;
    @Autowired
    LogFolderReader reader;
    @Autowired
    JdbcClient jdbc;

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    @BeforeEach
    void empty() {
        jdbc.sql("DELETE FROM log_lines").update();
        jdbc.sql("DELETE FROM log_patterns").update();
        jdbc.sql("DELETE FROM log_files").update();
        jdbc.sql("DELETE FROM vector_store WHERE metadata ->> 'kind' = 'LOG'").update();
    }

    @Test
    void repeatedProblemsAreIndexedOnceAndCounted() {
        for (int i = 0; i < 50; i++) {
            logs.store(List.of(line(i, "WARN", "Could not publish outbox messages, will retry: timeout after " + i)));
        }
        logs.store(List.of(line(60, "ERROR", "Connection to account store refused for 12345678"),
                line(61, "INFO", "Payment accepted")));

        List<LogService.Problem> found = logs.problems("cannot send messages to Kafka", Duration.ofHours(1), 5);
        assertThat(found).hasSize(2);
        assertThat(found.getFirst().seen()).isEqualTo(50);
        assertThat(found.getFirst().lastSeen()).isEqualTo(now.plusMillis(49));
        assertThat(found.getLast().example()).contains("[account number]");
        assertThat(logs.problems("anything", Duration.ZERO, 5)).isEmpty(); // none is that recent
    }

    @Test
    void aFileIsFollowedWithoutReadingALineTwice(@TempDir Path folder) throws Exception {
        UUID payment = UUID.randomUUID();
        Path file = folder.resolve("payments-platform.log");
        Files.writeString(file, text(1, "Payment " + payment + " FRAUD_CHECK -> REJECTED") + "\n" + text(2, "half a li"));
        reader.readNew(file);
        assertThat(logs.mentioning(payment)).hasSize(1);

        Files.writeString(file, "ne about " + payment + "\n", StandardOpenOption.APPEND);
        reader.readNew(file);
        reader.readNew(file);
        assertThat(logs.mentioning(payment)).extracting(LogLine::message)
                .containsExactly("Payment " + payment + " FRAUD_CHECK -> REJECTED", "half a line about " + payment);

        Files.writeString(file, text(3, "New file, " + payment) + "\n"); // shorter: the service was started again
        reader.readNew(file);
        assertThat(logs.mentioning(payment)).hasSize(3);
    }

    @Test
    void aShutdownIsVisibleBetweenRepeatedWarnings() {
        for (int i = 0; i < 100; i++) {
            logs.store(List.of(line(i, "WARN", "Broker " + i + " is not available")));
        }
        logs.store(List.of(line(200, "INFO", "Commencing graceful shutdown. Waiting for active requests to complete"),
                line(201, "INFO", "ProducerConfig values")));
        assertThat(logs.events(now, now.plusSeconds(1))).extracting(LogLine::message).containsExactly(
                "Broker 0 is not available", "Commencing graceful shutdown. Waiting for active requests to complete");
    }

    private LogLine line(int millis, String level, String message) {
        return new LogLine("payments-platform", now.plusMillis(millis), level, "OutboxPublisher", message);
    }

    private String text(int millis, String message) {
        return now.plusMillis(millis) + "  INFO 1 --- [payments-platform] [main] d.c.Saga : " + message;
    }
}
