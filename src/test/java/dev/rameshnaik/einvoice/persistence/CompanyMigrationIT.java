package dev.rameshnaik.einvoice.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Old data from before there were companies goes through V5 and V6 without a change. Uses a schema of its own. */
class CompanyMigrationIT {

    private static final String SCHEMA = "integration_test_migration";
    private static final String DEFAULT_COMPANY = CompanyRepository.DEFAULT_COMPANY.toString();
    private static final String SECOND_COMPANY = "INSERT INTO company (id, name) VALUES (gen_random_uuid(), 'Second')";
    private static final String OLD_STYLE_USER = "INSERT INTO app_user (username, password_hash, created_at) "
            + "VALUES ('%s', 'x', now())";

    private DriverManagerDataSource database;
    private JdbcTemplate jdbc;

    @BeforeEach
    void anOldDatabase() {
        String url = setting("DB_URL", "jdbc:postgresql://localhost:5432/einvoice");
        database = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA,
                setting("DB_USER", "einvoice"), setting("DB_PASSWORD", "local-dev-only"));
        jdbc = new JdbcTemplate(database);
        dropTheTestSchema();
        migrateTo("4");
        jdbc.update("INSERT INTO app_user (username, password_hash, enabled, created_at) VALUES "
                + "('old-uploader', 'hash-1', TRUE, now()), ('old-approver', 'hash-2', FALSE, now())");
        jdbc.update("INSERT INTO app_user_role VALUES ('old-uploader', 'UPLOADER'), ('old-approver', 'APPROVER')");
        // The first one is from before there were users, the second is decided, the third is open.
        jdbc.update("""
                INSERT INTO invoice (id, invoice_number, status, file_sha256, original_file, uploaded_at, uploaded_by,
                    decided_by, decided_at) VALUES
                (gen_random_uuid(), 'A', 'NEEDS_REVIEW', 'sha-1', 'file 1', now(), NULL, NULL, NULL),
                (gen_random_uuid(), 'B', 'APPROVED', 'sha-2', 'file 2', now(), 'old-uploader', 'old-approver', now()),
                (gen_random_uuid(), 'B', 'NEEDS_REVIEW', 'sha-3', 'file 3', now(), 'old-uploader', NULL, NULL)""");
        jdbc.update("INSERT INTO finding (invoice_id, code, severity, message) SELECT id, 'X', 'ERROR', 'x' FROM invoice");
        jdbc.update("INSERT INTO invoice_explanation SELECT id, 'a', 'b', 'c', 'm', 'old-uploader', now() FROM invoice");
        jdbc.update("INSERT INTO invoice_draft (id, status, file_sha256, original_file, extracted, model, created_by, "
                + "created_at, closed_at, invoice_id) SELECT gen_random_uuid(), 'CONFIRMED', 'sha-3', 'file 3', '{}', 'm', "
                + "'old-uploader', now(), now(), id FROM invoice WHERE file_sha256 = 'sha-3'");
        jdbc.update("INSERT INTO audit_event (occurred_at, actor, action, invoice_id) "
                + "SELECT now(), 'old-uploader', 'INVOICE_UPLOADED', id FROM invoice");
        jdbc.update("INSERT INTO audit_event (occurred_at, actor, action) VALUES (now(), 'unknown', 'LOGIN_FAILED')");
    }

    @AfterEach
    void dropTheTestSchema() {
        jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
    }

    @Test
    void oldDataIsKeptAndBelongsToTheDefaultCompany() {
        Map<String, String> before = content();

        migrateTo("5");
        assertEquals(before, content());
        migrateTo("6");
        assertEquals(before, content());
        migrateTo("7");
        assertEquals(before, content());

        for (String table : List.of("app_user", "invoice", "invoice_draft", "invoice_explanation", "audit_event")) {
            assertEquals(List.of(DEFAULT_COMPANY), jdbc.queryForList("SELECT DISTINCT company_id::text FROM " + table,
                    String.class), table);
        }
        assertEquals("Default Company", jdbc.queryForObject("SELECT name FROM company", String.class));
    }

    @Test
    void theAuditLogStaysAppendOnly() {
        migrateTo("6");
        for (String sql : List.of("UPDATE audit_event SET company_id = NULL", "DELETE FROM audit_event",
                "TRUNCATE audit_event")) {
            String message = assertThrows(DataAccessException.class, () -> jdbc.update(sql)).getMessage();
            assertTrue(message.contains("append-only"), message);
        }
    }

    @Test
    void aSecondCompanyIsPossibleOnlyAfterV6() {
        migrateTo("5");
        String message = assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(SECOND_COMPANY)).getMessage();
        assertTrue(message.contains("company_only_one_before_v6"), message);
        jdbc.update(OLD_STYLE_USER.formatted("before-v6")); // The version of the app before companies still works.

        migrateTo("6");
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(OLD_STYLE_USER.formatted("after-v6")));
        assertEquals(1, jdbc.update(SECOND_COMPANY));
    }

    /** Every old column of every old table, in a fixed order. The new columns are left out. */
    private Map<String, String> content() {
        Map<String, String> content = new TreeMap<>();
        for (String table : List.of("app_user", "app_user_role", "invoice", "finding", "invoice_draft",
                "invoice_explanation", "audit_event")) {
            content.put(table, jdbc.queryForObject("SELECT count(*) || ' ' || md5(string_agg(row, '|' ORDER BY row)) "
                    + "FROM (SELECT (to_jsonb(t) - 'company_id' - 'password_changed_at')::text AS row FROM " + table + " t) AS all_rows",
                    String.class));
        }
        return content;
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(database).defaultSchema(SCHEMA).target(version).load().migrate();
    }

    private static String setting(String name, String fallback) {
        String value = System.getenv(name);
        return value == null ? fallback : value;
    }
}
