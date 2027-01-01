package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.api.ApiClient.ADMIN;
import static dev.rameshnaik.einvoice.api.ApiClient.APPROVER;
import static dev.rameshnaik.einvoice.api.ApiClient.OTHER_COMPANY;
import static dev.rameshnaik.einvoice.api.ApiClient.OTHER_UPLOADER;
import static dev.rameshnaik.einvoice.api.ApiClient.PASSWORD;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER;
import static dev.rameshnaik.einvoice.persistence.CompanyRepository.DEFAULT_COMPANY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.service.NewCompany;
import dev.rameshnaik.einvoice.service.UserService;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/** What the database refuses by itself, how a company is created, and that a login belongs to one company. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class CompanyRulesIT {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private UserService users;

    private ApiClient api;

    @BeforeEach
    void setUp() {
        ApiClient.ensureOtherCompany(jdbc, passwordEncoder);
        jdbc.update("DELETE FROM invoice_draft");
        jdbc.update("DELETE FROM invoice");
        api = new ApiClient(port);
    }

    // --- The database, without the app's own checks ---

    @Test
    void theDatabaseRefusesUsersOfAnotherCompany() throws Exception {
        UUID invoice = uploaded();

        refused("invoice_decider_company_fkey", "UPDATE invoice SET status = 'APPROVED', decided_at = now(), "
                + "decided_by = ? WHERE id = ?", OTHER_UPLOADER, invoice);
        refused("invoice_uploader_company_fkey", "UPDATE invoice SET uploaded_by = ? WHERE id = ?", OTHER_UPLOADER, invoice);
        refused("invoice_explanation_creator_company_fkey", EXPLANATION, invoice, OTHER_UPLOADER, DEFAULT_COMPANY);
        refused("invoice_draft_creator_company_fkey", DRAFT, UUID.randomUUID(), OTHER_UPLOADER, null, DEFAULT_COMPANY);
    }

    @Test
    void theDatabaseRefusesLinksToAnotherCompanysInvoice() throws Exception {
        UUID invoice = uploaded();

        refused("invoice_explanation_invoice_company_fkey", EXPLANATION, invoice, OTHER_UPLOADER, OTHER_COMPANY);
        refused("invoice_draft_invoice_company_fkey", DRAFT, UUID.randomUUID(), OTHER_UPLOADER, invoice, OTHER_COMPANY);
        // An invoice cannot be moved either, because its uploader stays behind.
        refused("invoice_uploader_company_fkey", "UPDATE invoice SET company_id = ? WHERE id = ?", OTHER_COMPANY, invoice);
    }

    @Test
    void theDatabaseRefusesRowsWithoutACompany() {
        for (String sql : new String[] {
                "INSERT INTO app_user (username, password_hash, created_at) VALUES ('it-homeless', 'x', now())",
                "INSERT INTO invoice (id, invoice_format, status, file_sha256, original_file, uploaded_at) "
                        + "VALUES (gen_random_uuid(), 'UNKNOWN', 'NEEDS_REVIEW', 'x', '', now())",
                "INSERT INTO audit_event (occurred_at, actor, action) VALUES (now(), 'x', 'INVOICE_APPROVED')"}) {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(sql), sql);
        }
    }

    // --- Creating a company ---

    @Test
    void aNewCompanyStartsEmptyWithItsOwnAdmin() throws Exception {
        api.upload(UPLOADER, "valid.xml");
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String admin = "it-new-" + suffix;

        assertTrue(users.createCompany("  Test " + suffix + " ", admin, PASSWORD));
        assertFalse(users.createCompany("TEST " + suffix, admin + "2", PASSWORD), "the same name creates nothing");

        assertEquals("[]", api.get(admin, "/api/invoices").body());
        String list = api.get(admin, "/api/users").body();
        assertTrue(list.contains(admin) && !list.contains(admin + "2") && !list.contains(UPLOADER), list);
        assertTrue(api.get(admin, "/api/audit-events").body().contains("USER_CREATED"));
        assertFalse(api.get(ADMIN, "/api/audit-events").body().contains(admin), "the first company learns nothing");
    }

    @Test
    void wrongSettingsCreateNothingAndDoNotStopTheApp() {
        int before = companies();
        String name = "Broken " + UUID.randomUUID();

        new NewCompany(users, name, UPLOADER, PASSWORD).run(null); // The username is taken.
        new NewCompany(users, name, "it-new-admin", "short").run(null);
        new NewCompany(users, name, "", "").run(null);
        new NewCompany(users, "x".repeat(201), "it-new-admin", PASSWORD).run(null);
        new NewCompany(users, " ", "it-new-admin", PASSWORD).run(null);

        assertEquals(before, companies());
        assertEquals(DEFAULT_COMPANY, jdbc.queryForObject("SELECT company_id FROM app_user WHERE username = ?",
                UUID.class, UPLOADER));
    }

    // --- Sessions and logins ---

    @Test
    void aSessionEndsWhenItsUserBelongsToAnotherCompany() throws Exception {
        String name = "it-moved-" + UUID.randomUUID().toString().substring(0, 8);
        assertEquals(201, api.post(ADMIN, "/api/users", "{\"username\":\"" + name + "\",\"password\":\"" + PASSWORD
                + "\",\"roles\":[\"UPLOADER\"]}").statusCode());
        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient browser = HttpClient.newBuilder().cookieHandler(cookies).build();
        browser.send(request("/api/csrf").build(), HttpResponse.BodyHandlers.ofString());
        String token = cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("XSRF-TOKEN"))
                .findFirst().orElseThrow().getValue();
        assertEquals(200, browser.send(request("/api/login").header("X-XSRF-TOKEN", token)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"username\":\""
                        + name + "\",\"password\":\"" + PASSWORD + "\"}")).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, browser.send(request("/api/invoices").build(), HttpResponse.BodyHandlers.ofString()).statusCode());

        jdbc.update("UPDATE app_user SET company_id = ? WHERE username = ?", OTHER_COMPANY, name);

        assertEquals(401, browser.send(request("/api/invoices").build(), HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    void aFailedLoginWithAnUnknownNameIsStoredButShownToNoCompany() throws Exception {
        String typed = "it-nobody-" + UUID.randomUUID().toString().substring(0, 8);

        assertEquals(401, api.get(typed, "/api/me").statusCode());

        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM audit_event WHERE actor = ? AND company_id IS NULL",
                Integer.class, typed));
        assertFalse(api.get(ADMIN, "/api/audit-events").body().contains(typed));
    }

    @Test
    void theFirstCompanyWorksAsBefore() throws Exception {
        UUID invoice = uploaded();
        assertEquals(200, api.post(APPROVER, "/api/invoices/" + invoice + "/approve", null).statusCode());
        assertTrue(api.get(UPLOADER, "/api/invoices/" + invoice + "/history").body().contains("INVOICE_APPROVED"));
    }

    // --- Helpers ---

    private static final String EXPLANATION = "INSERT INTO invoice_explanation (invoice_id, what_is_wrong, likely_cause, "
            + "what_to_do, model, created_at, created_by, company_id) VALUES (?, 'x', 'x', 'x', 'x', now(), ?, ?)";
    private static final String DRAFT = "INSERT INTO invoice_draft (id, status, file_sha256, original_file, extracted, "
            + "model, created_at, created_by, invoice_id, company_id) VALUES (?, 'OPEN', 'x', '', '{}', 'x', now(), ?, ?, ?)";

    private UUID uploaded() throws Exception {
        assertEquals(201, api.upload(UPLOADER, "valid.xml").statusCode());
        return jdbc.queryForObject("SELECT id FROM invoice", UUID.class);
    }

    private void refused(String constraint, String sql, Object... values) {
        String message = assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(sql, values)).getMessage();
        assertTrue(message.contains(constraint), message);
    }

    private int companies() {
        return jdbc.queryForObject("SELECT count(*) FROM company", Integer.class);
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
    }
}
