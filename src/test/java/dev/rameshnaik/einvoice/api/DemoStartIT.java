package dev.rameshnaik.einvoice.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.rameshnaik.einvoice.EInvoicingApplication;
import dev.rameshnaik.einvoice.persistence.CompanyRepository;
import dev.rameshnaik.einvoice.service.DemoMode;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;

/** Demo mode starts only on a database that holds nothing but demo invoices. */
class DemoStartIT {

    private static final String SCHEMA = "integration_test_demo_start";

    @Test
    void startsOnlyWithoutInvoicesOfOtherUsers() {
        // Without demo mode first, so invoices left by a broken earlier run cannot get in the way.
        try (ConfigurableApplicationContext app = start(false)) {
            app.getBean(JdbcTemplate.class).update("DELETE FROM invoice");
        }
        try (ConfigurableApplicationContext app = start(true)) {
            JdbcTemplate jdbc = app.getBean(JdbcTemplate.class);
            jdbc.update("INSERT INTO app_user (username, password_hash, created_at, company_id) "
                    + "VALUES ('someone', 'x', now(), ?) ON CONFLICT DO NOTHING", CompanyRepository.DEFAULT_COMPANY);
            insertInvoice(jdbc, DemoMode.UPLOADER);
        }
        // A restart with its own invoices is fine. Then two that visitors must never see.
        try (ConfigurableApplicationContext app = start(true)) {
            JdbcTemplate jdbc = app.getBean(JdbcTemplate.class);
            insertInvoice(jdbc, "someone");
            insertInvoice(jdbc, null); // Uploaded before there were users.
        }

        Exception refused = assertThrows(Exception.class, () -> start(true).close());

        assertEquals("Demo mode cannot use this database: it contains 2 invoice(s) that demo-uploader did not create, "
                        + "and every visitor would see them. Use an empty database or set DEMO_MODE=false.",
                NestedExceptionUtils.getMostSpecificCause(refused).getMessage());
        // The same database without demo mode: nothing changes. Leaves it clean for the next run.
        try (ConfigurableApplicationContext app = start(false)) {
            app.getBean(JdbcTemplate.class).update("DELETE FROM invoice");
        }
    }

    private static ConfigurableApplicationContext start(boolean demo) {
        return new SpringApplicationBuilder(EInvoicingApplication.class).run("--server.port=0",
                "--spring.datasource.hikari.schema=" + SCHEMA, "--spring.flyway.default-schema=" + SCHEMA,
                "--app.demo.enabled=" + demo, "--app.demo.password=" + DemoModeIT.DEMO_PASSWORD);
    }

    private static void insertInvoice(JdbcTemplate jdbc, String uploader) {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO invoice (id, invoice_format, status, file_sha256, original_file, uploaded_at, "
                + "uploaded_by, company_id) VALUES (?::uuid, 'UNKNOWN', 'READY_FOR_APPROVAL', ?, ''::bytea, now(), "
                + "?, ?)", id, id, uploader, CompanyRepository.DEFAULT_COMPANY);
    }
}
