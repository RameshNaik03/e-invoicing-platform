package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.api.ApiClient.APPROVER;
import static dev.rameshnaik.einvoice.api.ApiClient.PASSWORD;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.Samples;
import java.io.ByteArrayOutputStream;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/** The browser way to log in: a session cookie plus a CSRF token, as the React frontend uses it. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class BrowserLoginIT {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    /** Like a browser tab: it keeps cookies between requests. */
    private CookieManager cookies;
    private HttpClient browser;
    private OffsetDateTime testStart;

    @BeforeEach
    void setUp() {
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
        jdbc.update("DELETE FROM invoice");
        cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        browser = HttpClient.newBuilder().cookieHandler(cookies).build();
        testStart = jdbc.queryForObject("SELECT now()", OffsetDateTime.class);
    }

    @Test
    void loginCreatesASafeSessionCookie() throws Exception {
        HttpResponse<String> login = login(UPLOADER, PASSWORD);

        assertEquals(200, login.statusCode(), login.body());
        assertTrue(login.body().contains("\"username\":\"it-uploader\""), login.body());
        String sessionCookie = login.headers().allValues("Set-Cookie").stream()
                .filter(header -> header.startsWith("JSESSIONID=")).findFirst().orElseThrow();
        String lower = sessionCookie.toLowerCase(Locale.ROOT);
        assertTrue(lower.contains("httponly"), sessionCookie);
        assertTrue(lower.contains("samesite=strict"), sessionCookie);

        assertEquals(200, send(get("/api/me")).statusCode());
    }

    @Test
    void aWrongLoginIsRefusedAndAudited() throws Exception {
        HttpResponse<String> login = login(UPLOADER, "not-the-password");

        assertEquals(401, login.statusCode());
        assertEquals("{\"message\":\"Wrong username or password.\"}", login.body());
        assertEquals(401, send(get("/api/me")).statusCode());
        Integer audited = jdbc.queryForObject("SELECT count(*) FROM audit_event WHERE action = 'LOGIN_FAILED' "
                + "AND actor = ? AND occurred_at >= ?", Integer.class, UPLOADER, testStart);
        assertEquals(1, audited);
    }

    @Test
    void the401AnswerDoesNotAskTheBrowserForBasicCredentials() throws Exception {
        HttpResponse<String> answer = send(get("/api/me"));
        assertEquals(401, answer.statusCode());
        assertTrue(answer.headers().firstValue("WWW-Authenticate").isEmpty(),
                "a WWW-Authenticate: Basic header would make the browser show its own login box");
        assertEquals("{\"message\":\"Please log in.\"}", answer.body());
    }

    @Test
    void loggingInNeedsTheCsrfToken() throws Exception {
        send(get("/api/csrf"));
        HttpRequest withoutToken = HttpRequest.newBuilder(uri("/api/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(loginJson(UPLOADER, PASSWORD))).build();
        assertEquals(403, send(withoutToken).statusCode());
    }

    @Test
    void changingRequestsWithASessionNeedTheCsrfToken() throws Exception {
        assertEquals(200, login(UPLOADER, PASSWORD).statusCode());

        HttpResponse<String> withoutToken = send(upload("valid.xml", false));
        assertEquals(403, withoutToken.statusCode());

        HttpResponse<String> withToken = send(upload("valid.xml", true));
        assertEquals(201, withToken.statusCode(), withToken.body());
    }

    @Test
    void anApproverDecidesThroughTheBrowserSession() throws Exception {
        String location = new ApiClient(port).upload(UPLOADER, "valid.xml").headers()
                .firstValue("Location").orElseThrow();
        assertEquals(200, login(APPROVER, PASSWORD).statusCode());

        HttpResponse<String> approved = send(post(location + "/approve", "{\"comment\":\"OK\"}", true));

        assertEquals(200, approved.statusCode(), approved.body());
        assertTrue(approved.body().contains("\"decidedBy\":\"it-approver\""), approved.body());
    }

    @Test
    void logoutEndsTheSession() throws Exception {
        assertEquals(200, login(UPLOADER, PASSWORD).statusCode());
        assertEquals(200, send(get("/api/me")).statusCode());

        assertEquals(403, send(post("/api/logout", null, false)).statusCode(), "logout needs the CSRF token too");
        assertEquals(204, send(post("/api/logout", null, true)).statusCode());

        assertEquals(401, send(get("/api/me")).statusCode());
    }

    @Test
    void basicRequestsDoNotCreateASession() throws Exception {
        HttpResponse<String> answer = new ApiClient(port).get(UPLOADER, "/api/me");
        assertEquals(200, answer.statusCode());
        assertFalse(answer.headers().allValues("Set-Cookie").stream().anyMatch(c -> c.startsWith("JSESSIONID=")),
                () -> "Basic must stay stateless, but got " + answer.headers().allValues("Set-Cookie"));
    }

    // --- A tiny browser ---

    private HttpResponse<String> login(String username, String password) throws Exception {
        send(get("/api/csrf"));
        return send(post("/api/login", loginJson(username, password), true));
    }

    private static String loginJson(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
    }

    private HttpRequest get(String path) {
        return HttpRequest.newBuilder(uri(path)).build();
    }

    private HttpRequest post(String path, String json, boolean withCsrfToken) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path));
        if (withCsrfToken) {
            builder.header("X-XSRF-TOKEN", csrfToken());
        }
        if (json == null) {
            return builder.POST(HttpRequest.BodyPublishers.noBody()).build();
        }
        return builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build();
    }

    private HttpRequest upload(String sample, boolean withCsrfToken) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + sample
                + "\"\r\nContent-Type: application/xml\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(Samples.bytes(sample));
        body.write("\r\n--b--\r\n".getBytes(StandardCharsets.UTF_8));
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri("/api/invoices"))
                .header("Content-Type", "multipart/form-data; boundary=b")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        if (withCsrfToken) {
            builder.header("X-XSRF-TOKEN", csrfToken());
        }
        return builder.build();
    }

    /** What the frontend does: read the XSRF-TOKEN cookie and send it back in a header. */
    private String csrfToken() {
        HttpCookie cookie = cookies.getCookieStore().getCookies().stream()
                .filter(c -> c.getName().equals("XSRF-TOKEN")).findFirst().orElse(null);
        assertNotNull(cookie, "the server must set the XSRF-TOKEN cookie");
        return cookie.getValue();
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return browser.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
