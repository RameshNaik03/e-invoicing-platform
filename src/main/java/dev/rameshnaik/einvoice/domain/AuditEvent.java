package dev.rameshnaik.einvoice.domain;

import java.time.Instant;
import java.util.UUID;

/** One line of the audit log: who did what, when, and to which invoice (if any). */
public record AuditEvent(long id, Instant occurredAt, String actor, AuditAction action, UUID invoiceId,
                         String details) {
}
