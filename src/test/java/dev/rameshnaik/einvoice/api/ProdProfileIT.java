package dev.rameshnaik.einvoice.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/**
 * The prod profile, as the Docker image runs it behind an HTTPS proxy. The proxy is played by adding the
 * X-Forwarded-Proto header it sends. The test still listens only on 127.0.0.1.
 */
@ActiveProfiles("prod")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test",
        "server.address=127.0.0.1"})
class ProdProfileIT {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    /** No cookie handler: a Java client would rightly not send Secure cookies over plain HTTP. */
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void setUp() {
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
    }

    @Test
    void behindTheHttpsProxyBothCookiesAreSecureAndHstsIsSent() throws Exception {
        HttpResponse<String> csrf = send(viaProxy("/api/csrf").build());
        String csrfCookie = cookie(csrf, "XSRF-TOKEN");
        assertTrue(lower(csrfCookie).contains("secure"), csrfCookie);
        String hsts = csrf.headers().firstValue("Strict-Transport-Security").orElseThrow();
        assertTrue(hsts.contains("max-age="), hsts);

        String token = csrfCookie.substring("XSRF-TOKEN=".length(), csrfCookie.indexOf(';'));
        HttpResponse<String> login = send(viaProxy("/api/login")
                .header("Cookie", "XSRF-TOKEN=" + token).header("X-XSRF-TOKEN", token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + ApiClient.UPLOADER + "\",\"password\":\"" + ApiClient.PASSWORD + "\"}"))
                .build());

        assertEquals(200, login.statusCode(), login.body());
        String session = lower(cookie(login, "JSESSIONID"));
        assertTrue(session.contains("secure") && session.contains("httponly") && session.contains("samesite=strict"),
                session);
    }

    @Test
    void theSessionCookieIsSecureEvenIfTheProxyHeaderIsMissing() throws Exception {
        HttpResponse<String> csrf = send(HttpRequest.newBuilder(uri("/api/csrf")).build());
        String token = cookie(csrf, "XSRF-TOKEN");
        token = token.substring("XSRF-TOKEN=".length(), token.indexOf(';'));
        HttpResponse<String> login = send(HttpRequest.newBuilder(uri("/api/login"))
                .header("Cookie", "XSRF-TOKEN=" + token).header("X-XSRF-TOKEN", token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + ApiClient.UPLOADER + "\",\"password\":\"" + ApiClient.PASSWORD + "\"}"))
                .build());

        assertEquals(200, login.statusCode(), login.body());
        assertTrue(lower(cookie(login, "JSESSIONID")).contains("secure"));
    }

    private HttpRequest.Builder viaProxy(String path) {
        return HttpRequest.newBuilder(uri(path)).header("X-Forwarded-Proto", "https");
    }

    private static String cookie(HttpResponse<String> response, String name) {
        List<String> cookies = response.headers().allValues("Set-Cookie");
        return cookies.stream().filter(c -> c.startsWith(name + "=")).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name + " cookie in " + cookies));
    }

    private static String lower(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
