package dev.rameshnaik.einvoice.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.security.LoginThrottle;
import dev.rameshnaik.einvoice.service.DemoMode;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * DEMO_MODE=true: public demo logins, shown on the login page, with no admin among them. The demo tests have their
 * own schema, because a demo does not start on a database with invoices of other users.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test_demo",
        "spring.flyway.default-schema=integration_test_demo",
        "app.demo.enabled=true",
        "app.demo.password=" + DemoModeIT.DEMO_PASSWORD})
class DemoModeIT {

    static final String DEMO_PASSWORD = "demo-password-for-tests";

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private DemoMode demoMode;

    private ApiClient api;

    @BeforeEach
    void setUp() {
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
        api = new ApiClient(port);
    }

    @Test
    void theDemoUsersExistWithOneRoleEachAndNoAdmin() throws Exception {
        HttpResponse<String> uploader = api.get(DemoMode.UPLOADER, DEMO_PASSWORD, "/api/me");
        assertEquals(200, uploader.statusCode(), uploader.body());
        assertTrue(uploader.body().contains("\"roles\":[\"UPLOADER\"]"), uploader.body());

        HttpResponse<String> approver = api.get(DemoMode.APPROVER, DEMO_PASSWORD, "/api/me");
        assertTrue(approver.body().contains("\"roles\":[\"APPROVER\"]"), approver.body());

        assertEquals(403, api.get(DemoMode.UPLOADER, DEMO_PASSWORD, "/api/users").statusCode());
    }

    @Test
    void visitorsCannotChangeTheSharedPassword() throws Exception {
        String change = "{\"currentPassword\":\"%s\",\"newPassword\":\"a-new-long-password\"}";
        for (String user : DemoMode.USERNAMES) {
            assertEquals(403, api.post(user, DEMO_PASSWORD, "/api/me/password", change.formatted(DEMO_PASSWORD)).statusCode());
            assertEquals(200, api.get(user, DEMO_PASSWORD, "/api/me").statusCode());
        }
        assertEquals(200, api.post(ApiClient.ADMIN, "/api/me/password", change.formatted(ApiClient.PASSWORD)).statusCode(),
                "the owner's own accounts can");
    }

    @Test
    void theLoginPageCanShowTheDemoLoginsWithoutLogin() throws Exception {
        HttpResponse<String> demo = api.getWithoutLogin("/api/demo");
        assertEquals(200, demo.statusCode());
        assertTrue(demo.body().startsWith("{\"demo\":true"), demo.body());
        assertTrue(demo.body().contains("\"password\":\"" + DEMO_PASSWORD + "\""), demo.body());
        assertTrue(demo.body().contains(DemoMode.UPLOADER) && demo.body().contains(DemoMode.APPROVER), demo.body());
    }

    @Test
    void aChangedDemoPasswordWorksAfterTheNextStart() throws Exception {
        // As if the users were made with an older DEMO_PASSWORD, and one was disabled since.
        jdbc.update("UPDATE app_user SET password_hash = ? WHERE username = ?",
                passwordEncoder.encode("the-old-demo-password"), DemoMode.UPLOADER);
        jdbc.update("UPDATE app_user SET enabled = FALSE WHERE username = ?", DemoMode.APPROVER);

        demoMode.run(null); // what every start does

        assertEquals(200, api.get(DemoMode.UPLOADER, DEMO_PASSWORD, "/api/me").statusCode());
        assertEquals(401, api.get(DemoMode.UPLOADER, "the-old-demo-password", "/api/me").statusCode());
        assertEquals(200, api.get(DemoMode.APPROVER, DEMO_PASSWORD, "/api/me").statusCode());
    }

    @Test
    void nobodyCanLockTheDemoUsersOutWithWrongPasswords() throws Exception {
        for (int i = 0; i <= LoginThrottle.MAX_FAILURES; i++) {
            assertEquals(401, api.get(DemoMode.UPLOADER, "wrong-password-" + i, "/api/me").statusCode());
        }
        assertEquals(200, api.get(DemoMode.UPLOADER, DEMO_PASSWORD, "/api/me").statusCode());
    }
}
