package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.api.ApiClient.PASSWORD;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * No request may need two database connections at once. Otherwise as many simultaneous requests as the pool has
 * connections wait for each other until they fail. The test keeps one of two connections, so a single request shows it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test",
        "spring.datasource.hikari.maximum-pool-size=2",
        "spring.datasource.hikari.connection-timeout=3000"})
class ConnectionPoolIT {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private DataSource dataSource;

    private ApiClient api;
    private Connection taken;

    @BeforeEach
    void setUp() throws Exception {
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
        jdbc.update("DELETE FROM invoice");
        api = new ApiClient(port);
        taken = dataSource.getConnection();
    }

    @AfterEach
    void giveBack() throws Exception {
        taken.close();
    }

    @Test
    void aLoginAndAnUploadNeedOnlyOneConnection() throws Exception {
        assertEquals(200, api.get(UPLOADER, "/api/me").statusCode());
        assertEquals(201, api.upload(UPLOADER, "valid.xml").statusCode());
    }

    @Test
    void manyRequestsWithASessionAtOnceDoNotBlockEachOther() throws Exception {
        HttpClient browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        HttpResponse<String> csrf = browser.send(request("/api/csrf").build(), HttpResponse.BodyHandlers.ofString());
        String token = csrf.headers().allValues("Set-Cookie").stream().filter(cookie -> cookie.startsWith("XSRF-TOKEN="))
                .findFirst().orElseThrow().split("[=;]")[1];
        assertEquals(200, browser.send(request("/api/login").header("X-XSRF-TOKEN", token)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + UPLOADER + "\",\"password\":\"" + PASSWORD + "\"}")).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());

        List<CompletableFuture<Integer>> answers = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            answers.add(browser.sendAsync(request("/api/invoices").build(), HttpResponse.BodyHandlers.ofString())
                    .thenApply(response -> response.statusCode()));
        }
        TreeMap<Integer, Integer> statuses = new TreeMap<>();
        answers.forEach(answer -> statuses.merge(answer.join(), 1, (count, one) -> count + one));
        assertEquals("{200=100}", statuses.toString());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    }
}
