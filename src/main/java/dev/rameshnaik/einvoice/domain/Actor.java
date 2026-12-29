package dev.rameshnaik.einvoice.domain;

import java.util.UUID;

/**
 * Who does something, and for which company. Both come from the account that is logged in, never from the request, so
 * nobody can choose another company.
 */
public record Actor(String username, UUID companyId) {
}
