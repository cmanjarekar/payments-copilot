package dev.chetan.copilot;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

/** Real PostgreSQL with pgvector and real embeddings. The payments platform is a stub. */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class IntegrationTest {

    /** Shared by all test classes and removed by Testcontainers when the tests end. */
    static final PostgreSQLContainer DATABASE = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));
    protected static final WireMockServer PAYMENTS = new WireMockServer(options().dynamicPort());

    static {
        DATABASE.start();
        PAYMENTS.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
        registry.add("copilot.payments-url", PAYMENTS::baseUrl);
        registry.add("copilot.logs-dir", () -> "target/no-logs");
    }

    @BeforeEach
    void resetPayments() {
        PAYMENTS.resetAll();
        PAYMENTS.stubFor(get(urlPathMatching("/bank/ops/payments/.*")).atPriority(10)
                .willReturn(aResponse().withStatus(404)));
        PAYMENTS.stubFor(get("/bank/ops/payments").atPriority(10).willReturn(okJson("[]")));
        PAYMENTS.stubFor(get("/bank/ops/reconciliations").atPriority(10).willReturn(okJson("[]")));
    }
}
