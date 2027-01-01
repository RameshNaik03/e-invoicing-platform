package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.api.ApiClient.ADMIN;
import static dev.rameshnaik.einvoice.api.ApiClient.APPROVER;
import static dev.rameshnaik.einvoice.api.ApiClient.PASSWORD;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.service.AdminRecovery;
import dev.rameshnaik.einvoice.service.UserService;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Users change their own password, an admin resets that of a user, and the server's owner that of an admin who is locked out. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
@ExtendWith(OutputCaptureExtension.class)
class PasswordResetIT {

    private static final String NEW_PASSWORD = "a-new-long-password";

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private UserService users;

    private ApiClient api;
    private String user;

    @BeforeEach
    void aUser() throws Exception {
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
        api = new ApiClient(port);
        user = "it-forgot-" + UUID.randomUUID().toString().substring(0, 8);
        create(user, "\"UPLOADER\"");
    }

    @Test
    void theNewPasswordReplacesTheOldOne() throws Exception {
        Map<String, Object> before = everythingButThePassword(user);

        HttpResponse<String> answer = reset(ADMIN, user, NEW_PASSWORD);

        assertEquals(200, answer.statusCode(), answer.body());
        assertFalse(answer.body().toLowerCase().contains("password"), answer.body());
        assertEquals(200, api.get(user, NEW_PASSWORD, "/api/me").statusCode());
        assertEquals(401, api.get(user, PASSWORD, "/api/me").statusCode());
        assertEquals(before, everythingButThePassword(user));
        String hash = hash(user);
        assertTrue(hash.startsWith("{bcrypt}") && !hash.contains(NEW_PASSWORD), "stored only as a hash");
        assertEquals("it-admin|User " + user, jdbc.queryForObject("SELECT actor || '|' || details FROM audit_event "
                + "WHERE action = 'PASSWORD_RESET' ORDER BY id DESC LIMIT 1", String.class));
    }

    @Test
    void anOpenSessionEnds() throws Exception {
        HttpClient browser = session(user);
        assertEquals(200, me(browser));

        reset(ADMIN, user, NEW_PASSWORD);

        assertEquals(401, me(browser));
    }

    @Test
    void aBlockAfterWrongPasswordsIsLifted() throws Exception {
        for (int i = 0; i < 5; i++) {
            api.get(user, "wrong password", "/api/me");
        }
        assertEquals(429, api.get(user, PASSWORD, "/api/me").statusCode());

        reset(ADMIN, user, NEW_PASSWORD);

        assertEquals(200, api.get(user, NEW_PASSWORD, "/api/me").statusCode());
    }

    @Test
    void onlyAdminsMayAndNotForThemselves() throws Exception {
        String before = hash(user);
        assertEquals(403, reset(UPLOADER, user, NEW_PASSWORD).statusCode());
        assertEquals(403, reset(APPROVER, user, NEW_PASSWORD).statusCode());
        assertEquals(400, reset(ADMIN, ADMIN, NEW_PASSWORD).statusCode());
        assertEquals(400, reset(ADMIN, user, "too short").statusCode());
        assertEquals(400, reset(ADMIN, user, "x".repeat(73)).statusCode());
        assertEquals(400, api.post(ADMIN, "/api/users/" + user + "/password", "{}").statusCode());
        assertEquals(404, reset(ADMIN, "it-does-not-exist", NEW_PASSWORD).statusCode());
        assertEquals(before, hash(user));
    }

    @Test
    void aDisabledUserStaysDisabled() throws Exception {
        api.post(ADMIN, "/api/users/" + user + "/disable", null);

        assertEquals(200, reset(ADMIN, user, NEW_PASSWORD).statusCode());

        assertEquals(401, api.get(user, NEW_PASSWORD, "/api/me").statusCode());
    }

    // --- The own password ---

