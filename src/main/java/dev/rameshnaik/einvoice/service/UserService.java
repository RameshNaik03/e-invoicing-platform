package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.domain.ActionRefusedException;
import dev.rameshnaik.einvoice.domain.ActionRefusedException.Reason;
import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.domain.AuditAction;
import dev.rameshnaik.einvoice.domain.Role;
import dev.rameshnaik.einvoice.persistence.AuditLog;
import dev.rameshnaik.einvoice.persistence.CompanyRepository;
import dev.rameshnaik.einvoice.persistence.UserRepository;
import dev.rameshnaik.einvoice.security.LoginThrottle;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates and disables users, and changes their passwords. There is no self-registration: an admin creates every
 * account, always in their own company. Users of other companies do not exist for them.
 */
@Service
public class UserService {

    /** What the API shows about a user. The password hash is never part of it. */
    public record UserSummary(String username, Set<Role> roles, boolean enabled, Instant createdAt) {
    }

    private static final Pattern USERNAME = Pattern.compile("[a-z0-9._-]{3,50}");
    static final int MIN_PASSWORD_LENGTH = 12;
    /** BCrypt only uses the first 72 bytes of a password, so longer ones are refused instead of cut silently. */
    static final int MAX_PASSWORD_BYTES = 72;
    static final int MAX_COMPANY_NAME_LENGTH = 200;

    private final CompanyRepository companies;
    private final UserRepository users;
    private final AuditLog auditLog;
    private final PasswordEncoder passwordEncoder;
    private final LoginThrottle loginThrottle;

