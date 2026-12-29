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
 * Creates another company with its first admin from the NEW_COMPANY_* settings when the app starts. There is no request
 * for this on purpose: no login, not even an admin's, reaches beyond its own company.
 * <p>
 * If the settings are wrong, nothing is created and the log says why. The app still starts, because the companies that
 * already use it should not have to wait for the new one.
 */
@Component
@Order(3) // After BootstrapAdmin and DemoMode: the first company comes first.
public class NewCompany implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(NewCompany.class);

    private final UserService users;
    private final String name;
    private final String adminUsername;
    private final String adminPassword;

    public NewCompany(UserService users, @Value("${app.new-company.name:}") String name,
                      @Value("${app.new-company.admin-username:}") String adminUsername,
                      @Value("${app.new-company.admin-password:}") String adminPassword) {
        this.users = users;
        this.name = name;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (name.isBlank()) {
            return;
        }
        try {
            if (users.createCompany(name, adminUsername, adminPassword)) {
                LOG.info("Created the company '{}' with its first admin '{}'. You can remove the NEW_COMPANY_* settings now.",
                        name.strip(), adminUsername);
            } else {
                LOG.info("The company '{}' already exists. You can remove the NEW_COMPANY_* settings.", name.strip());
            }
        } catch (ActionRefusedException | DataAccessException e) {
            LOG.error("The company '{}' was not created: {}", name.strip(), e.getMessage());
        }
    }
}
