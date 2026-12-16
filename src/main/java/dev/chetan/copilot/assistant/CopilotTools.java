package dev.chetan.copilot.assistant;

import dev.chetan.copilot.knowledge.HybridSearch;
import dev.chetan.copilot.knowledge.Passage;
import dev.chetan.copilot.logs.LogLine;
import dev.chetan.copilot.logs.LogService;
import dev.chetan.copilot.payments.PaymentsClient;
import dev.chetan.copilot.payments.PaymentsClient.Payment;
import dev.chetan.copilot.payments.PaymentsClient.PaymentDetail;
import dev.chetan.copilot.payments.PaymentsClient.PaymentsException;
import dev.chetan.copilot.payments.PaymentsClient.Reconciliation;
import dev.chetan.copilot.safety.Redactor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static java.util.stream.Collectors.joining;

/**
 * What the model may do: look things up. One instance is made for each question and works with the rights of the person
 * who asked. There is no tool that changes anything, so no prompt, however clever, can make the copilot do so.
 */
class CopilotTools {

    static final int PASSAGES = 6;

    /** Payment data as the model sees it: no customer, no payee name, and only the end of the account number. */
    record PaymentFacts(String source, UUID paymentId, String channel, String amountGbp, String state,
                        String isoStatus, String reasonCode, String reason, Integer fraudScore, String payeeSortCode,
                        String payeeAccount, String referenceWrittenByCustomer, Instant createdAt) {

        static PaymentFacts of(Payment p) {
            return new PaymentFacts("payment:" + p.id(), p.id(), p.channel(), p.amount(), p.state(), p.isoStatus(),
                    p.reasonCode(), p.reason(), p.fraudScore(), p.creditorSortCode(),
                    Redactor.mask(p.creditorAccountNumber()),
                    p.reference() == null ? null : Redactor.redact(p.reference()), p.createdAt());
        }
    }

    private final PaymentsClient.Access payments;
    private final HybridSearch search;
    private final LogService logs;
    private final JsonMapper json;
    private final Evidence evidence;

    CopilotTools(PaymentsClient.Access payments, HybridSearch search, LogService logs, JsonMapper json,
                 Evidence evidence) {
        this.payments = payments;
        this.search = search;
        this.logs = logs;
        this.json = json;
        this.evidence = evidence;
    }

    @Tool(description = """
            Look up one payment: its state, reason code, fraud score and the timeline of everything that happened to \
            it, with the runbook passages for that state or reason. Use this first whenever a question gives a \
            payment id.""")
    String getPayment(@ToolParam(description = "The payment id, a UUID") String paymentId) {
        return run("getPayment", paymentId, () -> {
            UUID id = uuid(paymentId);
            PaymentDetail detail = payments.payment(id);
            Object facts = cite("payment:" + id, "Payment " + id,
                    Map.of("payment", PaymentFacts.of(detail.payment()), "timeline", detail.timeline()));
            return Map.of("payment", facts, "runbooks", guidance(detail.payment()));
        });
    }

    @Tool(description = """
            List recent payments, newest first, when no payment id is known or to see whether several payments have \
            the same problem. It covers only the latest 100 payments. All filters are optional.""")
    String findPayments(
            @ToolParam(required = false, description = "FRAUD_CHECK, CLEARING, NEEDS_INVESTIGATION, COMPLETED or REJECTED") String state,
            @ToolParam(required = false, description = "Rejection reason code, for example TM01") String reasonCode,
            @ToolParam(required = false, description = "Text in the payment reference, for example an order number") String reference) {
        String input = Stream.of(state, reasonCode, reference).filter(f -> !blank(f)).collect(joining(", "));
        return run("findPayments", input, () -> {
            List<Payment> all = payments.latest();
            List<PaymentFacts> matching = all.stream()
                    .filter(p -> blank(state) || state.equalsIgnoreCase(p.state()))
                    .filter(p -> blank(reasonCode) || reasonCode.equalsIgnoreCase(p.reasonCode()))
                    .filter(p -> blank(reference) || p.reference() != null && p.reference().toLowerCase(Locale.ROOT)
                            .contains(reference.toLowerCase(Locale.ROOT)))
                    .map(PaymentFacts::of).toList();
            List<PaymentFacts> shown = matching.stream().limit(15).toList();
            shown.forEach(p -> evidence.addSource(p.source(), "Payment " + p.paymentId(), json.writeValueAsString(p)));
            return cite("payment-list", "Recent payments" + (input.isEmpty() ? "" : " (" + input + ")"), Map.of("matching", matching.size(),
                    "searched", all.size(), "payments", shown));
        });
    }