    public UserService(CompanyRepository companies, UserRepository users, AuditLog auditLog,
                       PasswordEncoder passwordEncoder, LoginThrottle loginThrottle) {
        this.loginThrottle = loginThrottle;
        this.companies = companies;
        this.users = users;
        this.auditLog = auditLog;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public UserSummary create(String username, String password, Set<Role> roles, Actor actor) {
        if (username == null || !USERNAME.matcher(username).matches()) {
            throw new ActionRefusedException(Reason.INVALID_INPUT,
                    "The username must be 3 to 50 characters: lower-case letters, digits, dot, dash or underscore.");
        }
        checkPassword(password);
        if (roles == null || roles.isEmpty()) {
            throw new ActionRefusedException(Reason.INVALID_INPUT, "A user needs at least one role.");
        }
        Set<Role> copy = EnumSet.copyOf(roles);
        try {
            users.create(actor.companyId(), username, passwordEncoder.encode(password), copy, Instant.now());
        } catch (DuplicateKeyException e) {
            throw new ActionRefusedException(Reason.CONFLICT, "The username " + username + " is already taken.");
        }
        auditLog.record(actor, AuditAction.USER_CREATED, null, "User " + username + " with roles " + copy);
        return summary(username);
    }

    private static void checkPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new ActionRefusedException(Reason.INVALID_INPUT,
                    "The password must be at least " + MIN_PASSWORD_LENGTH + " characters long.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new ActionRefusedException(Reason.INVALID_INPUT,
                    "The password is too long (at most " + MAX_PASSWORD_BYTES + " bytes).");
        }
    }

    /**
     * Gives a user of the admin's company a new password. Their open sessions end, and a block after too many wrong
     * passwords is lifted. Not for the own account: someone at an unlocked screen could take it over that way.
     */
    @Transactional
    public UserSummary resetPassword(String username, String password, Actor actor) {
        if (username.equals(actor.username())) {
            throw new ActionRefusedException(Reason.INVALID_INPUT,
                    "You cannot reset your own password here. Use \"Change password\" instead.");
        }
        checkPassword(password);
        if (!users.resetPassword(actor.companyId(), username, passwordEncoder.encode(password), Instant.now())) {
            throw new ActionRefusedException(Reason.NOT_FOUND, "There is no user " + username + ".");
        }
        auditLog.record(actor, AuditAction.PASSWORD_RESET, null, "User " + username);
        loginThrottle.recordSuccess(username);
        return summary(username);
    }

    /** Users change their own password. The caller has already checked the current one, see LoginController. */
    @Transactional
    public void changeOwnPassword(String currentPassword, String newPassword, Actor actor) {
        checkPassword(newPassword);
        if (newPassword.equals(currentPassword)) {
            throw new ActionRefusedException(Reason.INVALID_INPUT, "The new password must be different from the current one.");
        }
        users.resetPassword(actor.companyId(), actor.username(), passwordEncoder.encode(newPassword), Instant.now());
        auditLog.record(actor, AuditAction.PASSWORD_RESET, null, "Changed their own password");
    }

    /**
     * A new password for an admin who cannot log in. Only called at the start of the app, see AdminRecovery: no request
     * may reach this. Returns false if the account already has this password.
     */
    @Transactional
    public boolean recoverAdmin(String username, String password) {
        checkPassword(password);
        var stored = users.find(username).filter(user -> user.enabled() && user.roles().contains(Role.ADMIN))
                .orElseThrow(() -> new ActionRefusedException(Reason.NOT_FOUND, "There is no active admin with this name."));
        if (passwordEncoder.matches(password, stored.passwordHash())) {
            return false;
        }
        users.resetPassword(stored.companyId(), username, passwordEncoder.encode(password), Instant.now());
        auditLog.record(new Actor("admin-recovery", stored.companyId()), AuditAction.PASSWORD_RESET, null,
                "User " + username);
        return true;
    }

    /** A disabled user can no longer log in. Their name stays in the audit log and on their invoices. */
    @Transactional
    public UserSummary disable(String username, Actor actor) {
        if (username.equals(actor.username())) {
            throw new ActionRefusedException(Reason.INVALID_INPUT,
                    "You cannot disable your own account. Ask another admin.");
        }
        if (!users.disable(actor.companyId(), username)) {
            throw new ActionRefusedException(Reason.NOT_FOUND, "There is no user " + username + ".");
        }
        auditLog.record(actor, AuditAction.USER_DISABLED, null, "User " + username);
        return summary(username);
    }

    public List<UserSummary> list(Actor actor) {
        return users.findAll(actor.companyId()).stream()
                .map(user -> new UserSummary(user.username(), user.roles(), user.enabled(), user.createdAt()))
                .toList();
    }

    /**
     * For the public demo: makes sure the user exists, is enabled and has exactly this password, even after
     * DEMO_PASSWORD was changed. Returns what it had to do, for the start-up log.
     */
    @Transactional
    public String ensureDemoUser(String username, String password, Set<Role> roles) {
        var stored = users.find(username);
        if (stored.isEmpty()) {
            create(username, password, roles, new Actor("demo-setup", CompanyRepository.DEFAULT_COMPANY));
            return "created";
        }
        if (stored.get().enabled() && passwordEncoder.matches(password, stored.get().passwordHash())) {
            return "unchanged";
        }
        users.resetPasswordAndEnable(username, passwordEncoder.encode(password));
        return "password reset to DEMO_PASSWORD and enabled";
    }

    /** Creates the first admin, but only while there are no users at all. Returns true if it did. */
    @Transactional
    public boolean createFirstAdmin(String username, String password) {
        if (!users.isEmpty()) {
            return false;
        }
        create(username, password, EnumSet.of(Role.ADMIN), new Actor("bootstrap", CompanyRepository.DEFAULT_COMPANY));
        return true;
    }

    public boolean noUsers() {
        return users.isEmpty();
    }

    /**
     * Creates another company with its first admin, both or none. Returns false if the company already exists. Only
     * called at the start of the app, see NewCompany: no request may reach this.
     */
    @Transactional
    public boolean createCompany(String name, String adminUsername, String adminPassword) {
        String stripped = name.strip();
        if (stripped.isEmpty() || stripped.length() > MAX_COMPANY_NAME_LENGTH) {
            throw new ActionRefusedException(Reason.INVALID_INPUT,
                    "The company name must be 1 to " + MAX_COMPANY_NAME_LENGTH + " characters long.");
        }
        if (users.isEmpty()) {
            throw new ActionRefusedException(Reason.CONFLICT, "Create the first admin with BOOTSTRAP_ADMIN_* first.");
        }
        if (companies.exists(stripped)) {
            return false;
        }
        create(adminUsername, adminPassword, EnumSet.of(Role.ADMIN),
                new Actor("new-company-setup", companies.create(stripped)));
        return true;
    }

    private UserSummary summary(String username) {
        return users.find(username)
                .map(user -> new UserSummary(user.username(), user.roles(), user.enabled(), user.createdAt()))
                .orElseThrow();
    }
}
