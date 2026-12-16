package dev.chetan.copilot.knowledge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Brings the index up to date when the application starts. Only new and changed sections are embedded again. */
@Component
class RunbookLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RunbookLoader.class);

    private final ResourcePatternResolver resources;
    private final VectorStore vectors;
    private final JdbcClient jdbc;

    RunbookLoader(ResourcePatternResolver resources, VectorStore vectors, JdbcClient jdbc) {
        this.resources = resources;
        this.vectors = vectors;
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Map<String, String> indexed = new HashMap<>();
        jdbc.sql("SELECT id::text, content FROM vector_store WHERE metadata ->> 'kind' = 'RUNBOOK'")
                .query(rs -> {
                    indexed.put(rs.getString(1), rs.getString(2));
                });
        List<Document> changed = new ArrayList<>();
        for (Resource file : resources.getResources("classpath:runbooks/*.md")) {
            for (RunbookSplitter.Section s : RunbookSplitter.split(file.getFilename(),
                    file.getContentAsString(StandardCharsets.UTF_8))) {
                String id = UUID.nameUUIDFromBytes(s.source().getBytes(StandardCharsets.UTF_8)).toString();
                if (!s.text().equals(indexed.remove(id))) {
                    changed.add(new Document(id, s.text(), Map.of("kind", HybridSearch.Kind.RUNBOOK.name(),
                            "source", s.source(), "title", s.title())));
                }
            }
        }
        if (!changed.isEmpty()) {
            vectors.add(changed);
        }
        if (!indexed.isEmpty()) {
            vectors.delete(List.copyOf(indexed.keySet())); // sections that no longer exist
        }
        // Loads the embedding model now. Otherwise the first person to ask would wait for it, up to half a minute
        vectors.similaritySearch("warm up");
        log.info("Runbooks: {} sections indexed, {} removed", changed.size(), indexed.size());
    }
}
