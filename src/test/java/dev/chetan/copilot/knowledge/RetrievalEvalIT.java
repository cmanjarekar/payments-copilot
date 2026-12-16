package dev.chetan.copilot.knowledge;

import dev.chetan.copilot.IntegrationTest;
import dev.chetan.copilot.knowledge.HybridSearch.Kind;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Measures how often search finds the right runbook section, with real embeddings. The model can only be as good as what
 * it is given, so this is checked in every build. It needs no API key.
 */
class RetrievalEvalIT extends IntegrationTest {

    private static final int SHOWN = 6; // what the model gets with each question

    record Case(String question, List<String> expected) {
    }

    record Score(double first, double four, double shown, double mrr) {
    }

    @Autowired
    HybridSearch search;

    @Test
    void theRightSectionIsFound() throws Exception {
        Map<String, BiFunction<String, Integer, List<Passage>>> methods = new LinkedHashMap<>();
        methods.put("Meaning only (vectors)", (q, n) -> search.byMeaning(Kind.RUNBOOK, q, n));
        methods.put("Keywords only", (q, n) -> search.byKeyword(Kind.RUNBOOK, q, n));
        methods.put("Both, merged", (q, n) -> search.search(Kind.RUNBOOK, q, n));

        StringBuilder report = new StringBuilder();
        Map<String, Double> shown = new LinkedHashMap<>();
        for (String set : List.of("tuning", "heldout")) {
            List<Case> cases = load(set);
            StringBuilder misses = new StringBuilder();
            report.append("""
                    ## %s: %d questions

                    | Search | Right section first | In the first 4 | In the %d shown | MRR |
                    |---|---|---|---|---|
                    """.formatted(set, cases.size(), SHOWN));
            methods.forEach((name, method) -> {
                Score s = score(name, cases, method, misses);
                shown.put(set + name, s.shown());
                report.append("| %s | %.0f%% | %.0f%% | %.0f%% | %.2f |\n".formatted(name, 100 * s.first(), 100 * s.four(), 100 * s.shown(),
                        s.mrr()));
            });
            report.append("\nRight section not shown:\n").append(misses).append('\n');
        }
        Files.writeString(Path.of("target/retrieval-report.md"), report);
        System.out.println(report);

        assertThat(shown.get("tuningBoth, merged")).isGreaterThanOrEqualTo(0.85);
        assertThat(shown.get("heldoutBoth, merged")).isGreaterThanOrEqualTo(0.85);
    }

    private static List<Case> load(String name) throws Exception {
        return new ClassPathResource("evals/retrieval-" + name + ".txt").getContentAsString(StandardCharsets.UTF_8)
                .lines().filter(l -> !l.isBlank() && !l.startsWith("#")).map(l -> l.split("\\s*\\|\\s*"))
                .map(p -> new Case(p[0], List.of(p[1].split(",\\s*")))).toList();
    }

    private static Score score(String name, List<Case> cases, BiFunction<String, Integer, List<Passage>> method,
                               StringBuilder misses) {
        int first = 0;
        int four = 0;
        int shown = 0;
        double reciprocal = 0;
        for (Case c : cases) {
            List<String> found = method.apply(c.question(), 20).stream().map(Passage::source).toList();
            int rank = 1;
            while (rank <= found.size() && !c.expected().contains(found.get(rank - 1))) {
                rank++;
            }
            boolean missing = rank > found.size();
            first += rank == 1 && !missing ? 1 : 0;
            four += rank <= 4 && !missing ? 1 : 0;
            shown += rank <= SHOWN && !missing ? 1 : 0;
            reciprocal += missing ? 0 : 1.0 / rank;
            if (missing || rank > SHOWN) {
                misses.append("- ").append(name).append(": ").append(c.question()).append(" (")
                        .append(missing ? "not found" : "place " + rank).append(")\n");
            }
        }
        return new Score((double) first / cases.size(), (double) four / cases.size(),
                (double) shown / cases.size(), reciprocal / cases.size());
    }
}
