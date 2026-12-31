package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.domain.AuditEvent;
import dev.rameshnaik.einvoice.persistence.CompanyRepository;
import dev.rameshnaik.einvoice.security.CurrentActor;
import dev.rameshnaik.einvoice.service.AuditService;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Who am I, and (for admins) the audit log. */
@RestController
public class AccountController {

    public record Me(String username, List<String> roles, String companyName) {

        static Me of(Authentication authentication, String companyName) {
            List<String> roles = authentication.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .filter(name -> name.startsWith("ROLE_"))
                    .map(name -> name.substring("ROLE_".length()))
                    .sorted()
                    .toList();
            return new Me(authentication.getName(), roles, companyName);
        }
    }

    private final AuditService auditService;
    private final CompanyRepository companies;

    public AccountController(AuditService auditService, CompanyRepository companies) {
        this.auditService = auditService;
        this.companies = companies;
    }

    @GetMapping("/api/me")
    public Me me(Authentication authentication, @CurrentActor Actor actor) {
        return Me.of(authentication, companies.name(actor.companyId()));
    }

    @GetMapping("/api/audit-events")
    public List<AuditEvent> auditEvents(@CurrentActor Actor admin) {
        return auditService.latest(admin);
    }
}
