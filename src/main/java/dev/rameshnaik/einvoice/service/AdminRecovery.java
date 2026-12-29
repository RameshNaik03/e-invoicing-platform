package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.domain.ActionRefusedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * For an admin who forgot the password: sets a new one from the RESET_ADMIN_* settings when the app starts. Only someone
 * who controls the server can do this. There is no "forgot password" page, because the app knows no email address and so
 * could not check who asks. If the settings are wrong, nothing changes and the log says why.
 */
@Component
@Order(4)
public class AdminRecovery implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(AdminRecovery.class);

    private final UserService users;
    private final String username;
    private final String password;

    public AdminRecovery(UserService users, @Value("${app.reset-admin.username:}") String username,
                         @Value("${app.reset-admin.password:}") String password) {
        this.users = users;
        this.username = username;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (username.isBlank()) {
            return;
        }
        try {
            boolean changed = users.recoverAdmin(username, password);
            LOG.warn("The password of the admin '{}' {}. Remove the RESET_ADMIN_* settings now: while they are set, "
                    + "every start sets this password again.", username, changed ? "was reset" : "is already the new one");
        } catch (ActionRefusedException | DataAccessException e) {
            LOG.error("The password of '{}' was not reset: {}", username, e.getMessage());
        }
    }
}
