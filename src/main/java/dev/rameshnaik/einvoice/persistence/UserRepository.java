package dev.rameshnaik.einvoice.persistence;

import dev.rameshnaik.einvoice.domain.Role;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Users, their roles and their company. Users are never deleted, only disabled, so the audit log always names a real account. */
@Repository
public class UserRepository {

    /** A user as stored. The password hash never leaves the server: the API uses UserSummary. */
    public record StoredUser(String username, String passwordHash, boolean enabled, Set<Role> roles,
                             Instant createdAt, UUID companyId, Instant passwordChangedAt) {
    }

    private final JdbcTemplate jdbc;

    public UserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isEmpty() {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM app_user", Integer.class);
        return count == null || count == 0;
    }

    /** Throws DuplicateKeyException if the username is taken. */
    public void create(UUID companyId, String username, String passwordHash, Set<Role> roles, Instant createdAt) {
        jdbc.update("INSERT INTO app_user (username, password_hash, enabled, created_at, company_id) "
                + "VALUES (?, ?, TRUE, ?, ?)",
                username, passwordHash, OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC), companyId);
        for (Role role : roles) {
            jdbc.update("INSERT INTO app_user_role (username, role) VALUES (?, ?)", username, role.name());
        }
    }

    /** Sets a new password hash and enables the user again. Only used for the demo users. */
    public boolean resetPasswordAndEnable(String username, String passwordHash) {
        return jdbc.update("UPDATE app_user SET password_hash = ?, enabled = TRUE WHERE username = ?",
                passwordHash, username) == 1;
    }

    /** Ends the open sessions of the user too, see DisabledUserSessionFilter. A disabled user stays disabled. */
    public boolean resetPassword(UUID companyId, String username, String passwordHash, Instant changedAt) {
        return jdbc.update("UPDATE app_user SET password_hash = ?, password_changed_at = ? "
                        + "WHERE username = ? AND company_id = ?",
                passwordHash, OffsetDateTime.ofInstant(changedAt, ZoneOffset.UTC), username, companyId) == 1;
    }

    public boolean disable(UUID companyId, String username) {
        return jdbc.update("UPDATE app_user SET enabled = FALSE WHERE username = ? AND company_id = ?",
                username, companyId) == 1;
    }

    /**
     * In any company, because a username exists only once and the login does not ask for a company.
     * One query for the user and the roles. A second query for each row would need a second connection while the first
     * is still in use, and simultaneous requests could then block each other for good.
     */
    public Optional<StoredUser> find(String username) {
        return jdbc.query("""
                SELECT username, password_hash, enabled, created_at, company_id, password_changed_at,
                    ARRAY(SELECT role FROM app_user_role r WHERE r.username = u.username) AS roles
                FROM app_user u WHERE username = ?
                """, (rs, row) -> new StoredUser(rs.getString("username"), rs.getString("password_hash"),
                        rs.getBoolean("enabled"), roles((String[]) rs.getArray("roles").getArray()),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("company_id", UUID.class),
                        instant(rs.getObject("password_changed_at", OffsetDateTime.class))), username)
                .stream().findFirst();
    }

    public List<StoredUser> findAll(UUID companyId) {
        List<String> names = jdbc.queryForList("SELECT username FROM app_user WHERE company_id = ? ORDER BY username",
                String.class, companyId);
        return names.stream().map(name -> find(name).orElseThrow()).toList();
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static Set<Role> roles(String[] names) {
        Set<Role> roles = EnumSet.noneOf(Role.class);
        for (String name : names) {
            roles.add(Role.valueOf(name));
        }
        return roles;
    }
}
