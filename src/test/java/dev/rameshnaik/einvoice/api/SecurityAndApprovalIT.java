package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.api.ApiClient.ADMIN;
import static dev.rameshnaik.einvoice.api.ApiClient.APPROVER;
import static dev.rameshnaik.einvoice.api.ApiClient.APPROVER_2;
import static dev.rameshnaik.einvoice.api.ApiClient.PASSWORD;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER_AND_APPROVER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Login, roles, the approval flow and the audit log, against the real app and a real PostgreSQL database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class SecurityAndApprovalIT {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private ApiClient api;
    private OffsetDateTime testStart;

    @BeforeEach
    void setUp() {
        assertEquals("integration_test", jdbc.queryForObject("SELECT current_schema()", String.class));
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
        jdbc.update("DELETE FROM invoice");
        api = new ApiClient(port);
        testStart = jdbc.queryForObject("SELECT now()", OffsetDateTime.class);
    }

    // --- Login and roles ---

    @Test
    void everyRequestNeedsALogin() throws Exception {
        assertEquals(401, api.getWithoutLogin("/api/invoices").statusCode());
        assertEquals(401, api.getWithoutLogin("/api/me").statusCode());
    }

    @Test
    void failedLoginsAreRefusedAndAudited() throws Exception {
        assertEquals(401, api.get(UPLOADER, "wrong-password-123", "/api/me").statusCode());
        assertEquals(401, api.get("nobody-like-this", PASSWORD, "/api/me").statusCode());
        assertEquals(1, auditCount("LOGIN_FAILED", UPLOADER, "Wrong username or password"));
        assertEquals(1, auditCount("LOGIN_FAILED", "nobody-like-this", "Wrong username or password"));
    }

    @Test
    void aVeryLongPasswordIsRefusedWithoutAServerError() throws Exception {
        assertEquals(401, api.get(UPLOADER, "p".repeat(200), "/api/me").statusCode());
    }

    @Test
    void showsWhoIsLoggedIn() throws Exception {
        HttpResponse<String> me = api.get(UPLOADER_AND_APPROVER, "/api/me");
        assertEquals(200, me.statusCode());
        assertTrue(me.body().contains("\"username\":\"it-both\""), me.body());
        assertTrue(me.body().contains("\"roles\":[\"APPROVER\",\"UPLOADER\"]"), me.body());
    }

    @Test
    void rolesDecideWhoMayDoWhat() throws Exception {
        assertEquals(403, api.upload(APPROVER, "valid.xml").statusCode());
        String invoice = uploadedInvoice(UPLOADER, "valid.xml");
        assertEquals(403, api.post(UPLOADER, invoice + "/approve", null).statusCode());
        assertEquals(403, api.post(ADMIN, invoice + "/approve", null).statusCode());
        assertEquals(403, api.get(UPLOADER, "/api/users").statusCode());
        assertEquals(403, api.get(APPROVER, "/api/audit-events").statusCode());
        assertEquals(200, api.get(APPROVER, invoice).statusCode());
    }

    // --- Approval flow ---

    @Test
    void anApproverApprovesAndTheHistoryShowsIt() throws Exception {
        String invoice = uploadedInvoice(UPLOADER, "valid.xml");

        HttpResponse<String> approved = api.post(APPROVER, invoice + "/approve", null);

        assertEquals(200, approved.statusCode(), approved.body());
        assertTrue(approved.body().contains("\"status\":\"APPROVED\""), approved.body());
        assertTrue(approved.body().contains("\"uploadedBy\":\"it-uploader\""), approved.body());
        assertTrue(approved.body().contains("\"decidedBy\":\"it-approver\""), approved.body());
        String history = api.get(UPLOADER, invoice + "/history").body();
        assertTrue(history.indexOf("INVOICE_UPLOADED") < history.indexOf("INVOICE_APPROVED"), history);
        assertTrue(history.contains("\"actor\":\"it-approver\""), history);
    }

    @Test
    void theHistoryNamesAMissingInvoiceNumberInWords() throws Exception {
        String invoice = uploadedInvoice(UPLOADER, "missing-fields.xml");

        String history = api.get(UPLOADER, invoice + "/history").body();

        assertTrue(history.contains("Invoice (no number), status NEEDS_REVIEW"), history);
    }

    @Test
    void nobodyDecidesOnAnInvoiceTheyUploaded() throws Exception {
        String invoice = uploadedInvoice(UPLOADER_AND_APPROVER, "valid.xml");

        HttpResponse<String> own = api.post(UPLOADER_AND_APPROVER, invoice + "/reject", "{\"reason\":\"Mine\"}");

        assertEquals(403, own.statusCode());
        assertTrue(own.body().contains("You uploaded this invoice, so another approver must decide on it."));
        assertEquals(200, api.post(APPROVER, invoice + "/approve", null).statusCode());
    }

    @Test
    void theDatabaseAlsoEnforcesTheFourEyesRule() {
        UUID id = UUID.fromString(lastPath(uploadedInvoiceUnchecked()));
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "UPDATE invoice SET status = 'APPROVED', decided_by = uploaded_by, decided_at = now() WHERE id = ?", id));
    }

    @Test
    void rejectingNeedsAReason() throws Exception {
        String invoice = uploadedInvoice(UPLOADER, "valid.xml");

        assertEquals(400, api.post(APPROVER, invoice + "/reject", null).statusCode());
        assertEquals(400, api.post(APPROVER, invoice + "/reject", "{\"reason\":\"  \"}").statusCode());
        HttpResponse<String> rejected = api.post(APPROVER, invoice + "/reject", "{\"reason\":\"Wrong buyer\"}");

        assertEquals(200, rejected.statusCode(), rejected.body());
        assertTrue(rejected.body().contains("\"status\":\"REJECTED\""), rejected.body());
        assertTrue(rejected.body().contains("\"decisionComment\":\"Wrong buyer\""), rejected.body());
    }

    @Test
    void anInvoiceWithProblemsIsApprovedOnlyWithAComment() throws Exception {
        String invoice = uploadedInvoice(UPLOADER, "wrong-vat.xml");

        HttpResponse<String> withoutComment = api.post(APPROVER, invoice + "/approve", null);
        assertEquals(400, withoutComment.statusCode());
        assertTrue(withoutComment.body().contains("Write a comment"), withoutComment.body());

        HttpResponse<String> withComment = api.post(APPROVER, invoice + "/approve",
                "{\"comment\":\"Seller confirmed the VAT by phone\"}");
        assertEquals(200, withComment.statusCode(), withComment.body());
        assertTrue(withComment.body().contains("\"status\":\"APPROVED\""));
    }

    @Test
    void aDecisionIsFinal() throws Exception {
        String invoice = uploadedInvoice(UPLOADER, "valid.xml");
        assertEquals(200, api.post(APPROVER, invoice + "/approve", null).statusCode());

        assertEquals(409, api.post(APPROVER_2, invoice + "/reject", "{\"reason\":\"Too late\"}").statusCode());
        assertEquals(409, api.post(APPROVER_2, invoice + "/approve", null).statusCode());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM audit_event WHERE invoice_id = ? "
                + "AND action IN ('INVOICE_APPROVED', 'INVOICE_REJECTED')", Integer.class,
                UUID.fromString(lastPath(invoice))));
    }

    @Test
    void whenTwoApproversClickAtTheSameMomentOnlyOneWins() throws Exception {
        String invoice = uploadedInvoice(UPLOADER, "valid.xml");

        CompletableFuture<HttpResponse<String>> first = api.postAsync(APPROVER, invoice + "/approve", null);
        CompletableFuture<HttpResponse<String>> second =
                api.postAsync(APPROVER_2, invoice + "/reject", "{\"reason\":\"Duplicate\"}");

        List<Integer> statuses = Stream.of(first.join(), second.join()).map(response -> response.statusCode()).sorted().toList();
        assertEquals(List.of(200, 409), statuses);
    }

    @Test
    void unknownInvoicesGive404() throws Exception {
        String unknown = "/api/invoices/" + UUID.randomUUID();
        assertEquals(404, api.post(APPROVER, unknown + "/approve", null).statusCode());
        assertEquals(404, api.get(UPLOADER, unknown + "/history").statusCode());
    }

    // --- Audit log ---

    @Test
    void theDatabaseRefusesToChangeOrDeleteTheAuditLog() throws Exception {
        uploadedInvoice(UPLOADER, "valid.xml");
        for (String sql : new String[] {"UPDATE audit_event SET details = 'changed'", "DELETE FROM audit_event",
                "TRUNCATE audit_event"}) {
            DataAccessException e = assertThrows(DataAccessException.class, () -> jdbc.update(sql), sql);
            assertTrue(e.getMessage().contains("audit_event is append-only"), e.getMessage());
        }
    }

    @Test
    void adminsReadTheAuditLog() throws Exception {
        uploadedInvoice(UPLOADER, "valid.xml");
        HttpResponse<String> events = api.get(ADMIN, "/api/audit-events");
        assertEquals(200, events.statusCode());
        assertTrue(events.body().contains("INVOICE_UPLOADED"), events.body());
    }

    // --- User management ---

    @Test
    void anAdminCreatesAUserWhoCanLogInUntilDisabled() throws Exception {
        String name = "it-tmp-" + UUID.randomUUID().toString().substring(0, 8);
        String body = "{\"username\":\"" + name + "\",\"password\":\"a-long-enough-password\",\"roles\":[\"UPLOADER\"]}";

        HttpResponse<String> created = api.post(ADMIN, "/api/users", body);
        assertEquals(201, created.statusCode(), created.body());
        assertTrue(!created.body().contains("password"), "the response must not contain the password or its hash");
        assertEquals(200, api.get(name, "a-long-enough-password", "/api/me").statusCode());
        assertEquals(409, api.post(ADMIN, "/api/users", body).statusCode());

        assertEquals(200, api.post(ADMIN, "/api/users/" + name + "/disable", null).statusCode());
        assertEquals(401, api.get(name, "a-long-enough-password", "/api/me").statusCode());

        assertEquals(1, auditCount("USER_CREATED", ADMIN, "User " + name + " with roles [UPLOADER]"));
        assertEquals(1, auditCount("USER_DISABLED", ADMIN, "User " + name));
        assertEquals(1, auditCount("LOGIN_FAILED", name, "Account is disabled"));
        String hash = jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username = ?", String.class, name);
        assertTrue(hash.startsWith("{bcrypt}"), "passwords are stored as BCrypt hashes");
    }

    @Test
    void refusesWeakOrInvalidUsers() throws Exception {
        assertEquals(400, api.post(ADMIN, "/api/users",
                "{\"username\":\"it-short\",\"password\":\"short\",\"roles\":[\"UPLOADER\"]}").statusCode());
        assertEquals(400, api.post(ADMIN, "/api/users",
                "{\"username\":\"Not Valid!\",\"password\":\"a-long-enough-password\",\"roles\":[\"UPLOADER\"]}")
                .statusCode());
        assertEquals(400, api.post(ADMIN, "/api/users",
                "{\"username\":\"it-noroles\",\"password\":\"a-long-enough-password\",\"roles\":[]}").statusCode());
        assertEquals(400, api.post(ADMIN, "/api/users/" + ADMIN + "/disable", null).statusCode());
        assertEquals(404, api.post(ADMIN, "/api/users/it-does-not-exist/disable", null).statusCode());
    }

    private String uploadedInvoice(String user, String sample) throws Exception {
        HttpResponse<String> created = api.upload(user, sample);
        assertEquals(201, created.statusCode(), created.body());
        return created.headers().firstValue("Location").orElseThrow();
    }

    private String uploadedInvoiceUnchecked() {
        try {
            return uploadedInvoice(UPLOADER, "valid.xml");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String lastPath(String location) {
        return location.substring(location.lastIndexOf('/') + 1);
    }

    private int auditCount(String action, String actor, String details) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM audit_event WHERE action = ? AND actor = ? "
                + "AND details = ? AND occurred_at >= ?", Integer.class, action, actor, details, testStart);
        return count == null ? 0 : count;
    }
}
