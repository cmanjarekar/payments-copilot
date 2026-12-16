package dev.chetan.copilot.logs;

import dev.chetan.copilot.knowledge.HybridSearch;
import dev.chetan.copilot.knowledge.Passage;
import dev.chetan.copilot.safety.Redactor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class LogService {

    /** A kind of problem, and how often it was logged. */
    public record Problem(String source, String service, String level, String example, long seen, Instant firstSeen,
                          Instant lastSeen) {
    }

    private static final Duration KEEP = Duration.ofDays(7);

    private final JdbcClient jdbc;
    private final VectorStore vectors;
    private final HybridSearch search;

    LogService(JdbcClient jdbc, VectorStore vectors, HybridSearch search) {
        this.jdbc = jdbc;
        this.vectors = vectors;
        this.search = search;
    }

    /** Saves new lines. Warnings and errors are also indexed for search, once for each kind of problem. */
    @Transactional
    public int store(List<LogLine> lines) {
        int added = 0;
        List<Document> newPatterns = new ArrayList<>();
        Instant oldest = Instant.now().minus(KEEP);
        for (LogLine raw : lines) {
            if (raw.at().isBefore(oldest)) {
                continue;
            }
            LogLine line = new LogLine(raw.service(), raw.at(), raw.level(), raw.logger(),
                    Redactor.redact(raw.message()));
            int inserted = jdbc.sql("""
                            INSERT INTO log_lines (service, at, level, logger, message) VALUES (?, ?, ?, ?, ?)
                            ON CONFLICT DO NOTHING""")
                    .params(line.service(), Timestamp.from(line.at()), line.level(), line.logger(), line.message())
                    .update();
            added += inserted;
            if (inserted == 1 && line.isProblem()) {
                count(line).ifPresent(newPatterns::add);
            }
        }
        if (!newPatterns.isEmpty()) {
            vectors.add(newPatterns);
        }
        return added;
    }

    /** Returns a document to index if this kind of problem was not seen before. */
    private Optional<Document> count(LogLine line) {
        UUID id = UUID.nameUUIDFromBytes((line.service() + LogParser.pattern(line)).getBytes(StandardCharsets.UTF_8));
        boolean isNew = jdbc.sql("""
                        INSERT INTO log_patterns (id, service, level, example, seen, first_seen, last_seen)
                        VALUES (:id, :service, :level, :example, 1, :at, :at)
                        ON CONFLICT (id) DO UPDATE SET seen = log_patterns.seen + 1,
                            first_seen = least(log_patterns.first_seen, excluded.first_seen),
                            last_seen = greatest(log_patterns.last_seen, excluded.last_seen)
                        RETURNING seen = 1""")
                .param("id", id).param("service", line.service()).param("level", line.level())
                .param("example", line.logger() + ": " + line.message()).param("at", Timestamp.from(line.at()))
                .query(Boolean.class).single();
        if (!isNew) {
            return Optional.empty();
        }
        String title = line.level() + " in " + line.service();
        return Optional.of(new Document(id.toString(), title + " " + line.logger() + ": " + line.message(),
                Map.of("kind", HybridSearch.Kind.LOG.name(), "source", source(id), "title", title)));
    }

    /** Problems that match the question, most relevant first. */
    public List<Problem> problems(String query, Duration period, int limit) {
        Timestamp since = Timestamp.from(Instant.now().minus(period));
        List<Problem> problems = new ArrayList<>();
        for (Passage p : search.search(HybridSearch.Kind.LOG, query, 20)) {
            jdbc.sql("SELECT * FROM log_patterns WHERE id = ? AND last_seen >= ?")
                    .params(UUID.fromString(p.id()), since)
                    .query((rs, n) -> new Problem(p.source(), rs.getString("service"), rs.getString("level"),
                            rs.getString("example"), rs.getLong("seen"), rs.getTimestamp("first_seen").toInstant(),
                            rs.getTimestamp("last_seen").toInstant()))
                    .optional().filter(x -> problems.size() < limit).ifPresent(problems::add);
        }
        return problems;
    }

    /** Every line that mentions an id, oldest first. */
    public List<LogLine> mentioning(UUID id) {
        return jdbc.sql("""
                        SELECT service, at, level, logger, message FROM log_lines
                        WHERE message LIKE ? ORDER BY at, id LIMIT 30""")
                .param("%" + id + "%").query(LogService::line).list();
    }

    /** Problems, starts and stops of all services in a period. A line that repeats is listed only the first time. */
    public List<LogLine> events(Instant from, Instant to) {
        Set<String> seen = new HashSet<>();
        return jdbc.sql("""
                        SELECT service, at, level, logger, message FROM log_lines
                        WHERE at BETWEEN ? AND ? AND (level IN ('WARN', 'ERROR')
                            OR message LIKE 'Commencing graceful shutdown%' OR message LIKE 'Started %Application in %')
                        ORDER BY at, id LIMIT 1000""")
                .params(Timestamp.from(from), Timestamp.from(to)).query(LogService::line).list().stream()
                .filter(l -> !l.isProblem() || seen.add(l.service() + LogParser.pattern(l)))
                .limit(30).toList();
    }

    @Transactional
    public void removeOld() {
        Timestamp oldest = Timestamp.from(Instant.now().minus(KEEP));
        jdbc.sql("DELETE FROM log_lines WHERE at < ?").param(oldest).update();
        List<String> gone = jdbc.sql("DELETE FROM log_patterns WHERE last_seen < ? RETURNING id::text").param(oldest)
                .query(String.class).list();
        if (!gone.isEmpty()) {
            vectors.delete(gone);
        }
    }

    private static String source(UUID patternId) {
        return "log:" + patternId.toString().substring(0, 8);
    }

    private static LogLine line(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new LogLine(rs.getString(1), rs.getTimestamp(2).toInstant(), rs.getString(3), rs.getString(4),
                rs.getString(5));
    }
}
