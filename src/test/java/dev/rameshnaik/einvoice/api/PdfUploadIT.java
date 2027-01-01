package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.api.ApiClient.APPROVER;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER_AND_APPROVER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.HostilePdfs;
import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.TestPdfs;
import dev.rameshnaik.einvoice.service.UploadBusyException;
import dev.rameshnaik.einvoice.service.UploadGate;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Normal, large, damaged and hostile files over HTTP: always a clear answer, and the app keeps working. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test",
        // So few that waiting uploads would block everything if they held one.
        "spring.datasource.hikari.maximum-pool-size=2"})
class PdfUploadIT {

    private static final byte[] CII = Samples.bytes("valid-cii.xml");
    private static final String TOO_COMPLEX = "{\"message\":\"This file is too complex to be read safely.\"}";

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private UploadGate uploadGate;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ApiClient api;

    @BeforeEach
    void setUp() {
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
        jdbc.update("DELETE FROM invoice");
        api = new ApiClient(port);
    }

    @Test
    void acceptsNormalAndLargePdfs() throws Exception {
        assertEquals(201, upload(TestPdfs.withAttachment("factur-x.xml", CII)).statusCode());
        HttpResponse<String> large = upload(TestPdfs.large(CII, 1500, 4_500_000));
        assertEquals(201, large.statusCode(), large.body());
        assertTrue(large.body().contains("\"number\":\"RE-2026-001\""), large.body());
    }

    @Test
    void refusesHostilePdfsWithAClearMessageAndStoresNothing() throws Exception {
        for (byte[] pdf : List.of(HostilePdfs.tableThatUnpacksTo600Mb(), HostilePdfs.tableWithTwoBillionEmptyEntries(),
                HostilePdfs.attachmentListOfEmptyLists(), HostilePdfs.slowAttachmentList(),
                TestPdfs.withAttachment("factur-x.xml", HostilePdfs.xmlWithTooManyElements(CII)))) {
            assertAnswer(400, TOO_COMPLEX, upload(pdf));
            assertAnswer(400, TOO_COMPLEX, api.uploadBytes(UPLOADER, "/api/drafts", "invoice.pdf", pdf));
        }
        assertAnswer(400, TOO_COMPLEX, upload(HostilePdfs.xmlWithTooManyElements(CII)));
        assertEquals(400, upload(HostilePdfs.nodesSharingOneAttachmentList()).statusCode());
        assertEquals(400, upload(HostilePdfs.encryptedWithHugeKey()).statusCode());
        assertEquals(400, upload(HostilePdfs.damagedAndEncryptedWithHugeKey()).statusCode());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM invoice", Integer.class));
        assertEquals(201, upload(Samples.bytes("valid-zugferd.pdf")).statusCode(), "normal files still work");
    }

    /** Its details are limited, or the invoice list, which loads them for 100 invoices, would need too much memory. */
    @Test
    void acceptsAnInvoiceWithThousandsOfProblemsAndReportsTheRealNumber() throws Exception {
        // Line 1 is fine, 19,000 lines are empty, and the wrong VAT total comes after them.
        byte[] xml = HostilePdfs.withExtra(Samples.bytes("wrong-vat.xml"), "<cac:InvoiceLine/>".repeat(19_000));
        HttpResponse<String> answer = upload(xml);
        assertEquals(201, answer.statusCode(), answer.body());
        String invoice = answer.headers().firstValue("Location").orElseThrow();
        int others = JSON.readTree(api.upload(UPLOADER, "wrong-vat.xml").body()).get("problemCount").asInt() - 1;

        for (JsonNode saved : List.of(JSON.readTree(answer.body()), JSON.readTree(api.get(UPLOADER, invoice).body()),
                JSON.readTree(api.get(UPLOADER, "/api/invoices").body()).get(1))) {
            assertEquals(19_000 + others, saved.get("problemCount").asInt());
            assertEquals(200, saved.get("findings").size());
            assertEquals("NEEDS_REVIEW", saved.get("status").asString());
            assertTrue(saved.get("findings").toString().contains("BR-CO-17"), "the VAT problem is not hidden");
            assertFalse(saved.get("findings").toString().contains("TOTAL"), "the extra row stays internal");
        }
        assertTrue(api.get(UPLOADER, invoice + "/history").body().contains((19_000 + others) + " finding(s)"));
        assertEquals(400, api.post(APPROVER, invoice + "/approve", "{}").statusCode(), "needs a comment, like others");
        HttpResponse<String> approved = api.post(APPROVER, invoice + "/approve", "{\"comment\":\"Checked by phone\"}");
        assertEquals(200, approved.statusCode(), approved.body());
    }

