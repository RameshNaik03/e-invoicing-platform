package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.api.ApiClient.ADMIN;
import static dev.rameshnaik.einvoice.api.ApiClient.APPROVER;
import static dev.rameshnaik.einvoice.api.ApiClient.OTHER_ALL_ROLES;
import static dev.rameshnaik.einvoice.api.ApiClient.OTHER_COMPANY;
import static dev.rameshnaik.einvoice.api.ApiClient.OTHER_UPLOADER;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER_AND_APPROVER;
import static dev.rameshnaik.einvoice.persistence.CompanyRepository.DEFAULT_COMPANY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.domain.InvoiceView;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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

/** The filters of the invoice list and the numbers of the overview, with more invoices than one answer contains. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class InvoiceViewsIT {

    private static final Instant NOW = Instant.now();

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
    void filtersFindInvoicesBehindTheNewestHundred() throws Exception {
        UUID oldWaiting = insert(DEFAULT_COMPANY, UPLOADER, "READY_FOR_APPROVAL", 500, false);
        UUID oldProblem = insert(DEFAULT_COMPANY, UPLOADER, "NEEDS_REVIEW", 501, true);
        UUID oldRejected = insert(DEFAULT_COMPANY, UPLOADER, "REJECTED", 502, true);
        for (int minute = 0; minute < 120; minute++) {
            insert(DEFAULT_COMPANY, UPLOADER, "APPROVED", minute, false);
        }

        assertFalse(ids(APPROVER, "view=ALL").contains(oldWaiting.toString()), "only the newest 100 come first");
        assertEquals(List.of(oldWaiting.toString(), oldProblem.toString()), ids(APPROVER, "view=WAITING"));
        assertEquals(List.of(oldWaiting.toString(), oldProblem.toString()), ids(APPROVER, "view=OPEN"));
        assertEquals(List.of(oldProblem.toString(), oldRejected.toString()), ids(APPROVER, "view=PROBLEMS"));
        assertEquals(List.of(oldRejected.toString()), ids(APPROVER, "view=REJECTED"));
        assertEquals(100, ids(APPROVER, "view=APPROVED").size());
    }

    @Test
    void everyInvoiceIsReachedExactlyOnceEvenWithEqualTimes() throws Exception {
        for (int index = 0; index < 230; index++) {
            insert(DEFAULT_COMPANY, UPLOADER, "NEEDS_REVIEW", index / 60, true); // Many share the same moment.
        }

        for (String view : List.of("ALL", "WAITING", "OPEN", "PROBLEMS")) {
            List<String> first = ids(APPROVER, "view=" + view);
            List<String> second = ids(APPROVER, "view=" + view + "&after=" + first.getLast());
            List<String> third = ids(APPROVER, "view=" + view + "&after=" + second.getLast());

            assertEquals(List.of(100, 100, 30), List.of(first.size(), second.size(), third.size()), view);
            Set<String> all = new HashSet<>(first);
            all.addAll(second);
            all.addAll(third);
            assertEquals(230, all.size(), view);
            assertEquals(List.of(), ids(APPROVER, "view=" + view + "&after=" + third.getLast()));
        }
    }

    @Test
    void noFilterShowsAnotherCompanysInvoices() throws Exception {
        List<UUID> own = new ArrayList<>();
        UUID foreign = null;
        for (String status : List.of("READY_FOR_APPROVAL", "NEEDS_REVIEW", "APPROVED", "REJECTED")) {
            own.add(insert(DEFAULT_COMPANY, UPLOADER, status, 1000, true));
            for (int index = 0; index < 110; index++) {
                foreign = insert(OTHER_COMPANY, OTHER_UPLOADER, status, index, true);
            }
        }
        Set<String> ownIds = new HashSet<>(own.stream().map(UUID::toString).toList());

        for (InvoiceView view : InvoiceView.values()) {
            for (String user : List.of(APPROVER, UPLOADER, ADMIN)) {
                assertTrue(ownIds.containsAll(ids(user, "view=" + view)), view + " for " + user);
                // The id of another company's invoice opens no way into its list, or past it into the own one.
                assertEquals(List.of(), ids(user, "view=" + view + "&after=" + foreign), view + " for " + user);
            }
            ids(OTHER_ALL_ROLES, "view=" + view).forEach(id -> assertFalse(ownIds.contains(id), view.toString()));
        }
        assertEquals(ownIds, new HashSet<>(ids(APPROVER, "view=ALL")));

        JsonNode dashboard = dashboard(APPROVER);
        assertEquals(2, dashboard.get("waitingForYou").asLong());
        assertEquals(2, dashboard.get("openInvoices").size());
        assertEquals(2, dashboard.get("lastDecisions").size());
        dashboard.get("openInvoices").forEach(invoice -> assertTrue(ownIds.contains(invoice.get("id").asString())));
        dashboard.get("lastDecisions").forEach(invoice -> assertTrue(ownIds.contains(invoice.get("id").asString())));
        assertEquals(220, dashboard(OTHER_ALL_ROLES).get("waitingForYou").asLong());
    }

    @Test
    void onlyInvoicesThisUserMayDecideAreWaiting() throws Exception {
        UUID byAnother = insert(DEFAULT_COMPANY, UPLOADER, "READY_FOR_APPROVAL", 1, false);
        UUID byNobody = insert(DEFAULT_COMPANY, null, "READY_FOR_APPROVAL", 2, false); // From before phase 3.
        UUID ownUpload = insert(DEFAULT_COMPANY, UPLOADER_AND_APPROVER, "READY_FOR_APPROVAL", 3, false);

        assertEquals(List.of(byAnother.toString(), byNobody.toString()), ids(UPLOADER_AND_APPROVER, "view=WAITING"));
        assertEquals(2, dashboard(UPLOADER_AND_APPROVER).get("waitingForYou").asLong());
        assertEquals(3, dashboard(UPLOADER_AND_APPROVER).get("waitingForApproval").asLong());
        assertTrue(ids(UPLOADER_AND_APPROVER, "view=OPEN").contains(ownUpload.toString()));

        assertEquals(3, dashboard(APPROVER).get("waitingForYou").asLong());
        for (String user : List.of(UPLOADER, ADMIN)) {
            assertEquals(List.of(), ids(user, "view=WAITING"));
            assertEquals(0, dashboard(user).get("waitingForYou").asLong());
            assertEquals(3, dashboard(user).get("openInvoices").size(), "but everyone may see what is open");
        }
    }

    @Test
    void theWaitingNumberFallsWithEveryDecision() throws Exception {
        UUID invoice = insert(DEFAULT_COMPANY, UPLOADER, "READY_FOR_APPROVAL", 1, false);
        insert(DEFAULT_COMPANY, UPLOADER, "READY_FOR_APPROVAL", 2, false);
        assertEquals(2, dashboard(APPROVER).get("waitingForYou").asLong());

        assertEquals(200, api.post(APPROVER, "/api/invoices/" + invoice + "/approve", "{}").statusCode());

        JsonNode dashboard = dashboard(APPROVER);
        assertEquals(1, dashboard.get("waitingForYou").asLong());
        assertEquals(invoice.toString(), dashboard.get("lastDecisions").get(0).get("id").asString());
    }

    @Test
    void theMostUrgentInvoicesComeFirst() throws Exception {
        LocalDate today = LocalDate.now();
        UUID late = insert(DEFAULT_COMPANY, UPLOADER, "READY_FOR_APPROVAL", 1, false, today.plusDays(20));
        UUID noDueDate = insert(DEFAULT_COMPANY, UPLOADER, "READY_FOR_APPROVAL", 2, false, null);
        UUID soon = insert(DEFAULT_COMPANY, UPLOADER, "READY_FOR_APPROVAL", 3, false, today.plusDays(2));
        UUID problem = insert(DEFAULT_COMPANY, UPLOADER, "NEEDS_REVIEW", 4, true, today.plusDays(30));

        List<String> order = new ArrayList<>();
        dashboard(APPROVER).get("openInvoices").forEach(invoice -> order.add(invoice.get("id").asString()));

        assertEquals(List.of(problem, soon, late, noDueDate).stream().map(UUID::toString).toList(), order);
    }

    @Test
    void refusesAnUnknownFilter() throws Exception {
        assertEquals(400, api.get(APPROVER, "/api/invoices?view=EVERYTHING").statusCode());
        assertEquals(400, api.get(APPROVER, "/api/invoices?after=not-an-id").statusCode());
    }

    private List<String> ids(String user, String query) throws Exception {
        HttpResponse<String> response = api.get(user, "/api/invoices?" + query);
        assertEquals(200, response.statusCode(), response.body());
        List<String> ids = new ArrayList<>();
        json.readTree(response.body()).forEach(invoice -> ids.add(invoice.get("id").asString()));
        return ids;
    }

    private JsonNode dashboard(String user) throws Exception {
        HttpResponse<String> response = api.get(user, "/api/dashboard?days=30");
        assertEquals(200, response.statusCode(), response.body());
        return json.readTree(response.body());
    }

    private UUID insert(UUID company, String uploader, String status, int minutesAgo, boolean problem) {
        return insert(company, uploader, status, minutesAgo, problem, null);
    }

    private UUID insert(UUID company, String uploader, String status, int minutesAgo, boolean problem,
                        LocalDate dueDate) {
        UUID id = UUID.randomUUID();
        boolean decided = status.equals("APPROVED") || status.equals("REJECTED");
        OffsetDateTime uploadedAt = OffsetDateTime.ofInstant(NOW.minusSeconds(60L * minutesAgo), ZoneOffset.UTC);
        jdbc.update("""
                INSERT INTO invoice (id, status, file_sha256, original_file, uploaded_at, uploaded_by, decided_by,
                                     decided_at, company_id, source, invoice_format, due_date)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'XML', 'UNKNOWN', ?)
                """, id, status, id.toString(), new byte[] {1}, uploadedAt, uploader,
                decided ? (company.equals(OTHER_COMPANY) ? OTHER_ALL_ROLES : APPROVER) : null,
                decided ? uploadedAt : null, company, dueDate);
        if (problem) {
            jdbc.update("INSERT INTO finding (invoice_id, code, severity, message) VALUES (?, 'DUP-01', 'ERROR', 'Test.')",
                    id);
        }
        return id;
    }
}
