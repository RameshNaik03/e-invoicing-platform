package dev.rameshnaik.einvoice.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.TestPdfs;
import dev.rameshnaik.einvoice.ai.AiAssistant;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/** The default: AI help is off, there is no AI client at all, and nothing can be sent anywhere. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class AiSwitchedOffIT {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectProvider<AiAssistant> assistant;

    @BeforeEach
    void setUp() {
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
        jdbc.update("DELETE FROM invoice_draft");
        jdbc.update("DELETE FROM invoice");
    }

    @Test
    void thereIsNoAiClientAndTheScreensHideTheButtons() throws Exception {
        assertEquals(null, assistant.getIfAvailable());
        assertEquals("{\"aiEnabled\":false}", new ApiClient(port).get(ApiClient.UPLOADER, "/api/settings").body());
    }

    @Test
    void readingAPdfWithAiIsRefused() throws Exception {
        HttpResponse<String> answer = new ApiClient(port).uploadBytes(ApiClient.UPLOADER, "/api/drafts",
                "plain-invoice.pdf", TestPdfs.plain(TestPdfs.PLAIN_PAGE));

        assertEquals(503, answer.statusCode());
        assertEquals("{\"message\":\"AI help is switched off on this server.\"}", answer.body());
    }
}