    @Test
    void usersChangeTheirOwnPassword() throws Exception {
        Map<String, Object> before = everythingButThePassword(user);
        String others = hash(ADMIN) + hash(UPLOADER);
        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient here = session(user, cookies);
        HttpClient elsewhere = session(user);
        String oldSession = cookie(cookies, "JSESSIONID");

        HttpResponse<String> answer = change(here, cookies, PASSWORD, NEW_PASSWORD);

        assertEquals(200, answer.statusCode(), answer.body());
        assertFalse(answer.body().contains(NEW_PASSWORD));
        assertTrue(answer.body().contains("\"companyName\":\"Default Company\""), answer.body());
        assertEquals(200, me(here), "stays logged in");
        assertNotEquals(oldSession, cookie(cookies, "JSESSIONID"));
        assertEquals(401, me(elsewhere));
        assertEquals(200, api.get(user, NEW_PASSWORD, "/api/me").statusCode());
        assertEquals(401, api.get(user, PASSWORD, "/api/me").statusCode());
        assertEquals(before, everythingButThePassword(user));
        assertEquals(others, hash(ADMIN) + hash(UPLOADER));
        assertTrue(hash(user).startsWith("{bcrypt}"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM audit_event WHERE action = 'PASSWORD_RESET' "
                + "AND actor = ? AND details = 'Changed their own password'", Integer.class, user));
    }

    @Test
    void anAdminCanDoItTooAndScriptsGetNoSession() throws Exception {
        String admin = user + "-admin";
        create(admin, "\"ADMIN\"");

        HttpResponse<String> answer = api.post(admin, PASSWORD, "/api/me/password", passwords(PASSWORD, NEW_PASSWORD));

        assertEquals(200, answer.statusCode(), answer.body());
        assertTrue(answer.headers().allValues("Set-Cookie").stream().noneMatch(c -> c.startsWith("JSESSIONID")));
        assertEquals(200, api.get(admin, NEW_PASSWORD, "/api/users").statusCode());
    }

