package dev.rameshnaik.einvoice.persistence;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** The companies that share this server. Each one sees only its own users, invoices and audit events. */
@Repository
public class CompanyRepository {

    /** Created by the migration. Holds everything from the time before there were companies. */
    public static final UUID DEFAULT_COMPANY = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final JdbcTemplate jdbc;

    public CompanyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Upper and lower case make no difference. */
    public boolean exists(String name) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM company WHERE lower(name) = lower(?))",
                Boolean.class, name));
    }

    public String name(UUID id) {
        return jdbc.queryForObject("SELECT name FROM company WHERE id = ?", String.class, id);
    }

    /** Throws DuplicateKeyException if the name is taken. */
    public UUID create(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO company (id, name) VALUES (?, ?)", id, name);
        return id;
    }
}
