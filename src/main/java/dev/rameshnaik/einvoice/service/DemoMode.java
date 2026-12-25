package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.domain.Role;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * A public demo (DEMO_MODE=true): creates one uploader and one approver whose password is published, so
 * visitors can try the whole flow. There is no demo admin, because an admin could create and disable users.
 * AI help cannot be on in demo mode: anyone could make the owner pay for it.
 */
@Component
@Order(2)
public class DemoMode implements ApplicationRunner {

    public static final String UPLOADER = "demo-uploader";
    public static final String APPROVER = "demo-approver";
    public static final Set<String> USERNAMES = Set.of(UPLOADER, APPROVER);

    private static final Logger LOG = LoggerFactory.getLogger(DemoMode.class);

    private final UserService users;
    private final boolean enabled;
    private final String password;

    public DemoMode(UserService users, @Value("${app.demo.enabled:false}") boolean enabled,
                    @Value("${app.demo.password:}") String password, @Value("${app.ai.enabled:false}") boolean ai) {
        if (enabled && ai) {
            throw new IllegalStateException("AI help cannot be switched on in demo mode: visitors could run up "
                    + "the bill. Set AI_ENABLED=false or DEMO_MODE=false.");
        }
        if (enabled && password.length() < UserService.MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException("Demo mode needs DEMO_PASSWORD, at least "
                    + UserService.MIN_PASSWORD_LENGTH + " characters. It is shown on the login page.");
        }
        this.users = users;
        this.enabled = enabled;
        this.password = password;
    }

    public boolean enabled() {
        return enabled;
    }

    /** What the login page shows. Empty when this is not a demo. */
    public Map<String, Object> info() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("demo", enabled);
        if (enabled) {
            info.put("users", Map.of(UPLOADER, "uploads invoices", APPROVER, "approves or rejects them"));
            info.put("password", password);
        }
        return info;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) {
            return;
        }
        // On every start, so the password on the login page is always the one that works.
        String uploader = users.ensureDemoUser(UPLOADER, password, EnumSet.of(Role.UPLOADER));
        String approver = users.ensureDemoUser(APPROVER, password, EnumSet.of(Role.APPROVER));
        LOG.warn("Demo mode is on: anyone can log in as {} ({}) and {} ({}). Do not use real invoices.",
                UPLOADER, uploader, APPROVER, approver);
    }
}
