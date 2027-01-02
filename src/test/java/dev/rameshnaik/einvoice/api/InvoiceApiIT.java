package dev.rameshnaik.einvoice.api;

import static dev.rameshnaik.einvoice.persistence.CompanyRepository.DEFAULT_COMPANY;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.domain.InvoiceView;
import dev.rameshnaik.einvoice.persistence.InvoiceRepository;
import dev.rameshnaik.einvoice.persistence.StoredInvoice;
import java.lang.reflect.Proxy;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Starts the whole app against a real PostgreSQL database and calls it over HTTP.
 * It works in its own schema, so it never touches the invoices you uploaded yourself.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.schema=integration_test",
        "spring.flyway.default-schema=integration_test"})
class InvoiceApiIT {

    private static final Actor READER = new Actor(ApiClient.UPLOADER, DEFAULT_COMPANY);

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
    void theAmountsOfAProblemAreSavedAndShownInTheListToo() throws Exception {
        String location = upload("wrong-vat.xml").headers().firstValue("Location").orElseThrow();

        for (String body : List.of(get(location).body(), get("/api/invoices").body())) {
            assertTrue(body.contains("\"code\":\"BR-CO-17\""), body);
            assertTrue(body.contains("\"expected\":190.00,\"actual\":150.00"), body);
        }
    }

    @Test
    void anOldFindingWithoutAmountsKeepsOnlyItsMessage() throws Exception {
        String location = upload("wrong-vat.xml").headers().firstValue("Location").orElseThrow();
        jdbc.update("UPDATE finding SET expected_amount = NULL, actual_amount = NULL"); // As saved before V4.

        String body = get(location).body();

        assertTrue(body.contains("VAT at 19% should be 190.00, but the invoice says 150.00."), body);
        assertTrue(body.contains("\"expected\":null,\"actual\":null"), body);
    }

    @Test
    void theListNeedsTwoQueriesHoweverManyInvoicesThereAre() throws Exception {
        upload("wrong-vat.xml");
        assertEquals(2, queriesForTheList(1));

        upload("missing-fields.xml");
        upload("valid.xml");
        upload("same-number.xml");
        assertEquals(2, queriesForTheList(4));

        List<StoredInvoice> latest = new InvoiceRepository(jdbc).findPage(READER, InvoiceView.ALL, null);
        assertEquals(List.of("DUP-01", "", "BR-02 BR-DE-15 BR-CO-25", "BR-CO-17"), latest.stream()
                .map(invoice -> String.join(" ", invoice.findings().stream().map(finding -> finding.code()).toList())).toList(),
                "every invoice has its own findings, in order");
    }

    /** Counts the SQL statements the repository really sends. */
    private int queriesForTheList(int invoices) {
        AtomicInteger statements = new AtomicInteger();
        DataSource counting = new DelegatingDataSource(jdbc.getDataSource()) {
            @Override
            public Connection getConnection() throws SQLException {
                Connection real = super.getConnection();
                return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                        new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                            if (method.getName().equals("prepareStatement") || method.getName().equals("createStatement")) {
                                statements.incrementAndGet();
                            }
                            return method.invoke(real, args);
                        });
            }
        };
        assertEquals(invoices, new InvoiceRepository(new JdbcTemplate(counting)).findPage(READER, InvoiceView.ALL, null).size());
        return statements.get();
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
