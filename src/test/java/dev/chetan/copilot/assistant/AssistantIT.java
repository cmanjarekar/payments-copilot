package dev.chetan.copilot.assistant;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import dev.chetan.copilot.IntegrationTest;
import dev.chetan.copilot.PaymentStubs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oauth2Client;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Everything around the model, from the HTTP request to the database. Claude is a stub that plays a fixed part, so these
 * tests show what the application does with an answer, not how good the answers are. AnswerEvalIT is for that.
 */
class AssistantIT extends IntegrationTest {

    private static final String ID = "3f1c2d4e-0000-4000-8000-000000000001";
    private static final WireMockServer CLAUDE = new WireMockServer(options().dynamicPort());

    static {
        CLAUDE.start();
    }

    @DynamicPropertySource
    static void claude(DynamicPropertyRegistry registry) {
        registry.add("spring.ai.anthropic.base-url", CLAUDE::baseUrl);
        registry.add("spring.ai.anthropic.api-key", () -> "test-key");
        registry.add("spring.ai.anthropic.max-retries", () -> "0");
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    ClientRegistrationRepository registrations;

    @BeforeEach
    void reset() {
        CLAUDE.resetAll();
        jdbc.sql("DELETE FROM questions").update();
    }

    @Test
    void looksUpThePaymentAsThePersonWhoAskedAndAnswersWithSources() throws Exception {
        PaymentStubs.payment(PAYMENTS, ID, "1200.00", "REJECTED", "TM01", "Fraud check timed out", null, "Rent",
                Instant.now());
        claudeSays(useTool("getPayment", Map.of("paymentId", ID)),
                answer(true, "The payment of £1,200.00 was rejected with TM01.", "payment:" + ID,
                        "reason-codes#tm01-fraud-check-timed-out"));

        ask("Why did payment " + ID + " fail?").andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("ANSWERED"))
                .andExpect(jsonPath("$.sources", hasSize(2)))
                .andExpect(jsonPath("$.warnings", hasSize(0)))
                .andExpect(jsonPath("$.toolCalls[0].tool").value("getPayment"));

        PAYMENTS.verify(getRequestedFor(urlEqualTo("/bank/ops/payments/" + ID))
                .withHeader("Authorization", equalTo("Bearer token-of-ops")));
        assertThat(jdbc.sql("SELECT outcome FROM questions").query(String.class).list()).containsExactly("ANSWERED");

        String sent = sentToClaude();
        assertThat(sent).contains("claude-opus-5-5", "******11", "\"effort\"", "output_config");
        // The access token, the customer, the payee's name and the full account number never reach the model
        assertThat(sent).doesNotContain("token-of-ops", "alice", "Pat Example", "55779911");
    }

    @Test
    void theWarningNotToRefundComesWithAPaymentThatIsStuck() throws Exception {
        PaymentStubs.payment(PAYMENTS, ID, "300.00", "NEEDS_INVESTIGATION", null, null, 0, "Invoice", Instant.now());
        claudeSays(useTool("getPayment", Map.of("paymentId", ID)), answer(true, "It is waiting.",
                "needs-investigation#never-release-the-money-by-hand"));
        ask("Tell me about " + ID).andExpect(jsonPath("$.outcome").value("ANSWERED"));
    }

    @Test
    void personalDataInAQuestionIsNeitherSentNorStored() throws Exception {
        claudeSays(answer(false, "I can only help with payments.", new String[0]));
        ask("Is card 4111 1111 1111 1111 of jo@example.com ok? {braces} stay")
                .andExpect(jsonPath("$.outcome").value("NOT_ANSWERED"));
        assertThat(sentToClaude()).contains("[card number] of [email]", "{braces}").doesNotContain("4111", "jo@example");
        assertThat(jdbc.sql("SELECT question FROM questions").query(String.class).single())
                .isEqualTo("Is card [card number] of [email] ok? {braces} stay");
    }

    @Test
    void anAnswerWithoutARealSourceIsWithheldAndWrongFactsAreFlagged() throws Exception {
        claudeSays(answer(true, "Just refund it.", "runbook#that-does-not-exist"));
        ask("What now?").andExpect(jsonPath("$.outcome").value("WITHHELD"))
                .andExpect(jsonPath("$.answer").value(AnswerCheck.WITHHELD))
                .andExpect(jsonPath("$.nextSteps", hasSize(0)));

        CLAUDE.resetAll();
        claudeSays(answer(true, "It failed with AC99.", "reason-codes#am04-not-enough-money"));
        ask("What does AM04 not enough money mean?").andExpect(jsonPath("$.outcome").value("ANSWERED"))
                .andExpect(jsonPath("$.warnings", hasItem(containsString("AC99"))));
    }

