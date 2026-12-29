package dev.rameshnaik.einvoice.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.TestPdfs;
import dev.rameshnaik.einvoice.persistence.CompanyRepository;
import dev.rameshnaik.einvoice.service.DemoMode;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What visitors can and cannot do in the demo: sample invoices and fixed comments, no files and no free text. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test_demo",
        "spring.flyway.default-schema=integration_test_demo",
        "app.demo.enabled=true",
        "app.demo.password=" + DemoModeIT.DEMO_PASSWORD,
        "app.demo.samples-per-hour=" + DemoSamplesIT.LIMIT})
class DemoSamplesIT {

    static final int LIMIT = 4;

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private DemoMode demoMode;

    @Autowired
    private JsonMapper json;

    private ApiClient api;

    @BeforeEach
    void setUp() {
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
        demoMode.run(null);
        jdbc.update("DELETE FROM invoice_draft");
        jdbc.update("DELETE FROM invoice");
        api = new ApiClient(port);
    }

    @Test
    void nobodyCanUploadAFile() throws Exception {
        for (String user : List.of(ApiClient.UPLOADER, ApiClient.UPLOADER_AND_APPROVER)) {
            for (String sample : List.of("valid.xml", "valid-zugferd.pdf")) {
                HttpResponse<String> refused = api.upload(user, sample);
                assertEquals(403, refused.statusCode());
                assertTrue(refused.body().contains("files cannot be uploaded"), refused.body());
            }
        }
        assertEquals(0, invoices());
    }

    @Test
    void draftsAreRefusedAndAnOldOneIsNotShown() throws Exception {
        byte[] pdf = TestPdfs.plain(TestPdfs.PLAIN_PAGE);
        assertRefused(api.uploadBytes(ApiClient.UPLOADER, "/api/drafts", "plain.pdf", pdf));

        UUID old = UUID.randomUUID();
        jdbc.update("INSERT INTO invoice_draft (id, status, file_sha256, original_file, extracted, model, created_by, "
                + "created_at, company_id) VALUES (?, 'OPEN', 'x', ?, '{}', 'test', ?, now(), ?)", old, pdf,
                ApiClient.UPLOADER, CompanyRepository.DEFAULT_COMPANY);
        String path = "/api/drafts/" + old;
        assertRefused(api.get(ApiClient.UPLOADER, path));
        assertRefused(api.get(ApiClient.UPLOADER, path + "/file"));
        assertRefused(api.post(ApiClient.UPLOADER, path + "/confirm", "{}"));
        assertRefused(api.post(ApiClient.UPLOADER, path + "/discard", null));
    }

    @Test
    void eachKindBecomesANormalInvoiceWithItsOwnNumber() throws Exception {
        JsonNode correct = created("CORRECT");
        assertEquals("READY_FOR_APPROVAL", correct.get("status").asString());
        assertEquals(DemoMode.UPLOADER, correct.get("uploadedBy").asString());
        assertTrue(correct.get("number").asString().matches("DEMO-\\d{8}-[0-9A-F]{10}"), correct.toString());

        JsonNode wrongVat = created("WRONG_VAT");
        assertEquals("NEEDS_REVIEW", wrongVat.get("status").asString());
        assertEquals("BR-CO-17", wrongVat.get("findings").get(0).get("code").asString());

        JsonNode missing = created("MISSING_FIELDS");
        assertEquals("NEEDS_REVIEW", missing.get("status").asString());
        assertEquals(2, missing.get("findings").size());

        // The next visitor clicks the same button: a new invoice, not "already uploaded" and not a duplicate.
        JsonNode again = created("CORRECT");
        assertNotEquals(correct.get("number").asString(), again.get("number").asString());
        assertEquals(0, again.get("findings").size());

        String history = demoGet("/api/invoices/" + wrongVat.get("id").asString() + "/history").body();
        assertTrue(history.contains("INVOICE_UPLOADED") && history.contains("Demo sample: wrong vat"), history);
        String file = demoGet("/api/invoices/" + correct.get("id").asString() + "/file").body();
        assertTrue(file.contains("<cbc:ID>" + correct.get("number").asString() + "</cbc:ID>"));
    }

    @Test
    void onlyTheDemoUploaderCreatesSamplesAndOnlyKnownOnes() throws Exception {
        String body = "{\"kind\":\"CORRECT\"}";
        assertEquals(403, api.post(ApiClient.UPLOADER, "/api/demo/invoices", body).statusCode());
        assertEquals(403, api.post(DemoMode.APPROVER, DemoModeIT.DEMO_PASSWORD, "/api/demo/invoices", body).statusCode());
        assertEquals(400, create("SOMETHING_ELSE").statusCode());
        assertEquals(400, api.post(DemoMode.UPLOADER, DemoModeIT.DEMO_PASSWORD, "/api/demo/invoices", "{}").statusCode());
        assertEquals(0, invoices());
    }

