package dev.rameshnaik.einvoice.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.persistence.CompanyRepository;
import dev.rameshnaik.einvoice.security.LoginThrottle;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/** What a public server needs: a health check, the screens without login, login throttling, safe headers. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class DeploymentIT {

    /** A user of its own, so blocking it cannot disturb the other tests. */
    private static final String THROTTLED = "it-throttled";

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private LoginThrottle throttle;

    private ApiClient api;
    private OffsetDateTime testStart;

    @BeforeEach
    void setUp() {
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
        jdbc.update("""
                INSERT INTO app_user (username, password_hash, enabled, created_at, company_id)
                VALUES (?, ?, TRUE, now(), ?)
                ON CONFLICT (username) DO UPDATE SET password_hash = EXCLUDED.password_hash, enabled = TRUE
                """, THROTTLED, passwordEncoder.encode(ApiClient.PASSWORD), CompanyRepository.DEFAULT_COMPANY);
        jdbc.update("INSERT INTO app_user_role (username, role) VALUES (?, 'UPLOADER') ON CONFLICT DO NOTHING",
                THROTTLED);
        throttle.recordSuccess(THROTTLED);
        api = new ApiClient(port);
        testStart = jdbc.queryForObject("SELECT now()", OffsetDateTime.class);
    }

    @Test
    void theHealthCheckNeedsNoLoginAndShowsNoDetails() throws Exception {
        HttpResponse<String> health = api.getWithoutLogin("/api/health");
        assertEquals(200, health.statusCode());
        assertEquals("{\"status\":\"UP\"}", health.body());
    }

    @Test
    void theScreensLoadWithoutLoginButTheApiStaysLocked() throws Exception {
        HttpResponse<String> page = api.getWithoutLogin("/");
        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("Stand-in for the built React screens"), page.body());

        assertEquals(401, api.getWithoutLogin("/api/invoices").statusCode());
        assertEquals(401, api.getWithoutLogin("/api/settings").statusCode());
        assertEquals("{\"demo\":false}", api.getWithoutLogin("/api/demo").body());
    }

    @Test
    void sampleInvoicesExistOnlyInTheDemo() throws Exception {
        HttpResponse<String> answer = api.post(ApiClient.UPLOADER, "/api/demo/invoices",
                "{\"kind\":\"CORRECT\"}");
        assertEquals(404, answer.statusCode(), answer.body());
    }

    @Test
    void everyAnswerCarriesAStrictContentSecurityPolicy() throws Exception {
        HttpResponse<String> page = api.getWithoutLogin("/");
        String policy = page.headers().firstValue("Content-Security-Policy").orElseThrow();
        assertTrue(policy.contains("default-src 'self'"), policy);
        assertTrue(policy.contains("object-src 'none'"), policy);
        assertTrue(policy.contains("frame-ancestors 'self'"), policy);
        assertEquals("nosniff", page.headers().firstValue("X-Content-Type-Options").orElseThrow());
    }

    @Test
    void fiveWrongPasswordsBlockTheUsernameEvenForTheRightPassword() throws Exception {
        for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) {
            assertEquals(401, api.get(THROTTLED, "wrong-password-" + i, "/api/me").statusCode());
        }

        HttpResponse<String> blocked = api.get(THROTTLED, "/api/me");

        assertEquals(429, blocked.statusCode(), blocked.body());
        assertEquals("{\"message\":\"Too many failed logins. Try again in 15 minutes.\"}", blocked.body());
        long retryAfter = Long.parseLong(blocked.headers().firstValue("Retry-After").orElseThrow());
        assertTrue(retryAfter > 14 * 60 && retryAfter <= 15 * 60, "Retry-After " + retryAfter);
        assertEquals(LoginThrottle.MAX_FAILURES, audited("Wrong username or password"));
        assertEquals(1, audited("Blocked after too many failed logins; the password was not checked"));

        // Other users are not affected.
        assertEquals(200, api.get(ApiClient.UPLOADER, "/api/me").statusCode());
    }

    @Test
    void manyAttemptsDuringABlockLeaveOneAuditEntry() throws Exception {
        for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) {
            api.get(THROTTLED, "wrong-password-" + i, "/api/me");
        }
        for (int i = 0; i < 20; i++) {
            assertEquals(429, api.get(THROTTLED, "/api/me").statusCode());
        }
        assertEquals(1, audited("Blocked after too many failed logins; the password was not checked"),
                "the audit table can never be cleaned, so strangers must not be able to fill it");
    }

    @Test
    void approversCanOpenTheOriginalFile() throws Exception {
        jdbc.update("DELETE FROM invoice");
        String pdfLocation = api.upload(ApiClient.UPLOADER, "valid-zugferd.pdf").headers()
                .firstValue("Location").orElseThrow();
        String xmlLocation = api.upload(ApiClient.UPLOADER, "valid.xml").headers().firstValue("Location").orElseThrow();

        HttpResponse<byte[]> pdf = api.getBytes(ApiClient.APPROVER, pdfLocation + "/file");
        assertEquals(200, pdf.statusCode());
        assertTrue(java.util.Arrays.equals(dev.rameshnaik.einvoice.Samples.bytes("valid-zugferd.pdf"), pdf.body()),
                "exactly the uploaded bytes");
        assertEquals("application/pdf", pdf.headers().firstValue("Content-Type").orElseThrow());
        assertTrue(pdf.headers().firstValue("Content-Disposition").orElseThrow().startsWith("inline"));
        assertEquals("nosniff", pdf.headers().firstValue("X-Content-Type-Options").orElseThrow());

        HttpResponse<byte[]> xml = api.getBytes(ApiClient.APPROVER, xmlLocation + "/file");
        assertTrue(xml.headers().firstValue("Content-Type").orElseThrow().startsWith("application/xml"));
        assertTrue(xml.headers().firstValue("Content-Disposition").orElseThrow().startsWith("attachment"),
                "XML is downloaded, never shown as a page");

        assertEquals(401, api.getWithoutLogin(pdfLocation + "/file").statusCode());
        assertEquals(404, api.getBytes(ApiClient.APPROVER,
                "/api/invoices/00000000-0000-0000-0000-000000000000/file").statusCode());
    }

    @Test
    void disablingAUserEndsTheirOpenBrowserSession() throws Exception {
        java.net.CookieManager cookies = new java.net.CookieManager();
        HttpClient browser = HttpClient.newBuilder().cookieHandler(cookies).build();
        browser.send(HttpRequest.newBuilder(uri("/api/csrf")).build(), HttpResponse.BodyHandlers.discarding());
        String token = cookies.getCookieStore().getCookies().stream()
                .filter(c -> c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();
        HttpResponse<String> login = browser.send(HttpRequest.newBuilder(uri("/api/login"))
                .header("Content-Type", "application/json").header("X-XSRF-TOKEN", token)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + THROTTLED + "\",\"password\":\"" + ApiClient.PASSWORD + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, login.statusCode(), login.body());
        HttpRequest me = HttpRequest.newBuilder(uri("/api/me")).build();
        assertEquals(200, browser.send(me, HttpResponse.BodyHandlers.ofString()).statusCode());

        assertEquals(200, api.post(ApiClient.ADMIN, "/api/users/" + THROTTLED + "/disable", null).statusCode());

        HttpResponse<String> after = browser.send(me, HttpResponse.BodyHandlers.ofString());
        assertEquals(401, after.statusCode(), "the session must end at once, not at its timeout");
        assertEquals("{\"message\":\"Please log in.\"}", after.body());
    }

    @Test
    void theBrowserLoginIsBlockedTooWithAPlainMessage() throws Exception {
        for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) {
            api.get(THROTTLED, "wrong-password-" + i, "/api/me");
        }
        HttpClient browser = HttpClient.newBuilder().cookieHandler(new java.net.CookieManager()).build();
        browser.send(HttpRequest.newBuilder(uri("/api/csrf")).build(), HttpResponse.BodyHandlers.discarding());
        String token = ((java.net.CookieManager) browser.cookieHandler().orElseThrow()).getCookieStore().getCookies()
                .stream().filter(c -> c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();

        HttpResponse<String> login = browser.send(HttpRequest.newBuilder(uri("/api/login"))
                .header("Content-Type", "application/json").header("X-XSRF-TOKEN", token)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + THROTTLED + "\",\"password\":\"" + ApiClient.PASSWORD + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());

        assertEquals(429, login.statusCode());
        assertEquals("{\"message\":\"Too many failed logins. Try again in 15 minutes.\"}", login.body());
    }

    @Test
    void aSuccessfulLoginResetsTheCount() throws Exception {
        for (int i = 0; i < LoginThrottle.MAX_FAILURES - 1; i++) {
            api.get(THROTTLED, "wrong-password-" + i, "/api/me");
        }
        assertEquals(200, api.get(THROTTLED, "/api/me").statusCode());
        assertEquals(401, api.get(THROTTLED, "wrong-again", "/api/me").statusCode());
        assertEquals(200, api.get(THROTTLED, "/api/me").statusCode());
    }

    private int audited(String reason) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM audit_event WHERE action = 'LOGIN_FAILED' "
                + "AND actor = ? AND details = ? AND occurred_at >= ?", Integer.class, THROTTLED, reason, testStart);
        return count == null ? 0 : count;
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