    @Test
    void answersBrokenUploadRequestsWithoutAServerError() throws Exception {
        for (String path : new String[] {"/api/invoices", "/api/drafts"}) {
            assertAnswer(400, "{\"message\":\"The request contains no complete file.\"}", api.post(UPLOADER, path, "{}"));
        }
        for (String date : new String[] {"+999999999-01-01", "-999999999-01-01", "2026-13-01", "26-1-1"}) {
            String xml = new String(Samples.bytes("valid.xml"), StandardCharsets.UTF_8)
                    .replaceFirst("<cbc:IssueDate>[^<]*", "<cbc:IssueDate>" + date);
            assertAnswer(400, "{\"message\":\"IssueDate is not a valid date (expected YYYY-MM-DD).\"}",
                    upload(xml.getBytes(StandardCharsets.UTF_8)));
        }
    }

    /** Both fixes together: a disabled user is refused before the file waits for its turn or is read. */
    @Test
    void aDisabledUserCannotUseTheUploadQueue() throws Exception {
        jdbc.update("""
                INSERT INTO app_user (username, password_hash, enabled, created_at, company_id)
                SELECT 'it-no-queue', password_hash, FALSE, now(), company_id FROM app_user WHERE username = ?
                ON CONFLICT (username) DO UPDATE SET password_hash = EXCLUDED.password_hash, enabled = FALSE
                """, UPLOADER);
        jdbc.update("INSERT INTO app_user_role (username, role) VALUES ('it-no-queue', 'UPLOADER') ON CONFLICT DO NOTHING");
        CountDownLatch finish = new CountDownLatch(1);
        CountDownLatch reading = new CountDownLatch(1);
        try (ExecutorService clients = Executors.newSingleThreadExecutor()) {
            clients.submit(() -> uploadGate.inTurn("someone", () -> {
                reading.countDown();
                try {
                    return finish.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    return false;
                }
            }));
            assertTrue(reading.await(5, TimeUnit.SECONDS));
            long start = System.nanoTime();
            assertEquals(401, api.uploadBytes("it-no-queue", "/api/invoices", "a.pdf", HostilePdfs.slowAttachmentList())
                    .statusCode());
            assertTrue((System.nanoTime() - start) / 1_000_000 < 3000, "did not wait in the queue");
            finish.countDown();
        }
    }