    @Test
    void theHourlyLimitHoldsForClicksAtTheSameMomentAndEndsAfterAnHour() throws Exception {
        List<CompletableFuture<HttpResponse<String>>> clicks = new ArrayList<>();
        for (int i = 0; i < LIMIT + 3; i++) {
            clicks.add(api.postAsync(DemoMode.UPLOADER, DemoModeIT.DEMO_PASSWORD, "/api/demo/invoices",
                    "{\"kind\":\"CORRECT\"}"));
        }
        List<Integer> answers = clicks.stream().map(click -> click.join().statusCode()).sorted().toList();
        assertEquals(List.of(201, 201, 201, 201, 429, 429, 429), answers);

        jdbc.update("UPDATE invoice SET uploaded_at = now() - interval '50 minutes'");
        HttpResponse<String> refused = create("CORRECT");
        assertEquals(429, refused.statusCode());
        assertTrue(refused.body().contains("The demo can create 4 sample invoices per hour, for all visitors together. "
                + "Try again in 10 minutes."), refused.body());
        long retryAfter = Long.parseLong(refused.headers().firstValue("Retry-After").orElseThrow());
        assertTrue(retryAfter > 540 && retryAfter <= 601, "Retry-After " + retryAfter);

        jdbc.update("UPDATE invoice SET uploaded_at = now() - interval '61 minutes'");
        assertEquals(201, create("CORRECT").statusCode());
    }

    @Test
    void decisionsTakeOnlyTheFixedTexts() throws Exception {
        String correct = "/api/invoices/" + created("CORRECT").get("id").asString();
        HttpResponse<String> freeText = decide(correct + "/approve", "{\"comment\":\"Call me: 0170 1234567\"}");
        assertEquals(400, freeText.statusCode());
        assertTrue(freeText.body().contains("choose one of these texts: Checked with the supplier;"), freeText.body());
        assertEquals(400, decide(correct + "/reject", "{\"reason\":\"Free text\"}").statusCode());
        assertEquals(400, decide(correct + "/reject", "{\"reason\":\"Checked with the supplier\"}").statusCode(),
                "a text for approving is no reason to reject");
        assertEquals(400, decide(correct + "/reject", null).statusCode());
        assertEquals(200, decide(correct + "/approve", null).statusCode(), "no comment is still fine");

        String wrongVat = "/api/invoices/" + created("WRONG_VAT").get("id").asString();
        assertEquals(400, decide(wrongVat + "/approve", null).statusCode(), "problems still need a comment");
        HttpResponse<String> rejected = decide(wrongVat + "/reject", "{\"reason\":\" Wrong VAT amount \"}");
        assertEquals(200, rejected.statusCode(), rejected.body());
        assertEquals("Wrong VAT amount", json.readTree(rejected.body()).get("decisionComment").asString());

        String missing = "/api/invoices/" + created("MISSING_FIELDS").get("id").asString();
        assertEquals(200, decide(missing + "/approve", "{\"comment\":\"Checked with the supplier\"}").statusCode());
    }

    @Test
    void theScreensGetTheFixedTexts() throws Exception {
        JsonNode demo = json.readTree(api.getWithoutLogin("/api/demo").body());
        assertEquals(DemoMode.APPROVE_COMMENTS.size(), demo.get("approveComments").size());
        assertEquals("Wrong VAT amount", demo.get("rejectReasons").get(0).asString());
    }

    private JsonNode created(String kind) {
        HttpResponse<String> answer = create(kind);
        assertEquals(201, answer.statusCode(), answer.body());
        return json.readTree(answer.body());
    }

    private HttpResponse<String> create(String kind) {
        return api.post(DemoMode.UPLOADER, DemoModeIT.DEMO_PASSWORD, "/api/demo/invoices",
                "{\"kind\":\"" + kind + "\"}");
    }

    private HttpResponse<String> decide(String path, String body) {
        return api.post(DemoMode.APPROVER, DemoModeIT.DEMO_PASSWORD, path, body);
    }

    private HttpResponse<String> demoGet(String path) throws Exception {
        return api.get(DemoMode.APPROVER, DemoModeIT.DEMO_PASSWORD, path);
    }

    private static void assertRefused(HttpResponse<String> answer) {
        assertEquals(403, answer.statusCode(), answer.body());
        assertTrue(answer.body().contains("This is a public demo"), answer.body());
    }

    private int invoices() {
        return jdbc.queryForObject("SELECT count(*) FROM invoice", Integer.class);
    }
}
