package dev.rameshnaik.einvoice.api;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.Samples;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Starts the whole app against a real PostgreSQL database and calls it over HTTP.
 * It works in its own schema, so it never touches the invoices you uploaded yourself.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class InvoiceApiIT {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void createTheTestUsers() {
        ApiClient.ensureTestUsers(jdbc, passwordEncoder);
    }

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

    /** Since phase 3 every request needs a login. These tests act as a user with the UPLOADER role. */
    private HttpResponse<String> upload(String sample) throws Exception {
        return new ApiClient(port).upload(ApiClient.UPLOADER, sample);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return new ApiClient(port).get(ApiClient.UPLOADER, path);
    }
}
