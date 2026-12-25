package dev.rameshnaik.einvoice.security;

import dev.rameshnaik.einvoice.domain.AuditAction;
import dev.rameshnaik.einvoice.persistence.AuditLog;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.stereotype.Component;

/**
 * Writes failed logins to the audit log, so guessing passwords leaves a trace. The audit table can never be
 * cleaned, so strangers must not be able to fill it: a blocked username gets one entry per block, not one per
 * attempt, and a typed username is stored with at most {@link #MAX_ACTOR_LENGTH} characters.
 */
@Component
public class LoginFailureAuditor {

    static final int MAX_ACTOR_LENGTH = 100;

    private final AuditLog auditLog;

    public LoginFailureAuditor(AuditLog auditLog) {
        this.auditLog = auditLog;
    }

    @EventListener
    public void onFailure(AbstractAuthenticationFailureEvent event) {
        String reason;
        if (event.getException() instanceof LoginThrottledException throttled) {
            if (!throttled.audit()) {
                return;
            }
            reason = "Blocked after too many failed logins; the password was not checked";
        } else if (event.getException() instanceof DisabledException) {
            reason = "Account is disabled";
        } else {
            reason = "Wrong username or password";
        }
        auditLog.record(actor(event.getAuthentication().getName()), AuditAction.LOGIN_FAILED, null, reason);
    }

    static String actor(String typed) {
        if (typed == null) {
            return "";
        }
        return typed.length() <= MAX_ACTOR_LENGTH ? typed : typed.substring(0, MAX_ACTOR_LENGTH) + "…";
    }
}
