package dev.chetan.copilot;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.springframework.util.StringUtils;

import java.time.Instant;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;

/** Payments in the exact shape that the payments platform returns them. */
public final class PaymentStubs {

    private PaymentStubs() {
    }

    public static void payment(WireMockServer server, String id, String amount, String state, String reasonCode,
                               String reason, Integer fraudScore, String reference, Instant createdAt) {
        String payment = """
                {"id":"%s","channel":"ONLINE_BANKING","customerId":"alice","creditorName":"Pat Example",
                 "creditorSortCode":"200000","creditorAccountNumber":"55779911","amount":"%s","reference":"%s",
                 "state":"%s","isoStatus":"%s","reasonCode":%s,"reason":%s,"fraudScore":%s,"createdAt":"%s"}"""
                .formatted(id, amount, reference, state, state.equals("REJECTED") ? "RJCT" : "ACSP",
                        quoted(reasonCode), quoted(reason), fraudScore, createdAt);
        server.stubFor(get("/bank/ops/payments/" + id).willReturn(okJson("""
                {"payment":%s,"timeline":[{"state":"FRAUD_CHECK","detail":"Funds reserved","at":"%s"},
                 {"state":"%s","detail":%s,"at":"%s"}]}""".formatted(payment, createdAt, state,
                quoted(StringUtils.hasText(reason) ? reason : "Sent to the clearing scheme"),
                createdAt.plusSeconds(120)))));
        server.stubFor(get("/bank/ops/payments").willReturn(okJson("[" + payment + "]")));
    }

    private static String quoted(String s) {
        return s == null ? "null" : "\"" + s + "\"";
    }
}
