package dev.chetan.copilot.assistant;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AnswerCheckTest {

    private static final String ID = "3f1c2d4e-0000-4000-8000-000000000001";

    private final Evidence evidence = new Evidence("Why did " + ID + " fail?");

    AnswerCheckTest() {
        evidence.addSource("payment:" + ID, "Payment", "{\"amountGbp\":\"1200.00\",\"reasonCode\":\"TM01\"}");
    }

    @Test
    void factsFromTheEvidencePass() {
        var checked = check("Payment " + ID + " of £1,200 was rejected with TM01.", "payment:" + ID);
        assertThat(checked.answered()).isTrue();
        assertThat(checked.warnings()).isEmpty();
        assertThat(checked.sources()).hasSize(1);
    }

    @Test
    void inventedFactsAreFlagged() {
        var checked = check("Payment 99999999-0000-4000-8000-000000000001 of £200.00 failed with AM04.", "payment:" + ID);
        assertThat(checked.warnings()).hasSize(3)
                .anyMatch(w -> w.contains("99999999-")).anyMatch(w -> w.contains("£200.00"))
                .anyMatch(w -> w.contains("AM04"));
    }

    @Test
    void inventedSourcesAreRemovedAndAnAnswerWithoutAnyIsWithheld() {
        assertThat(check("TM01.", "payment:" + ID, "made-up#source").warnings()).hasSize(1);
        var withheld = check("Trust me.", "made-up#source");
        assertThat(withheld.answered()).isFalse();
        assertThat(withheld.answer()).isEqualTo(AnswerCheck.WITHHELD);
    }

    private AnswerCheck.Checked check(String answer, String... sources) {
        return AnswerCheck.check(new Draft(true, answer, List.of(), List.of(sources)), evidence);
    }
}