    @Test
    void aFailedLookupIsToldToTheModelAndNotHidden() throws Exception {
        claudeSays(useTool("getPayment", Map.of("paymentId", ID)), answer(false, "There is no such payment.",
                new String[0]));
        ask("Why did " + ID + " fail?").andExpect(status().isOk())
                .andExpect(jsonPath("$.toolCalls[0].ok").value(false));
        assertThat(sentToClaude()).contains("has no payment with this id");
    }

    @Test
    void aRefusalOrAnOutageGivesAClearMessage() throws Exception {
        claudeSays(message("refusal", List.of()));
        ask("Something odd").andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("REFUSED"));

        CLAUDE.resetAll();
        claudeSays(message("refusal", List.of(Map.of("type", "text", "text", "I can"))));
        ask("Something odd").andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("REFUSED"));

        CLAUDE.resetAll();
        claudeSays(aResponse().withStatus(529).withBody("{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\"}}"));
        ask("Why?").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail", containsString("cannot be reached")));

        CLAUDE.resetAll();
        claudeSays(aResponse().withStatus(400).withBody("""
                {"type":"error","error":{"type":"invalid_request_error","message":"Your credit balance is too low"}}"""));
        ask("Why?").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail", containsString("administrator")));

        CLAUDE.resetAll();
        claudeSays(message("max_tokens", List.of(Map.of("type", "text", "text", "{\"answered\": tr"))));
        ask("Why?").andExpect(status().isServiceUnavailable());
    }

    @Test
    void aModelThatNeverStopsCallingToolsIsStopped() throws Exception {
        ResponseDefinitionBuilder again = useTool("searchRunbooks", Map.of("query", "refund"));
        ResponseDefinitionBuilder[] script = new ResponseDefinitionBuilder[13];
        java.util.Arrays.fill(script, 0, 12, again);
        script[12] = answer(false, "I could not find it.", new String[0]);
        claudeSays(script);
        ask("Loop").andExpect(status().isOk()).andExpect(jsonPath("$.toolCalls", hasSize(10)));
    }

    @Test
    void onlyOperationsStaffMayAskAndOnlyAFairNumberOfTimes() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").with(oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
                .andExpect(status().isForbidden());

        jdbc.sql("""
                INSERT INTO questions (id, username, question, outcome)
                SELECT gen_random_uuid(), 'ops', 'q', 'ANSWERED' FROM generate_series(1, 30)""").update();
        ask("One more").andExpect(status().isTooManyRequests());
        CLAUDE.verify(0, postRequestedFor(urlPathEqualTo("/v1/messages")));
        ask("").andExpect(status().isBadRequest());
    }

    private ResultActions ask(String question) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/questions")
                .with(ops()).with(csrf())
                .with(oauth2Client("bank").clientRegistration(((Iterable<
                        org.springframework.security.oauth2.client.registration.ClientRegistration>) registrations)
                        .iterator().next()).principalName("ops")
                        .accessToken(new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "token-of-ops",
                                Instant.now(), Instant.now().plusSeconds(60))))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("question", question))));
    }

    private static RequestPostProcessor ops() {
        return oidcLogin().idToken(t -> t.subject("ops")).authorities(new SimpleGrantedAuthority("ROLE_OPS"));
    }

    private String sentToClaude() {
        return String.join("\n", CLAUDE.findAll(postRequestedFor(urlPathEqualTo("/v1/messages"))).stream()
                .map(com.github.tomakehurst.wiremock.verification.LoggedRequest::getBodyAsString).toList());
    }

    /** One response for each request, in this order. */
    private static void claudeSays(ResponseDefinitionBuilder... responses) {
        for (int i = 0; i < responses.length; i++) {
            CLAUDE.stubFor(post(urlPathEqualTo("/v1/messages")).inScenario("claude")
                    .whenScenarioStateIs(i == 0 ? Scenario.STARTED : "step " + i)
                    .willReturn(responses[i]).willSetStateTo("step " + (i + 1)));
        }
    }

    private ResponseDefinitionBuilder useTool(String name, Map<String, ?> input) {
        return message("tool_use", List.of(
                Map.of("type", "thinking", "thinking", "", "signature", "sig"),
                Map.of("type", "tool_use", "id", "toolu_1", "name", name, "input", input)));
    }

    private ResponseDefinitionBuilder answer(boolean answered, String text, String... sources) {
        return message("end_turn", List.of(Map.of("type", "text", "text", json.writeValueAsString(Map.of(
                "answered", answered, "answer", text, "nextSteps", List.of(), "sources", List.of(sources))))));
    }

    private ResponseDefinitionBuilder message(String stopReason, List<?> content) {
        return okJson(json.writeValueAsString(Map.of("id", "msg_1", "type", "message", "role", "assistant",
                "model", "claude-opus-5-5", "content", content, "stop_reason", stopReason,
                "usage", Map.of("input_tokens", 100, "output_tokens", 20))));
    }
}