    @Test
    void wrongOrBadPasswordsChangeNothing() throws Exception {
        String before = hash(user);
        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient browser = session(user, cookies);

        assertEquals(400, change(browser, cookies, PASSWORD, "too short").statusCode());
        assertEquals(400, change(browser, cookies, PASSWORD, "x".repeat(73)).statusCode());
        assertEquals(400, change(browser, cookies, PASSWORD, PASSWORD).statusCode());
        assertEquals(400, api.post(user, "/api/me/password", "{\"currentPassword\":\"" + PASSWORD + "\"}").statusCode());
        assertEquals(400, api.post(user, "/api/me/password", "{\"newPassword\":\"" + NEW_PASSWORD + "\"}").statusCode());
        assertEquals(403, browser.send(request("/api/me/password").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(passwords(PASSWORD, NEW_PASSWORD))).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode(), "no CSRF token");
        HttpResponse<String> stranger = HttpClient.newHttpClient().send(request("/api/me/password")
                .header("Content-Type", "application/json").header("Authorization", ApiClient.basic("nobody", "x"))
                .POST(HttpRequest.BodyPublishers.ofString(passwords(PASSWORD, NEW_PASSWORD))).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(401, stranger.statusCode());

        assertEquals(before, hash(user));
        assertEquals(200, me(browser));
    }

    @Test
    void theCurrentPasswordCannotBeGuessedInAnOpenSession() throws Exception {
        String before = hash(user);
        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient browser = session(user, cookies);
        for (int i = 0; i < 5; i++) {
            assertEquals(400, change(browser, cookies, "guess number " + i, NEW_PASSWORD).statusCode());
        }

        HttpResponse<String> right = change(browser, cookies, PASSWORD, NEW_PASSWORD);

        assertEquals(429, right.statusCode());
        assertTrue(right.headers().firstValue("Retry-After").isPresent());
        assertEquals(before, hash(user));
        assertEquals(6, jdbc.queryForObject("SELECT count(*) FROM audit_event WHERE action = 'LOGIN_FAILED' "
                + "AND actor = ?", Integer.class, user));
    }

    // --- An admin who is locked out ---

    @Test
    void theSettingsGiveALockedOutAdminANewPassword(CapturedOutput log) throws Exception {
        String admin = user + "-admin";
        create(admin, "\"ADMIN\"");
        Map<String, Object> before = everythingButThePassword(admin);
        HttpClient browser = session(admin);

        new AdminRecovery(users, admin, NEW_PASSWORD).run(null);

        assertEquals(200, api.get(admin, NEW_PASSWORD, "/api/users").statusCode());
        assertEquals(401, me(browser));
        assertEquals(before, everythingButThePassword(admin));
        String hash = hash(admin);
        new AdminRecovery(users, admin, NEW_PASSWORD).run(null); // A restart with the settings still there.
        assertEquals(hash, hash(admin));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM audit_event WHERE actor = 'admin-recovery' "
                + "AND details = ?", Integer.class, "User " + admin));
        assertTrue(log.getOut().contains("was reset"));
        assertFalse(log.getAll().contains(NEW_PASSWORD), "the password must not be in the log");
    }

    @Test
    void theSettingsChangeNobodyElse() throws Exception {
        String disabledAdmin = user + "-off";
        create(disabledAdmin, "\"ADMIN\"");
        api.post(ADMIN, "/api/users/" + disabledAdmin + "/disable", null);
        String all = allHashes();

        new AdminRecovery(users, user, NEW_PASSWORD).run(null); // Not an admin.
        new AdminRecovery(users, disabledAdmin, NEW_PASSWORD).run(null);
        new AdminRecovery(users, "it-does-not-exist", NEW_PASSWORD).run(null);
        new AdminRecovery(users, ADMIN, "short").run(null);
        new AdminRecovery(users, ADMIN, "").run(null);
        new AdminRecovery(users, "", NEW_PASSWORD).run(null);

        assertEquals(all, allHashes());
    }

    // --- Helpers ---

    private void create(String name, String roles) throws Exception {
        assertEquals(201, api.post(ADMIN, "/api/users", "{\"username\":\"" + name + "\",\"password\":\"" + PASSWORD
                + "\",\"roles\":[" + roles + "]}").statusCode());
    }

    private HttpResponse<String> reset(String admin, String name, String password) throws Exception {
        return api.post(admin, "/api/users/" + name + "/password", "{\"password\":\"" + password + "\"}");
    }

    private Map<String, Object> everythingButThePassword(String name) {
        return jdbc.queryForMap("SELECT username, enabled, created_at, company_id, (SELECT string_agg(role, ',' ORDER BY role) "
                + "FROM app_user_role r WHERE r.username = u.username) AS roles FROM app_user u WHERE username = ?", name);
    }

    private String hash(String name) {
        return jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username = ?", String.class, name);
    }

    private String allHashes() {
        return jdbc.queryForObject("SELECT md5(string_agg(username || password_hash, '|' ORDER BY username)) FROM app_user",
                String.class);
    }

    private HttpClient session(String name) throws Exception {
        return session(name, new CookieManager(null, CookiePolicy.ACCEPT_ALL));
    }

    private static String passwords(String current, String replacement) {
        return "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + replacement + "\"}";
    }

    private HttpResponse<String> change(HttpClient browser, CookieManager cookies, String current, String replacement)
            throws Exception {
        return browser.send(request("/api/me/password").header("X-XSRF-TOKEN", cookie(cookies, "XSRF-TOKEN"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(passwords(current, replacement))).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String cookie(CookieManager cookies, String name) {
        return cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals(name))
                .findFirst().orElseThrow().getValue();
    }

    private HttpClient session(String name, CookieManager cookies) throws Exception {
        HttpClient browser = HttpClient.newBuilder().cookieHandler(cookies).build();
        browser.send(request("/api/csrf").build(), HttpResponse.BodyHandlers.ofString());
        String token = cookie(cookies, "XSRF-TOKEN");
        assertEquals(200, browser.send(request("/api/login").header("X-XSRF-TOKEN", token)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"username\":\""
                        + name + "\",\"password\":\"" + PASSWORD + "\"}")).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        return browser;
    }

    private int me(HttpClient browser) throws Exception {
        return browser.send(request("/api/me").build(), HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
    }
}
