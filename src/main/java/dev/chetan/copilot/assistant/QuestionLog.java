package dev.chetan.copilot.assistant;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

@Repository
class QuestionLog {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    QuestionLog(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    UUID save(String username, Assistant.Answer a) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO questions (id, username, question, outcome, answer, sources, warnings, tool_calls,
                            input_tokens, output_tokens, duration_ms) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, username, a.question(), a.outcome().name(), a.content().answer(),
                        json.writeValueAsString(a.content().sources().stream().map(Evidence.Source::id).toList()),
                        json.writeValueAsString(a.content().warnings()), json.writeValueAsString(a.toolCalls()),
                        a.inputTokens(), a.outputTokens(), a.took().toMillis())
                .update();
        return id;
    }

    int askedInTheLastHour(String username) {
        return jdbc.sql("SELECT count(*) FROM questions WHERE username = ? AND asked_at > now() - interval '1 hour'")
                .param(username).query(Integer.class).single();
    }

    /** Returns false if the question does not exist or belongs to someone else. */
    boolean rate(UUID id, String username, boolean helpful) {
        return jdbc.sql("UPDATE questions SET helpful = ? WHERE id = ? AND username = ?")
                .params(helpful, id, username).update() == 1;
    }
}
