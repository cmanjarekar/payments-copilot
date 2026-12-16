package dev.chetan.copilot.knowledge;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Searches by meaning and by keyword, and merges the two rankings (reciprocal rank fusion). Embeddings find "the money left twice" in a text
 * about duplicate payments, but are poor with codes such as TM01, which keyword search finds exactly.
 */
@Service
public class HybridSearch {

    public enum Kind {
        RUNBOOK, LOG
    }

    private static final int CANDIDATES = 20;
    // Both were chosen with the tuning questions of RetrievalEvalIT, and are reported on the held-out ones
    private static final int RRF_K = 5;
    private static final double KEYWORD_WEIGHT = 0.75;
    private static final Pattern ID = Pattern.compile("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    private final VectorStore vectors;
    private final JdbcClient jdbc;
    private final JsonMapper json;

    HybridSearch(VectorStore vectors, JdbcClient jdbc, JsonMapper json) {
        this.vectors = vectors;
        this.jdbc = jdbc;
        this.json = json;
    }

    public List<Passage> search(Kind kind, String query, int limit) {
        query = withoutIds(query);
        Map<String, Passage> found = new LinkedHashMap<>();
        Map<String, Double> scores = new HashMap<>();
        rank(byMeaning(kind, query, CANDIDATES), 1, found, scores);
        rank(byKeyword(kind, query, CANDIDATES), KEYWORD_WEIGHT, found, scores);
        return found.values().stream()
                .sorted((a, b) -> Double.compare(scores.get(b.id()), scores.get(a.id())))
                .limit(limit).toList();
    }

    private static void rank(List<Passage> ranking, double weight, Map<String, Passage> found,
                             Map<String, Double> scores) {
        for (int i = 0; i < ranking.size(); i++) {
            Passage p = ranking.get(i);
            found.putIfAbsent(p.id(), p);
            scores.merge(p.id(), weight / (RRF_K + i + 1), Double::sum);
        }
    }

    /** A payment id has no meaning to search for, and 36 random characters hide the words around it. */
    private static String withoutIds(String query) {
        String words = ID.matcher(query).replaceAll(" ").strip();
        return words.isEmpty() ? query : words;
    }

    List<Passage> byMeaning(Kind kind, String query, int limit) {
        return vectors.similaritySearch(SearchRequest.builder().query(query).topK(limit)
                        .filterExpression("kind == '" + kind.name() + "'").build()).stream()
                .map(HybridSearch::toPassage).toList();
    }

    /** Any of the words may match; the more there are and the closer together, the higher the rank. */
    List<Passage> byKeyword(Kind kind, String query, int limit) {
        return jdbc.sql("""
                        SELECT id, content, metadata::text AS metadata FROM vector_store,
                            (SELECT replace(plainto_tsquery('english', :query)::text, '&', '|')::tsquery AS words) q
                        WHERE search @@ q.words AND metadata ->> 'kind' = :kind
                        ORDER BY ts_rank_cd(search, q.words, 1) DESC, id LIMIT :limit""")
                .param("query", query).param("kind", kind.name()).param("limit", limit)
                .query((rs, n) -> {
                    JsonNode meta = json.readTree(rs.getString("metadata"));
                    return new Passage(rs.getString("id"), meta.path("source").asString(),
                            meta.path("title").asString(), rs.getString("content"));
                }).list();
    }

    private static Passage toPassage(Document d) {
        return new Passage(d.getId(), (String) d.getMetadata().get("source"), (String) d.getMetadata().get("title"),
                d.getText());
    }
}
