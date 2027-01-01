package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.domain.ActionRefusedException;
import dev.rameshnaik.einvoice.domain.ActionRefusedException.Reason;
import dev.rameshnaik.einvoice.domain.ApprovalPolicy.Decision;
import dev.rameshnaik.einvoice.domain.Role;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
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
 * AI help cannot be on in demo mode: anyone could make the owner pay for it. Visitors share the two logins, so
 * they can neither upload files nor type free text: nobody ever sees something a stranger brought along.
 */
@Component
@Order(2)
public class DemoMode implements ApplicationRunner {

    public static final String UPLOADER = "demo-uploader";
    public static final String APPROVER = "demo-approver";
    public static final Set<String> USERNAMES = Set.of(UPLOADER, APPROVER);

    /** The only comments the demo accepts, because every visitor sees them. */
    public static final List<String> APPROVE_COMMENTS = List.of("Checked with the supplier",
            "Checked against the order", "Small difference, accepted");
    public static final List<String> REJECT_REASONS = List.of("Wrong VAT amount", "Missing information",
            "Not our order");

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

    /** Stops file uploads and AI drafts, for every user. Does nothing outside demo mode. */
    void refuseFiles() {
        if (enabled) {
            throw new ActionRefusedException(Reason.FORBIDDEN,
                    "This is a public demo: files cannot be uploaded. Create a sample invoice instead.");
        }
    }

    /** The demo users share one published password. If a visitor could change it, nobody else could log in. */
    public void refusePasswordChange(String username) {
        if (enabled && USERNAMES.contains(username)) {
            throw new ActionRefusedException(Reason.FORBIDDEN,
                    "This is a public demo: the password of the demo users cannot be changed.");
        }
    }

    /** In the demo a comment must be one of the fixed texts. No comment (null) is left to the ApprovalPolicy. */
    void checkComment(Decision decision, String comment) {
        List<String> allowed = decision == Decision.APPROVE ? APPROVE_COMMENTS : REJECT_REASONS;
        if (enabled && comment != null && !allowed.contains(comment)) {
            throw new ActionRefusedException(Reason.INVALID_INPUT,
                    "This is a public demo: choose one of these texts: " + String.join("; ", allowed) + ".");
        }
    }

    /** What the screens show. Empty when this is not a demo. */
    public Map<String, Object> info() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("demo", enabled);
        if (enabled) {
            Map<String, String> users = new LinkedHashMap<>(); // In the order a visitor needs them.
            users.put(UPLOADER, "creates sample invoices");
            users.put(APPROVER, "approves or rejects them");
            info.put("users", users);
            info.put("password", password);
            info.put("approveComments", APPROVE_COMMENTS);
            info.put("rejectReasons", REJECT_REASONS);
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
