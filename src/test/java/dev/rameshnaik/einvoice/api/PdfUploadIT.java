package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER;
import static dev.rameshnaik.einvoice.api.ApiClient.UPLOADER_AND_APPROVER;
import static org.junit.jupiter.api.Assertions.assertEquals;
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

    /** Otherwise the invoice list, which loads all findings, would need too much memory. */
    @Test
    void refusesInvoicesWithThousandsOfProblems() throws Exception {
        assertAnswer(400, "{\"message\":\"The invoice has more than 200 problems, so it was not saved. Please ask the "
                + "seller for a corrected file.\"}",
                upload(HostilePdfs.withExtra(Samples.bytes("valid.xml"), "<cac:InvoiceLine/>".repeat(19_000))));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM invoice", Integer.class));
        assertEquals(201, upload(HostilePdfs.withExtra(Samples.bytes("valid.xml"), "<cac:InvoiceLine/>".repeat(50)))
                .statusCode());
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