    @Tool(description = """
            The latest reconciliation runs and any breaks they found. Breaks are differences between the ledger, the \
            payments and the clearing scheme.""")
    String getReconciliation() {
        return run("getReconciliation", "", () -> {
            List<Reconciliation> runs = payments.reconciliations().stream().limit(5).toList();
            return cite("reconciliation", "Latest reconciliation runs", Map.of("runs", runs));
        });
    }

    @Tool(description = """
            Search the runbooks: how the platform works, what each state and reason code means, what staff should do \
            and what they must not do.""")
    String searchRunbooks(@ToolParam(description = "What to look for, in a few words") String query) {
        return run("searchRunbooks", query, () -> {
            return Map.of("passages", runbooks(query, PASSAGES));
        });
    }

    @Tool(description = """
            Search warnings and errors that the bank's services logged, to find a technical cause. Each result is a \
            kind of problem with the number of times it was logged.""")
    String searchLogs(@ToolParam(description = "What to look for, for example 'cannot connect to Kafka'") String query,
                      @ToolParam(required = false, description = "How many hours back to look, 24 if left out") Integer hours) {
        return run("searchLogs", query, () -> {
            int period = hours == null ? 24 : Math.clamp(hours, 1, 168);
            List<LogService.Problem> problems = logs.problems(query, Duration.ofHours(period), 5);
            problems.forEach(p -> evidence.addSource(p.source(), p.level() + " in " + p.service(),
                    json.writeValueAsString(p)));
            return Map.of("hoursSearched", period, "problems", problems);
        });
    }

    @Tool(description = """
            The log lines that mention one payment, and the warnings, errors, starts and stops of all services around \
            the time of that payment. Use it when a payment timed out or is stuck.""")
    String getLogsForPayment(@ToolParam(description = "The payment id, a UUID") String paymentId) {
        return run("getLogsForPayment", paymentId, () -> {
            UUID id = uuid(paymentId);
            Instant created = payments.payment(id).payment().createdAt();
            List<LogLine> own = logs.mentioning(id);
            List<LogLine> around = logs.events(created.minusSeconds(600), created.plusSeconds(600));
            return cite("logs:" + id, "Logs around payment " + id, Map.of("mentioningThePayment", own,
                    "problemsStartsAndStopsWithin10Minutes", around));
        });
    }

    /** Sent without being asked for, so that a warning such as "never release the money" cannot be missed. */
    private List<?> guidance(Payment p) {
        return p.reasonCode() != null ? runbooks(p.reasonCode() + " " + p.reason(), 3)
                : p.state().equals("NEEDS_INVESTIGATION") ? runbooks("needs investigation, release the money", 3)
                : List.of();
    }

    private List<?> runbooks(String query, int limit) {
        List<Passage> passages = search.search(HybridSearch.Kind.RUNBOOK, query, limit);
        evidence.addPassages(passages);
        return passages.stream().map(p -> Map.of("source", p.source(), "text", p.text())).toList();
    }

    private Object cite(String source, String title, Map<String, ?> facts) {
        String text = json.writeValueAsString(facts);
        evidence.addSource(source, title, text);
        return Map.of("source", source, "facts", facts);
    }

    /** A failed lookup is an answer too: the model is told what went wrong and can say so. */
    private String run(String tool, String input, Supplier<Object> lookup) {
        try {
            String result = json.writeValueAsString(lookup.get());
            evidence.addToolCall(tool, input, true);
            return result;
        } catch (PaymentsException | IllegalArgumentException e) {
            evidence.addToolCall(tool, input, false);
            return json.writeValueAsString(Map.of("error", e.getMessage()));
        }
    }

    private static UUID uuid(String text) {
        try {
            return UUID.fromString(text.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("This is not a payment id. A payment id is a UUID");
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
