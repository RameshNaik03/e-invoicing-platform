package dev.rameshnaik.einvoice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Creates the first admin from BOOTSTRAP_ADMIN_USERNAME and BOOTSTRAP_ADMIN_PASSWORD when the app starts
 * with no users. The password is never in the code or in a migration. Once any user exists, this does nothing.
 */
@Component
@Order(1) // Before DemoMode, which adds users: the first admin is only created while there are none.
public class BootstrapAdmin implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(BootstrapAdmin.class);

    private final UserService userService;
    private final String username;
    private final String password;

    public BootstrapAdmin(UserService userService,
                          @Value("${app.bootstrap-admin.username:}") String username,
                          @Value("${app.bootstrap-admin.password:}") String password) {
        this.userService = userService;
        this.username = username;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (username.isBlank() || password.isBlank()) {
            if (userService.list().isEmpty()) {
                LOG.warn("There are no users yet, so nobody can log in. Set BOOTSTRAP_ADMIN_USERNAME and "
                        + "BOOTSTRAP_ADMIN_PASSWORD and restart to create the first admin.");
            }
            return;
        }
        if (userService.createFirstAdmin(username, password)) {
            LOG.info("Created the first admin '{}'. You can remove BOOTSTRAP_ADMIN_PASSWORD now.", username);
        }
    }
}
