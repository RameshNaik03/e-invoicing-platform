package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.api.ApiClient.ADMIN;
import static dev.rameshnaik.einvoice.api.ApiClient.APPROVER;
import static dev.rameshnaik.einvoice.api.ApiClient.OTHER_ALL_ROLES;
import static dev.rameshnaik.einvoice.api.ApiClient.OTHER_UPLOADER;
import static dev.rameshnaik.einvoice.api.ApiClient.PASSWORD;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.TestPdfs;
import dev.rameshnaik.einvoice.ai.AiAssistant;
import dev.rameshnaik.einvoice.ai.FakeAssistant;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Two companies on one server. A user of the second one, who has every role and knows every id, tries to reach what
 * belongs to the first. The answer must always be the one for an id that does not exist.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class CompanyIsolationIT {

    @TestConfiguration
    static class WithFakeAi {
        @Bean
        AiAssistant fakeAssistant() {
            return new FakeAssistant();
        }
    }

    enum LoginType { BASIC, SESSION }

    private static final byte[] PLAIN_PDF = TestPdfs.plain(TestPdfs.PLAIN_PAGE);

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AiAssistant assistant;

    @Autowired
    private JsonMapper json;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping endpoints;

    private ApiClient api;
    private FakeAssistant fake;
    private long lastOldEvent;

    /** What the first company owns: an open invoice with problems, its explanation, and an open draft. */
    private String invoice;
    private String draft;

    @BeforeEach
    void setUp() throws Exception {
        ApiClient.ensureOtherCompany(jdbc, passwordEncoder);
        jdbc.update("DELETE FROM invoice_draft");
        jdbc.update("DELETE FROM invoice");
        lastOldEvent = jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM audit_event", Long.class);
        api = new ApiClient(port);
        fake = (FakeAssistant) assistant;
        fake.reset();
        invoice = id(api.upload(UPLOADER, "wrong-vat.xml"));
        assertEquals(200, api.post(APPROVER, "/api/invoices/" + invoice + "/explanation", null).statusCode());
        draft = id(api.uploadBytes(UPLOADER, "/api/drafts", "plain.pdf", PLAIN_PDF));
        fake.reset();
    }

    // --- Reading by id ---

    @ParameterizedTest
    @EnumSource(LoginType.class)
    void anotherCompanysRecordsLookLikeRecordsThatDoNotExist(LoginType login) throws Exception {
        List<String> reachable = new ArrayList<>();
        for (String path : List.of("/api/invoices/{invoice}", "/api/invoices/{invoice}/file",
                "/api/invoices/{invoice}/history", "/api/invoices/{invoice}/explanation", "/api/drafts/{draft}",
                "/api/drafts/{draft}/file")) {
            if (!looksUnknown(login, "GET", path, null)) {
                reachable.add(path);
            }
        }
        assertEquals(List.of(), reachable);
    }

    // --- Changing by id ---

    @ParameterizedTest
    @EnumSource(LoginType.class)
    void nothingOfAnotherCompanyCanBeChanged(LoginType login) throws Exception {
        String before = stateOfTheFirstCompany();
        String confirmed = json.writeValueAsString(FakeAssistant.plainPageAsRead());

        List<String> reachable = new ArrayList<>();
        for (String[] attack : new String[][] {
                {"/api/drafts/{draft}/confirm", confirmed},
                {"/api/drafts/{draft}/discard", null},
                {"/api/users/{user}/disable", null},
                {"/api/users/{user}/password", "{\"password\":\"a-stolen-password\"}"},
                {"/api/invoices/{invoice}/approve", "{\"comment\":\"mine now\"}"},
                {"/api/invoices/{invoice}/reject", "{\"reason\":\"mine now\"}"}}) {
            if (!looksUnknown(login, "POST", attack[0], attack[1])) {
                reachable.add(attack[0]);
            }
        }

        assertEquals(List.of(), reachable);
        assertEquals(before, stateOfTheFirstCompany());
    }

    @ParameterizedTest
    @EnumSource(LoginType.class)
    void theAiNeverGetsAnotherCompanysInvoice(LoginType login) throws Exception {
        jdbc.update("DELETE FROM invoice_explanation"); // So a new explanation would need the AI.

        assertTrue(looksUnknown(login, "POST", "/api/invoices/{invoice}/explanation", null));

        assertEquals(List.of(), fake.explainedFacts);
    }

    // --- Lists ---

    @ParameterizedTest
    @EnumSource(LoginType.class)
    void theInvoiceListShowsOnlyTheOwnCompany(LoginType login) throws Exception {
        assertEquals(0, json.readTree(send(login, "GET", "/api/invoices", null).body()).size());

        String own = id(api.upload(OTHER_UPLOADER, "valid.xml"));

        JsonNode list = json.readTree(send(login, "GET", "/api/invoices", null).body());
        assertEquals(1, list.size());
        assertEquals(own, list.get(0).get("id").asString());
        JsonNode first = json.readTree(api.get(APPROVER, "/api/invoices").body());
        assertEquals(1, first.size());
        assertEquals(invoice, first.get(0).get("id").asString());
    }

    @ParameterizedTest
    @EnumSource(LoginType.class)
    void adminsSeeOnlyTheUsersOfTheirCompany(LoginType login) throws Exception {
        String users = send(login, "GET", "/api/users", null).body();

        assertTrue(users.contains('"' + OTHER_UPLOADER + '"'), users);
        assertFalse(users.contains('"' + UPLOADER + '"'), users);
        assertFalse(api.get(ADMIN, "/api/users").body().contains(OTHER_UPLOADER));
    }

    @ParameterizedTest
    @EnumSource(LoginType.class)
    void adminsSeeOnlyTheAuditEventsOfTheirCompany(LoginType login) throws Exception {
        api.upload(OTHER_UPLOADER, "valid.xml");
        api.get(UPLOADER, "a wrong password", "/api/me");
        api.get(OTHER_UPLOADER, "a wrong password", "/api/me");

        Set<String> seen = actors(send(login, "GET", "/api/audit-events", null));
        assertEquals(Set.of(OTHER_UPLOADER), seen);
        Set<String> seenByTheFirst = actors(api.get(ADMIN, "/api/audit-events"));
        assertTrue(seenByTheFirst.contains(UPLOADER), seenByTheFirst.toString());
        assertFalse(seenByTheFirst.contains(OTHER_UPLOADER), seenByTheFirst.toString());
        // Both correct logins again, so the wrong ones do not add up and block the test users.
        api.get(UPLOADER, "/api/me");
        api.get(OTHER_UPLOADER, "/api/me");
    }

    // --- What answers could give away ---

    @Test
    void theSameFileAndNumberInTwoCompaniesAreNoDuplicates() throws Exception {
        assertEquals(201, api.upload(UPLOADER, "valid.xml").statusCode());

        HttpResponse<String> sameFile = api.upload(OTHER_UPLOADER, "valid.xml");
        assertEquals(201, sameFile.statusCode(), sameFile.body());
        assertEquals("READY_FOR_APPROVAL", json.readTree(sameFile.body()).get("status").asString(), sameFile.body());

        // Inside one company both checks still work.
        assertEquals(409, api.upload(OTHER_UPLOADER, "valid.xml").statusCode());
        assertTrue(api.upload(OTHER_UPLOADER, "same-number.xml").body().contains("DUP-01"));
    }

    @Test
    void anotherCompanysInvoiceNumberIsNotRevealed() throws Exception {
        api.upload(UPLOADER, "valid.xml");

        HttpResponse<String> sameNumber = api.upload(OTHER_UPLOADER, "same-number.xml");

        assertEquals(201, sameNumber.statusCode(), sameNumber.body());
        assertFalse(sameNumber.body().contains("DUP-01"), sameNumber.body());
    }

    @Test
    void aPdfAnotherCompanyConfirmedCanStillBeReadWithAi() throws Exception {
        assertEquals(201, api.post(UPLOADER, "/api/drafts/" + draft + "/confirm",
                json.writeValueAsString(FakeAssistant.plainPageAsRead())).statusCode());

        HttpResponse<String> own = api.uploadBytes(OTHER_UPLOADER, "/api/drafts", "plain.pdf", PLAIN_PDF);

        assertEquals(201, own.statusCode(), own.body());
    }

    @Test
    void theCompanyCannotBeChosenInARequest() throws Exception {
        String first = "00000000-0000-0000-0000-000000000001";
        HttpRequest request = HttpRequest.newBuilder(uri("/api/invoices?company=" + first + "&companyId=" + first
                        + "&company_id=" + first)).header("Authorization", ApiClient.basic(OTHER_ALL_ROLES, PASSWORD))
                .header("X-Company-Id", first).header("X-Tenant-Id", first).build();
        assertEquals("[]", HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).body());

        String name = "it-planted-" + UUID.randomUUID().toString().substring(0, 8);
        HttpResponse<String> created = api.post(OTHER_ALL_ROLES, "/api/users", "{\"username\":\"" + name
                + "\",\"password\":\"" + PASSWORD + "\",\"roles\":[\"ADMIN\"],\"companyId\":\"" + first
                + "\",\"company_id\":\"" + first + "\",\"company\":\"Default Company\"}");
        assertEquals(201, created.statusCode(), created.body());
        assertEquals("[]", api.get(name, "/api/invoices").body());
        assertFalse(api.get(ADMIN, "/api/users").body().contains(name));
    }

    // --- The normal work, inside the second company ---

    @ParameterizedTest
    @EnumSource(LoginType.class)
    void theSecondCompanyWorksNormally(LoginType login) throws Exception {
        String own = "/api/invoices/" + id(api.upload(OTHER_UPLOADER, "wrong-vat.xml"));

        assertEquals(200, send(login, "GET", own, null).statusCode());
        assertEquals(200, send(login, "GET", own + "/file", null).statusCode());
        assertEquals(200, send(login, "POST", own + "/explanation", null).statusCode());
        assertEquals(200, send(login, "GET", own + "/explanation", null).statusCode());
        assertEquals(400, send(login, "POST", own + "/approve", null).statusCode(), "problems need a comment");
        assertEquals(200, send(login, "POST", own + "/approve", "{\"comment\":\"agreed\"}").statusCode());
        assertEquals(3, json.readTree(send(login, "GET", own + "/history", null).body()).size());
    }

    /** A new endpoint must be added here, after deciding how it is kept inside one company. */
    @Test
    void everyEndpointIsCoveredByThisTest() {
        Set<String> known = new TreeSet<>(Set.of(
                // By id: tested above.
                "GET /api/invoices/{id}", "GET /api/invoices/{id}/file", "GET /api/invoices/{id}/history",
                "GET /api/invoices/{id}/explanation", "POST /api/invoices/{id}/explanation",
                "POST /api/invoices/{id}/approve", "POST /api/invoices/{id}/reject", "GET /api/drafts/{id}",
                "GET /api/drafts/{id}/file", "POST /api/drafts/{id}/confirm", "POST /api/drafts/{id}/discard",
                "POST /api/users/{username}/disable", "POST /api/users/{username}/password"));
        known.addAll(Set.of(
                // Lists and new records: tested above.
                "GET /api/invoices", "POST /api/invoices", "POST /api/drafts", "GET /api/users", "POST /api/users",
                "GET /api/audit-events", "GET /api/dashboard",
                // Only on a demo server, where every visitor shares the data on purpose.
                "POST /api/demo/invoices",
                // No company data.
                "GET /api/me", "POST /api/me/password", "GET /api/settings", "GET /api/csrf", "GET /api/health", "GET /api/demo",
                "POST /api/login"));

        Set<String> found = new TreeSet<>();
        endpoints.getHandlerMethods().forEach((mapping, method) -> {
            if (method.getBeanType().getPackageName().startsWith("dev.rameshnaik")) {
                mapping.getPatternValues().forEach(path -> mapping.getMethodsCondition().getMethods()
                        .forEach(verb -> found.add(verb + " " + path)));
            }
        });
        assertEquals(known, found);
    }

    // --- Helpers ---

    /** True if the answer is 404 and, apart from the id itself, exactly the one for an id that does not exist. */
    private boolean looksUnknown(LoginType login, String method, String path, String body) throws Exception {
        String unknownId = UUID.randomUUID().toString();
        HttpResponse<String> real = send(login, method, path.replace("{invoice}", invoice).replace("{draft}", draft)
                .replace("{user}", UPLOADER), body);
        HttpResponse<String> unknown = send(login, method, path.replaceAll("\\{\\w+}", unknownId), body);
        assertEquals(404, unknown.statusCode(), unknown.body());
        return real.statusCode() == 404 && real.body().replace(invoice, "ID").replace(draft, "ID")
                .replace(UPLOADER, "ID").equals(unknown.body().replace(unknownId, "ID"));
    }

    private String stateOfTheFirstCompany() {
        return jdbc.queryForList("SELECT status, decided_by FROM invoice").toString()
                + jdbc.queryForList("SELECT status, invoice_id FROM invoice_draft")
                + jdbc.queryForList("SELECT enabled, password_hash FROM app_user WHERE username = ?", UPLOADER)
                + jdbc.queryForObject("SELECT count(*) FROM audit_event", Integer.class);
    }

    /** Who acted in the events since the test began. */
    private Set<String> actors(HttpResponse<String> events) {
        Set<String> actors = new TreeSet<>();
        for (JsonNode event : json.readTree(events.body())) {
            if (event.get("id").asLong() > lastOldEvent) {
                actors.add(event.get("actor").asString());
            }
        }
        return actors;
    }

    private String id(HttpResponse<String> created) {
        assertEquals(201, created.statusCode(), created.body());
        return json.readTree(created.body()).get("id").asString();
    }

    /** Sends as the user of the second company who has every role. */
    private HttpResponse<String> send(LoginType login, String method, String path, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(path)).method(method, body == null
                ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        if (login == LoginType.BASIC) {
            request.header("Authorization", ApiClient.basic(OTHER_ALL_ROLES, PASSWORD));
            return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
        openSession();
        return browser.send(request.header("X-XSRF-TOKEN", csrfToken()).build(), HttpResponse.BodyHandlers.ofString());
    }

    private CookieManager cookies;
    private HttpClient browser;

    private void openSession() throws Exception {
        if (browser != null) {
            return;
        }
        cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        browser = HttpClient.newBuilder().cookieHandler(cookies).build();
        browser.send(HttpRequest.newBuilder(uri("/api/csrf")).build(), HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> login = browser.send(HttpRequest.newBuilder(uri("/api/login"))
                .header("X-XSRF-TOKEN", csrfToken()).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"" + OTHER_ALL_ROLES + "\",\"password\":\""
                        + PASSWORD + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, login.statusCode(), login.body());
    }

    private String csrfToken() {
        return cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals("XSRF-TOKEN"))
                .map(HttpCookie::getValue).findFirst().orElseThrow();
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
