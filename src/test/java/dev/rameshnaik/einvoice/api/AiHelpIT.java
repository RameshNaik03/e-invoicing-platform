package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.api.ApiClient.APPROVER;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER_AND_APPROVER;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.TestPdfs;
import dev.rameshnaik.einvoice.ai.AiAssistant;
import dev.rameshnaik.einvoice.ai.FakeAssistant;
import dev.rameshnaik.einvoice.ai.InvoiceData;
import java.net.http.HttpResponse;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The AI features with a fake AI: what is sent, what is saved, and that a person stays in charge. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class AiHelpIT {

    @TestConfiguration
    static class WithFakeAi {
        @Bean
        AiAssistant fakeAssistant() {
            return new FakeAssistant();
        }
    }

    private static final byte[] PLAIN_PDF = TestPdfs.plain(TestPdfs.PLAIN_PAGE);

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AiAssistant assistant;

    @Autowired
    private JsonMapper json;

    private ApiClient api;
    private FakeAssistant fake;
    private OffsetDateTime testStart;

    @BeforeEach
    void setUp() {
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
        jdbc.update("DELETE FROM invoice_draft");
        jdbc.update("DELETE FROM invoice");
        api = new ApiClient(port);
        fake = (FakeAssistant) assistant;
        fake.reset();
        testStart = jdbc.queryForObject("SELECT now()", OffsetDateTime.class);
    }

    // --- Reading plain PDFs ---

    @Test
    void aPlainPdfIsRefusedByTheNormalUploadWithACodeTheScreenCanActOn() throws Exception {
        HttpResponse<String> upload = api.uploadBytes(UPLOADER, "/api/invoices", "plain.pdf", PLAIN_PDF);

        assertEquals(400, upload.statusCode());
        JsonNode body = json.readTree(upload.body());
        assertEquals("PDF_WITHOUT_INVOICE_DATA", body.get("code").asString());
        assertTrue(body.get("message").asString().startsWith("This PDF contains no ZUGFeRD, Factur-X or XRechnung"));
        assertTrue(fake.readPdfs.isEmpty(), "nothing goes to the AI without a person asking for it");
    }

    @Test
    void theAiMakesADraftButNoInvoice() throws Exception {
        HttpResponse<String> created = createDraft(UPLOADER);

        assertEquals(201, created.statusCode(), created.body());
        JsonNode draft = json.readTree(created.body());
        assertEquals("OPEN", draft.get("status").asString());
        assertEquals("RE-2026-003", draft.get("extracted").get("number").asString());
        assertEquals(FakeAssistant.MODEL, draft.get("model").asString());
        assertArrayEquals(PLAIN_PDF, fake.readPdfs.get(0));
        assertEquals(0, count("SELECT count(*) FROM invoice"), "a draft is not an invoice");
        assertEquals(1, auditCount("PDF_READ_BY_AI", UPLOADER));
    }

    @Test
    void theSamePdfIsNotReadTwice() throws Exception {
        String first = json.readTree(createDraft(UPLOADER).body()).get("id").asString();

        HttpResponse<String> second = createDraft(UPLOADER);

        assertEquals(200, second.statusCode());
        assertEquals(first, json.readTree(second.body()).get("id").asString());
        assertEquals(1, fake.readPdfs.size(), "the open draft is reused, so the AI is paid only once");
    }

    @Test
    void onlyPlainPdfsAreSentToTheAi() throws Exception {
        HttpResponse<String> xml = api.uploadBytes(UPLOADER, "/api/drafts", "valid.xml", Samples.bytes("valid.xml"));
        assertEquals(400, xml.statusCode());
        assertTrue(xml.body().contains("Only PDF files can be read with AI."), xml.body());

        HttpResponse<String> zugferd = api.uploadBytes(UPLOADER, "/api/drafts", "valid-zugferd.pdf",
                Samples.bytes("valid-zugferd.pdf"));
        assertEquals(400, zugferd.statusCode());
        assertTrue(zugferd.body().contains("Upload it normally; no AI is needed."), zugferd.body());

        assertTrue(fake.readPdfs.isEmpty());
    }

    @Test
    void onlyUploadersWorkWithDrafts() throws Exception {
        assertEquals(403, createDraft(APPROVER).statusCode());
    }

    @Test
    void theDraftShowsTheOriginalPdfSafely() throws Exception {
        String id = json.readTree(createDraft(UPLOADER).body()).get("id").asString();

        HttpResponse<byte[]> file = api.getBytes(UPLOADER, "/api/drafts/" + id + "/file");

        assertEquals(200, file.statusCode());
        assertArrayEquals(PLAIN_PDF, file.body());
        assertEquals("application/pdf", file.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("nosniff", file.headers().firstValue("X-Content-Type-Options").orElseThrow());
        assertEquals("SAMEORIGIN", file.headers().firstValue("X-Frame-Options").orElseThrow(),
                "the draft screen may show it in a frame, other sites may not");
    }

    @Test
    void confirmingTurnsTheCheckedValuesIntoAnInvoiceAndRecordsWhatThePersonChanged() throws Exception {
        String id = json.readTree(createDraft(UPLOADER).body()).get("id").asString();
        InvoiceData read = FakeAssistant.plainPageAsRead();
        InvoiceData corrected = new InvoiceData(read.number(), read.issueDate(), read.dueDate(), read.paymentTerms(),
                read.currency(), read.buyerReference(), read.sellerName(), "DE000000001", read.buyerName(),
                read.lines(), read.vatBreakdown(), read.totals(), read.notes());

        HttpResponse<String> confirmed = api.post(UPLOADER, "/api/drafts/" + id + "/confirm",
                json.writeValueAsString(corrected));

        assertEquals(201, confirmed.statusCode(), confirmed.body());
        JsonNode invoice = json.readTree(confirmed.body());
        assertEquals("AI_CONFIRMED", invoice.get("source").asString());
        assertEquals("READY_FOR_APPROVAL", invoice.get("status").asString());
        assertEquals(UPLOADER, invoice.get("uploadedBy").asString());
        byte[] stored = jdbc.queryForObject("SELECT original_file FROM invoice", byte[].class);
        assertArrayEquals(PLAIN_PDF, stored, "the PDF the person checked is the one kept");
        String details = jdbc.queryForObject("SELECT details FROM audit_event WHERE action = 'INVOICE_UPLOADED' "
                + "AND invoice_id = ?", String.class, java.util.UUID.fromString(invoice.get("id").asString()));
        assertTrue(details.contains("Read by AI (" + FakeAssistant.MODEL + "), checked and confirmed by it-uploader"),
                details);
        assertTrue(details.endsWith("changed: sellerTaxId"), details);
        assertEquals("CONFIRMED", jdbc.queryForObject("SELECT status FROM invoice_draft", String.class));

        HttpResponse<String> again = api.post(UPLOADER, "/api/drafts/" + id + "/confirm",
                json.writeValueAsString(corrected));
        assertEquals(409, again.statusCode());
    }

    @Test
    void confirmedValuesGoThroughTheNormalRules() throws Exception {
        String id = json.readTree(createDraft(UPLOADER).body()).get("id").asString();
        InvoiceData read = FakeAssistant.plainPageAsRead();
        InvoiceData wrongVat = new InvoiceData(read.number(), read.issueDate(), read.dueDate(), read.paymentTerms(),
                read.currency(), read.buyerReference(), read.sellerName(), read.sellerTaxId(), read.buyerName(),
                read.lines(), java.util.List.of(new InvoiceData.Vat("S", "19", "120.00", "20.00")),
                new InvoiceData.Totals("120.00", "", "", "120.00", "20.00", "140.00", "", "140.00"), "");

        HttpResponse<String> confirmed = api.post(UPLOADER, "/api/drafts/" + id + "/confirm",
                json.writeValueAsString(wrongVat));

        assertEquals(201, confirmed.statusCode(), confirmed.body());
        assertTrue(confirmed.body().contains("NEEDS_REVIEW"), confirmed.body());
        assertTrue(confirmed.body().contains("BR-CO-17"), confirmed.body());
    }

    @Test
    void aPlainPdfNeedsNoSpecificationAndNoBuyerReference() throws Exception {
        String id = json.readTree(createDraft(UPLOADER).body()).get("id").asString();
        InvoiceData read = FakeAssistant.plainPageAsRead();
        InvoiceData noReference = new InvoiceData(read.number(), read.issueDate(), read.dueDate(), read.paymentTerms(),
                read.currency(), "", read.sellerName(), read.sellerTaxId(), read.buyerName(),
                read.lines(), read.vatBreakdown(), read.totals(), read.notes());

        HttpResponse<String> confirmed = api.post(UPLOADER, "/api/drafts/" + id + "/confirm",
                json.writeValueAsString(noReference));

        assertEquals(201, confirmed.statusCode(), confirmed.body());
        assertTrue(confirmed.body().contains("READY_FOR_APPROVAL"), confirmed.body());
        assertTrue(confirmed.body().contains("\"findings\":[]"), confirmed.body());
    }

    @Test
    void unclearValuesAreRefusedWithTheFieldName() throws Exception {
        String id = json.readTree(createDraft(UPLOADER).body()).get("id").asString();
        InvoiceData read = FakeAssistant.plainPageAsRead();
        InvoiceData badAmount = new InvoiceData(read.number(), "10.12.2026", read.dueDate(), read.paymentTerms(),
                read.currency(), read.buyerReference(), read.sellerName(), read.sellerTaxId(), read.buyerName(),
                read.lines(), read.vatBreakdown(), read.totals(), read.notes());

        HttpResponse<String> refused = api.post(UPLOADER, "/api/drafts/" + id + "/confirm",
                json.writeValueAsString(badAmount));

        assertEquals(400, refused.statusCode());
        assertTrue(refused.body().contains("Issue date: '10.12.2026' is not a date."), refused.body());
        assertEquals("OPEN", jdbc.queryForObject("SELECT status FROM invoice_draft", String.class));
    }

    @Test
    void onlyThePersonWhoHadThePdfReadConfirmsIt() throws Exception {
        String id = json.readTree(createDraft(UPLOADER).body()).get("id").asString();

        HttpResponse<String> other = api.post(UPLOADER_AND_APPROVER, "/api/drafts/" + id + "/confirm",
                json.writeValueAsString(FakeAssistant.plainPageAsRead()));

        assertEquals(403, other.statusCode());
    }

    @Test
    void aDiscardedDraftCannotBeConfirmed() throws Exception {
        String id = json.readTree(createDraft(UPLOADER).body()).get("id").asString();

        HttpResponse<String> discarded = api.post(UPLOADER, "/api/drafts/" + id + "/discard", null);
        assertEquals(200, discarded.statusCode(), discarded.body());
        assertEquals("DISCARDED", json.readTree(discarded.body()).get("status").asString());

        assertEquals(409, api.post(UPLOADER, "/api/drafts/" + id + "/confirm",
                json.writeValueAsString(FakeAssistant.plainPageAsRead())).statusCode());
        assertEquals(1, auditCount("DRAFT_DISCARDED", UPLOADER));
    }

    @Test
    void whenTheAiIsUnavailableTheUserGetsAClearAnswer() throws Exception {
        fake.unavailable = true;

        HttpResponse<String> answer = createDraft(UPLOADER);

        assertEquals(503, answer.statusCode());
        assertTrue(answer.body().contains("Try again in a minute."), answer.body());
        assertEquals(0, count("SELECT count(*) FROM invoice_draft"));
    }

    // --- Explanations ---

    @Test
    void anExplanationIsWrittenOnceFromTheFindingsOnly() throws Exception {
        String location = api.upload(UPLOADER, "wrong-vat.xml").headers().firstValue("Location").orElseThrow();
        assertEquals(404, api.get(APPROVER, location + "/explanation").statusCode());

        HttpResponse<String> first = api.post(APPROVER, location + "/explanation", null);
        HttpResponse<String> second = api.post(UPLOADER, location + "/explanation", null);

        assertEquals(200, first.statusCode(), first.body());
        assertTrue(first.body().contains("Ask the seller for a corrected invoice."), first.body());
        assertTrue(first.body().contains("\"createdBy\":\"it-approver\""), first.body());
        assertEquals(first.body(), second.body(), "the stored explanation is reused");
        assertEquals(1, fake.explainedFacts.size(), "the AI is asked only once");
        String facts = fake.explainedFacts.get(0);
        assertTrue(facts.contains("BR-CO-17"), facts);
        assertFalse(facts.contains("<?xml") || facts.contains("Invoice xmlns"), "the file itself is never sent");
        assertEquals(200, api.get(APPROVER, location + "/explanation").statusCode());
        assertEquals(1, auditCount("INVOICE_EXPLAINED_BY_AI", APPROVER));
    }

    @Test
    void anInvoiceWithoutProblemsHasNothingToExplain() throws Exception {
        String location = api.upload(UPLOADER, "valid.xml").headers().firstValue("Location").orElseThrow();

        HttpResponse<String> answer = api.post(APPROVER, location + "/explanation", null);

        assertEquals(400, answer.statusCode());
        assertTrue(answer.body().contains("This invoice has no problems to explain."), answer.body());
        assertTrue(fake.explainedFacts.isEmpty());
    }

    // --- Source and settings ---

    @Test
    void everyInvoiceShowsWhereItsDataCameFrom() throws Exception {
        assertTrue(api.upload(UPLOADER, "valid.xml").body().contains("\"source\":\"XML\""));
        jdbc.update("DELETE FROM invoice");
        assertTrue(api.upload(UPLOADER, "valid-zugferd.pdf").body().contains("\"source\":\"PDF_ATTACHMENT\""));
    }

    @Test
    void theScreensLearnThatAiHelpIsOn() throws Exception {
        assertEquals("{\"aiEnabled\":true}", api.get(APPROVER, "/api/settings").body());
    }

    private HttpResponse<String> createDraft(String user) throws Exception {
        return api.uploadBytes(user, "/api/drafts", "plain-invoice.pdf", PLAIN_PDF);
    }

    private int count(String sql) {
        Integer count = jdbc.queryForObject(sql, Integer.class);
        return count == null ? 0 : count;
    }

    private int auditCount(String action, String actor) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM audit_event WHERE action = ? AND actor = ? "
                + "AND occurred_at >= ?", Integer.class, action, actor, testStart);
        return count == null ? 0 : count;
    }
}
