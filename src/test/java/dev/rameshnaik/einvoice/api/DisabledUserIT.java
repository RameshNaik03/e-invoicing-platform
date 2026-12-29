package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.api.ApiClient.ADMIN;
import static dev.rameshnaik.einvoice.api.ApiClient.PASSWORD;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/** SEC-01: an Authorization header must never keep the session of a disabled user alive. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class DisabledUserIT {

    /** Has every role, so a refusal can only come from being disabled, never from a missing role. */
    private static final String USER = "it-disabled";

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private ApiClient api;
    private CookieManager cookies;
    private HttpClient browser;
    private String invoice;

    @BeforeEach
    void setUp() throws Exception {
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
        jdbc.update("DELETE FROM invoice");
        jdbc.update("""
                INSERT INTO app_user (username, password_hash, enabled, created_at, company_id)
                SELECT ?, password_hash, TRUE, now(), company_id FROM app_user WHERE username = ?
                ON CONFLICT (username) DO UPDATE SET password_hash = EXCLUDED.password_hash, enabled = TRUE
                """, USER, UPLOADER);
        for (String role : new String[] {"UPLOADER", "APPROVER", "ADMIN"}) {
            jdbc.update("INSERT INTO app_user_role (username, role) VALUES (?, ?) ON CONFLICT DO NOTHING", USER, role);
        }
        api = new ApiClient(port);
        invoice = api.upload(UPLOADER, "valid.xml").headers().firstValue("Location").orElseThrow();
    }

    @Test
    void noAuthorizationHeaderLetsADisabledUserApprove() throws Exception {
        for (String header : new String[] {null, "x", "Bearer x", "Basic", "Basic !!!", basic(USER, "wrong-password"),
                basic(USER, PASSWORD)}) {
            openSessionThenDisable();
            HttpResponse<String> answer = send("POST", invoice + "/approve", header);
            assertEquals(401, answer.statusCode(), "Authorization: " + header);
            assertEquals("{\"message\":\"Please log in.\"}", answer.body());
        }
        assertInvoiceIsUntouched();
    }

    @Test
    void everyProtectedOperationIsRefused() throws Exception {
        for (String request : new String[] {"GET /api/me", "GET /api/invoices", "GET " + invoice,
                "GET " + invoice + "/file", "GET " + invoice + "/history", "GET " + invoice + "/explanation",
                "POST /api/invoices", "POST " + invoice + "/approve", "POST " + invoice + "/reject", "POST /api/drafts",
                "GET /api/users", "POST /api/users", "POST /api/users/" + UPLOADER + "/disable",
                "GET /api/audit-events"}) {
            openSessionThenDisable();
            String[] parts = request.split(" ");
            assertEquals(401, send(parts[0], parts[1], "x").statusCode(), request);
        }
        assertInvoiceIsUntouched();
        assertEquals(200, api.get(UPLOADER, "/api/me").statusCode(), "the uploader was not disabled");
    }

    @Test
    void theRefusalEndsTheSessionForGood() throws Exception {
        openSessionThenDisable();
        assertEquals(401, send("GET", "/api/me", "x").statusCode());
        jdbc.update("UPDATE app_user SET enabled = TRUE WHERE username = ?", USER);
        assertEquals(401, send("GET", "/api/me", null).statusCode(), "enabling the user again needs a new login");
    }

    @Test
    void aMeaninglessHeaderIsNoLogin() throws Exception {
        newBrowser();
        assertEquals(401, send("GET", "/api/invoices", "x").statusCode());
        assertEquals(401, send("POST", invoice + "/approve", "x").statusCode());
    }

    @Test
    void anEnabledUserKeepsWorkingButAHeaderDoesNotReplaceTheCsrfToken() throws Exception {
        login();
        assertEquals(200, send("GET", "/api/me", "x").statusCode());
        HttpRequest withoutToken = HttpRequest.newBuilder(uri(invoice + "/approve")).header("Authorization", "x")
                .POST(BodyPublishers.noBody()).build();
        assertEquals(403, browser.send(withoutToken, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertInvoiceIsUntouched();
        assertEquals(200, send("POST", invoice + "/approve", null).statusCode());
    }

    // --- A tiny browser ---

    private void openSessionThenDisable() throws Exception {
        jdbc.update("UPDATE app_user SET enabled = TRUE WHERE username = ?", USER);
        login();
        assertEquals(200, api.post(ADMIN, "/api/users/" + USER + "/disable", null).statusCode());
    }

    private void newBrowser() throws Exception {
        cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        browser = HttpClient.newBuilder().cookieHandler(cookies).build();
        send("GET", "/api/csrf", null);
    }

    private void login() throws Exception {
        newBrowser();
        HttpResponse<String> login = browser.send(HttpRequest.newBuilder(uri("/api/login"))
                .header("X-XSRF-TOKEN", csrfToken()).header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString("{\"username\":\"" + USER + "\",\"password\":\"" + PASSWORD + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, login.statusCode(), login.body());
    }

    private HttpResponse<String> send(String method, String path, String authorization) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(path)).method(method, BodyPublishers.noBody());
        if (method.equals("POST")) {
            request.header("X-XSRF-TOKEN", csrfToken());
        }
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return browser.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String csrfToken() {
        return cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("XSRF-TOKEN"))
                .map(HttpCookie::getValue).findFirst().orElseThrow();
    }

    private static String basic(String user, String password) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    private void assertInvoiceIsUntouched() throws Exception {
        String body = api.get(UPLOADER, invoice).body();
        assertTrue(body.contains("\"status\":\"READY_FOR_APPROVAL\""), body);
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
