package dev.chetan.copilot.safety;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RedactorTest {

    @Test
    void personalDataIsRemoved() {
        assertThat(Redactor.redact("Card 4111 1111 1111 1111, account 12345678, sort code 20-00-00"))
                .isEqualTo("Card [card number], account [account number], sort code [sort code]");
        assertThat(Redactor.redact("Mail jo.bloggs@example.co.uk about GB29 NWBK 6016 1331 9268 19"))
                .isEqualTo("Mail [email] about [iban]");
    }

    @Test
    void paymentIdsAmountsAndDatesStay() {
        String text = "Payment 12345678-1234-4234-8234-123456789012 of £12,345.67 (12345.67) on 2026-12-16 failed with AM04";
        assertThat(Redactor.redact(text)).isEqualTo(text);
        assertThat(Redactor.redact("order 1234567890123")).isEqualTo("order 1234567890123"); // fails the card check digit
    }
}
