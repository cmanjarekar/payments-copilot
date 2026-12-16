package dev.chetan.copilot.payments;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import dev.chetan.copilot.CopilotProperties;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The payments platform's operations API. Calls carry the access token of the person who asks, so the copilot can never
 * see more than that person could see without it. Only GET requests exist here.
 */
@Component
public class PaymentsClient {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payment(UUID id, String channel, String creditorSortCode, String creditorAccountNumber,
                          String amount, String reference, String state, String isoStatus, String reasonCode,
                          String reason, Integer fraudScore, Instant createdAt) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Event(String state, String detail, Instant at) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PaymentDetail(Payment payment, List<Event> timeline) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Break(String check, String reference, Long expectedMinor, Long actualMinor, String detail) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Reconciliation(UUID id, Instant startedAt, String triggeredBy, int breakCount, List<Break> breaks) {
    }

    /** The message is written to be shown to the model and to staff. */
    public static class PaymentsException extends RuntimeException {
        PaymentsException(String message) {
            super(message);
        }
    }

    /** The API as one person sees it. */
    public interface Access {

        PaymentDetail payment(UUID id);

        /** The latest 100 payments, newest first. */
        List<Payment> latest();

        /** The latest 20 runs, newest first. */
        List<Reconciliation> reconciliations();
    }

    private final RestClient http;

    PaymentsClient(RestClient.Builder builder, CopilotProperties properties) {
        this.http = builder.baseUrl(properties.paymentsUrl()).build();
    }

    public Access as(String accessToken) {
        return new Access() {
            @Override
            public PaymentDetail payment(UUID id) {
                return get("/bank/ops/payments/" + id, new ParameterizedTypeReference<>() {
                });
            }

            @Override
            public List<Payment> latest() {
                return get("/bank/ops/payments", new ParameterizedTypeReference<>() {
                });
            }

            @Override
            public List<Reconciliation> reconciliations() {
                return get("/bank/ops/reconciliations", new ParameterizedTypeReference<>() {
                });
            }

            private <T> T get(String path, ParameterizedTypeReference<T> type) {
                return explained(() -> http.get().uri(path).headers(h -> h.setBearerAuth(accessToken))
                        .retrieve().body(type));
            }
        };
    }

    private static <T> T explained(Supplier<T> call) {
        try {
            return call.get();
        } catch (HttpClientErrorException.NotFound e) {
            throw new PaymentsException("The payments platform has no payment with this id");
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden e) {
            throw new PaymentsException("The payments platform refused access. The person may need to sign in again");
        } catch (HttpClientErrorException.TooManyRequests e) {
            throw new PaymentsException("The payments platform is limiting requests. Try again in a minute");
        } catch (RestClientException e) {
            throw new PaymentsException("The payments platform cannot be reached at the moment");
        }
    }
}
