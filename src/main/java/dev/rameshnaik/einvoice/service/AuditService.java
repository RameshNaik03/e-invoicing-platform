package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.domain.AuditEvent;
import dev.rameshnaik.einvoice.persistence.AuditLog;
import java.util.List;
import org.springframework.stereotype.Service;

/** Reads the audit log. Events are written by the services that make the changes, in the same transaction. */
@Service
public class AuditService {

    private final AuditLog auditLog;

    public AuditService(AuditLog auditLog) {
        this.auditLog = auditLog;
    }

    public List<AuditEvent> latest() {
        return auditLog.latest();
    }
}
