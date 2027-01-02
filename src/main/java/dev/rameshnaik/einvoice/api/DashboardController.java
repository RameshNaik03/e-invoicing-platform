package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.domain.Role;
import dev.rameshnaik.einvoice.security.CurrentActor;
import dev.rameshnaik.einvoice.service.DashboardService;
import dev.rameshnaik.einvoice.service.DashboardService.DashboardData;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private static final Set<Integer> PERIODS = Set.of(7, 30, 90);

    private final DashboardService dashboard;

    public DashboardController(DashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping
    public DashboardData get(@RequestParam(defaultValue = "7") int days, @CurrentActor Actor actor,
                             Authentication authentication) {
        if (!PERIODS.contains(days)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "days must be 7, 30, or 90");
        }
        return dashboard.get(actor, days, has(authentication, Role.ADMIN), has(authentication, Role.APPROVER));
    }

    static boolean has(Authentication authentication, Role role) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_" + role));
    }
}
