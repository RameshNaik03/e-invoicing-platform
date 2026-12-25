package dev.rameshnaik.einvoice.api;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.Samples;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Starts the whole app against a real PostgreSQL database and calls it over HTTP.
 * It works in its own schema, so it never touches the invoices you uploaded yourself.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class InvoiceApiIT {

    private static final String BOUNDARY = "test-boundary";

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void emptyTheTestTables() {
        assertEquals("integration_test", jdbc.queryForObject("SELECT current_schema()", String.class));
        jdbc.update("DELETE FROM invoice");
    }

    @Test
    void savesAValidInvoiceAndListsIt() throws Exception {
        HttpResponse<String> created = upload("valid.xml");
        assertEquals(201, created.statusCode());
        assertTrue(created.body().contains("READY_FOR_APPROVAL"));

        String location = created.headers().firstValue("Location").orElseThrow();
        assertTrue(get(location).body().contains("RE-2026-001"));
        assertTrue(get("/api/invoices").body().contains("RE-2026-001"));
    }

    @Test
    void savesAValidCiiInvoice() throws Exception {
        HttpResponse<String> created = upload("valid-cii.xml");
        assertEquals(201, created.statusCode());
        assertTrue(created.body().contains("READY_FOR_APPROVAL"));
        assertTrue(created.body().contains("RE-2026-001"));
    }

    @Test
    void savesAZugferdPdfAndKeepsTheOriginalPdf() throws Exception {
        HttpResponse<String> created = upload("valid-zugferd.pdf");
        assertEquals(201, created.statusCode());
        assertTrue(created.body().contains("READY_FOR_APPROVAL"));
        assertTrue(created.body().contains("RE-2026-001"));
        byte[] stored = jdbc.queryForObject("SELECT original_file FROM invoice", byte[].class);
        assertArrayEquals(Samples.bytes("valid-zugferd.pdf"), stored);
    }

    @Test
    void rejectsTheSameFileTwice() throws Exception {
        upload("valid.xml");
        assertEquals(409, upload("valid.xml").statusCode());
    }

    @Test
    void flagsTheSameInvoiceNumberFromTheSameSeller() throws Exception {
        upload("valid.xml");
        HttpResponse<String> second = upload("same-number.xml");
        assertEquals(201, second.statusCode());
        assertTrue(second.body().contains("DUP-01"));
        assertTrue(second.body().contains("NEEDS_REVIEW"));
    }

    private HttpResponse<String> upload(String sample) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + sample
                + "\"\r\nContent-Type: application/xml\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(Samples.bytes(sample));
        body.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return http.send(HttpRequest.newBuilder(uri("/api/invoices"))
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(uri(path)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