    @Test
    void manyPdfsWithHugeXmlAtOnceDoNotUseUpTheMemory() throws Exception {
        byte[] pdf = TestPdfs.withAttachment("factur-x.xml", HostilePdfs.xmlWithTooManyElements(CII));
        try (ExecutorService clients = Executors.newFixedThreadPool(12)) {
            List<Future<HttpResponse<String>>> answers = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                String user = i % 2 == 0 ? UPLOADER : UPLOADER_AND_APPROVER;
                answers.add(clients.submit(() -> api.uploadBytes(user, "/api/drafts", "invoice.pdf", pdf)));
            }
            for (Future<HttpResponse<String>> answer : answers) {
                assertAnswer(400, TOO_COMPLEX, answer.get());
            }
        }
        assertEquals(201, upload(Samples.bytes("valid-zugferd.pdf")).statusCode());
    }

    @Test
    void someoneWhoSendsManyHostileFilesDoesNotBlockOthers() throws Exception {
        byte[] hostile = HostilePdfs.slowAttachmentList();
        try (ExecutorService clients = Executors.newFixedThreadPool(15)) {
            List<Future<Integer>> flood = new ArrayList<>();
            for (int i = 0; i < 15; i++) {
                flood.add(clients.submit(() -> upload(hostile).statusCode()));
            }
            Thread.sleep(500);
            long start = System.nanoTime();
            for (String sample : new String[] {"valid-zugferd.pdf", "valid.xml", "valid-cii.xml"}) {
                HttpResponse<String> answer = api.upload(UPLOADER_AND_APPROVER, sample);
                assertEquals(201, answer.statusCode(), sample + ": " + answer.body());
            }
            long seconds = (System.nanoTime() - start) / 1_000_000_000;
            assertTrue(seconds < 20, "three uploads took " + seconds + " s");
            for (Future<Integer> answer : flood) {
                assertTrue(List.of(400, 503).contains(answer.get()), "status " + answer.get());
            }
        }
    }

    @Test
    void uploadsThatWaitForTheirTurnHoldNoDatabaseConnection() throws Exception {
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        try (ExecutorService clients = Executors.newFixedThreadPool(9)) {
            Future<Boolean> slow = clients.submit(() -> uploadGate.inTurn("someone", () -> {
                reading.countDown();
                try {
                    return finish.await(15, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    return false;
                }
            }));
            assertTrue(reading.await(5, TimeUnit.SECONDS));
            List<Future<Integer>> waiting = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                waiting.add(clients.submit(() -> upload(Samples.bytes("valid.xml")).statusCode()));
            }
            Thread.sleep(1500);
            long start = System.nanoTime();
            assertEquals(200, api.get(UPLOADER, "/api/invoices").statusCode());
            assertTrue((System.nanoTime() - start) / 1_000_000 < 3000, "other pages stay fast");
            finish.countDown();
            assertTrue(slow.get());
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> one : waiting) {
                statuses.add(one.get());
            }
            statuses.sort(null);
            assertEquals(List.of(201, 409, 409, 409, 409, 409, 409, 409), statuses);
        }
    }

    @Test
    void manyHostileUploadsAtOnceDoNotBreakTheServer() throws Exception {
        byte[] pdf = HostilePdfs.tableThatUnpacksTo600Mb();
        try (ExecutorService clients = Executors.newFixedThreadPool(8)) {
            List<Future<Integer>> answers = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                answers.add(clients.submit(() -> upload(pdf).statusCode()));
            }
            for (Future<Integer> answer : answers) {
                assertTrue(List.of(400, 503).contains(answer.get()), "status " + answer.get());
            }
        }
        assertEquals(200, api.getWithoutLogin("/api/health").statusCode());
        assertEquals(201, upload(TestPdfs.withAttachment("factur-x.xml", CII)).statusCode());
    }

    @Test
    void refusesDamagedPdfsAndOtherFileTypes() throws Exception {
        assertAnswer(400, "{\"message\":\"The PDF file is damaged or cannot be read.\"}",
                upload("%PDF-1.7 not really".getBytes(StandardCharsets.US_ASCII)));
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 0};
        assertAnswer(400, "{\"message\":\"The file is not valid XML.\"}", upload(png));
        assertEquals(400, upload(new byte[0]).statusCode());
    }

    @Test
    void refusesFilesAboveTheUploadLimitWithAMessage() throws Exception {
        assertAnswer(413, "{\"message\":\"The file is larger than 5 MB.\"}",
                upload(TestPdfs.large(CII, 1, 5 * 1024 * 1024 + 1000)));
    }

    @Test
    void aBusyReaderIsATemporaryProblem() {
        var answer = new ApiErrorHandler().uploadBusy(new UploadBusyException());
        assertEquals(503, answer.getStatusCode().value());
        assertEquals("5", answer.getHeaders().getFirst("Retry-After"));
    }

    private HttpResponse<String> upload(byte[] file) throws Exception {
        // The file name is wrong on purpose: only the content decides what a file is.
        return api.uploadBytes(UPLOADER, "/api/invoices", "invoice.xml", file);
    }

    private static void assertAnswer(int status, String body, HttpResponse<String> answer) {
        assertEquals(status, answer.statusCode(), answer.body());
        assertEquals(body, answer.body());
    }
}
