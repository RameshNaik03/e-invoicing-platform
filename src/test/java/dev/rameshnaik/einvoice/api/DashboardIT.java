package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.api.ApiClient.ADMIN;
import static dev.rameshnaik.einvoice.api.ApiClient.APPROVER;
import static dev.rameshnaik.einvoice.api.ApiClient.OTHER_ALL_ROLES;
import static dev.rameshnaik.einvoice.api.ApiClient.PASSWORD;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER;
import static dev.rameshnaik.einvoice.persistence.CompanyRepository.DEFAULT_COMPANY;
import static dev.rameshnaik.einvoice.api.ApiClient.OTHER_COMPANY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class DashboardIT {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JsonMapper json;

    private ApiClient api;

    @BeforeEach
    void setUp() {
        ApiClient.ensureOtherCompany(jdbc, passwordEncoder);
        jdbc.update("DELETE FROM invoice");
        api = new ApiClient(port);
    }

    @Test
    void dashboardShowsOnlyTheLoggedInCompanysNumbers() throws Exception {
        assertEquals(201, api.upload(UPLOADER, "valid.xml").statusCode());
        assertEquals(201, api.upload(UPLOADER, "wrong-vat.xml").statusCode());
        assertEquals(201, api.upload(OTHER_ALL_ROLES, "valid.xml").statusCode());
        insertInvoice(DEFAULT_COMPANY, LocalDate.now(BERLIN).minusDays(8).atStartOfDay(BERLIN).toInstant(),
                "NEEDS_REVIEW", "UNKNOWN");

        JsonNode own = response(UPLOADER, "/api/dashboard?days=7");
        JsonNode other = response(OTHER_ALL_ROLES, "/api/dashboard?days=7");

        assertEquals(2, own.get("invoiceCount").asLong());
        assertEquals(1, own.get("previousInvoiceCount").asLong());
        assertEquals(1, own.get("invoicesWithProblems").asLong());
        assertEquals(1, own.get("invoicesWithoutProblems").asLong());
        assertEquals(3, own.get("waitingForApproval").asLong());
        assertEquals("Default Company", own.get("companyName").asString());
        assertEquals(1, other.get("invoiceCount").asLong());
        assertEquals(1, other.get("invoicesWithoutProblems").asLong());
        assertEquals("Integration test, other company", other.get("companyName").asString());
        assertEquals(3, own.get("recentInvoices").size());
        assertFalse(own.get("recentInvoices").toString().contains("other"));
        assertTrue(own.get("recentActivity").isEmpty(), "non-admins do not receive audit events");
        assertEquals(4, own.get("totalsByStatus").size());
        assertEquals(7, own.get("invoicesPerDay").size());
    }

    @Test
    void dashboardCountsEveryInvoiceInsteadOfTheLatestHundredAndUsesBerlinDays() throws Exception {
        LocalDate today = LocalDate.now(BERLIN);
        insertInvoice(DEFAULT_COMPANY, today.minusDays(1).atTime(23, 59, 59).atZone(BERLIN).toInstant(),
                "READY_FOR_APPROVAL", "UNKNOWN");
        insertInvoice(DEFAULT_COMPANY, today.atTime(0, 0, 1).atZone(BERLIN).toInstant(),
                "APPROVED", "UNKNOWN");
        for (int index = 0; index < 101; index++) {
            insertInvoice(DEFAULT_COMPANY, Instant.now(), "READY_FOR_APPROVAL", "UNKNOWN");
        }

        JsonNode dashboard = response(UPLOADER, "/api/dashboard?days=7");

        assertEquals(103, dashboard.get("invoiceCount").asLong());
        assertEquals(5, dashboard.get("recentInvoices").size());
        assertEquals(1, dailyCount(dashboard, today.minusDays(1), "READY_FOR_APPROVAL"));
        assertEquals(1, dailyCount(dashboard, today, "APPROVED"));
    }

    @Test
    void supportsOnlyTheDocumentedPeriodsAndAdminsReceiveActivity() throws Exception {
        for (int days : new int[] {7, 30, 90}) {
            assertEquals(200, api.get(UPLOADER, "/api/dashboard?days=" + days).statusCode());
        }
        assertEquals(400, api.get(UPLOADER, "/api/dashboard?days=14").statusCode());
        assertEquals(400, api.get(UPLOADER, "/api/dashboard?days=0").statusCode());

        assertEquals(201, api.upload(UPLOADER, "valid.xml").statusCode());
        JsonNode admin = response(ADMIN, "/api/dashboard");
        assertFalse(admin.get("recentActivity").isEmpty());
    }

    @Test
    void savesAndReturnsInvoiceFormats() throws Exception {
        JsonNode xRechnung = json.readTree(api.upload(UPLOADER, "valid.xml").body());
        JsonNode zugferd = json.readTree(api.upload(UPLOADER, "valid-zugferd.pdf").body());

        assertEquals("XRECHNUNG", xRechnung.get("invoiceFormat").asString());
        assertEquals("ZUGFERD", zugferd.get("invoiceFormat").asString());
    }

    private JsonNode response(String user, String path) throws Exception {
        HttpResponse<String> response = api.get(user, path);
        assertEquals(200, response.statusCode(), response.body());
        return json.readTree(response.body());
    }

    private long dailyCount(JsonNode dashboard, LocalDate date, String status) {
        for (JsonNode day : dashboard.get("invoicesPerDay")) {
            if (!day.get("date").asString().equals(date.toString())) {
                continue;
            }
            for (JsonNode total : day.get("byStatus")) {
                if (total.get("status").asString().equals(status)) {
                    return total.get("count").asLong();
                }
            }
        }
        return 0;
    }

    private void insertInvoice(UUID companyId, Instant uploadedAt, String status, String format) {
        jdbc.update("""
                INSERT INTO invoice (id, status, file_sha256, original_file, uploaded_at, uploaded_by,
                                    decided_by, decided_at, company_id, source, invoice_format)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'XML', ?)
                """, UUID.randomUUID(), status, UUID.randomUUID().toString(), new byte[] {1},
                ZonedDateTime.ofInstant(uploadedAt, ZoneOffset.UTC).toOffsetDateTime(), UPLOADER,
                status.equals("APPROVED") || status.equals("REJECTED") ? APPROVER : null,
                status.equals("APPROVED") || status.equals("REJECTED")
                        ? ZonedDateTime.ofInstant(uploadedAt, ZoneOffset.UTC).toOffsetDateTime() : null,
                companyId, format);
    }
}
