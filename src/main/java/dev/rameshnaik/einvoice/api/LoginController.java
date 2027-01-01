package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.api.AccountController.Me;
import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.persistence.CompanyRepository;
import dev.rameshnaik.einvoice.security.CompanyUser;
import dev.rameshnaik.einvoice.security.CurrentActor;
import dev.rameshnaik.einvoice.security.LoginThrottledException;
import dev.rameshnaik.einvoice.service.DemoMode;
import dev.rameshnaik.einvoice.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Browser login with a session cookie, and changing the own password. Logout is handled by Spring Security at POST /api/logout. */
@RestController
public class LoginController {

    public record LoginRequest(String username, String password) {
    }

    public record ChangePasswordRequest(String currentPassword, String newPassword) {
    }

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final UserService users;
    private final DemoMode demoMode;
    private final CompanyRepository companies;

    public LoginController(AuthenticationManager authenticationManager,
                           SecurityContextRepository securityContextRepository, UserService users,
                           DemoMode demoMode, CompanyRepository companies) {
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.users = users;
        this.demoMode = demoMode;
        this.companies = companies;
    }

    /** Makes sure the XSRF-TOKEN cookie is set before the first changing request, such as the login itself. */
    @GetMapping("/api/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName());
    }

    @PostMapping("/api/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest login, HttpServletRequest request,
                                   HttpServletResponse response) {
        Authentication authentication;
        try {
            authentication = check(login.username(), login.password());
        } catch (LoginThrottledException e) {
            return throttled(e);
        } catch (AuthenticationException e) {
            // The same answer for a wrong name, a wrong password and a disabled account, so nobody can probe
            // which accounts exist. The audit log records the real reason.
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Wrong username or password."));
        }
        startSession(authentication, request, response);
        return ResponseEntity.ok(me(authentication));
    }

    /**
     * Needs the current password, so nobody can take over an account at an unlocked screen. It is checked like a login:
     * wrong ones are counted and audited. All other sessions of the user end; the browser that asked stays logged in.
     */
    @PostMapping("/api/me/password")
    public ResponseEntity<?> changePassword(@RequestBody ChangePasswordRequest change, @CurrentActor Actor actor,
                                            HttpServletRequest request, HttpServletResponse response) {
        demoMode.refusePasswordChange(actor.username());
        try {
            check(actor.username(), change.currentPassword());
        } catch (LoginThrottledException e) {
            return throttled(e);
        } catch (AuthenticationException e) {
            // Not 401: the user is logged in, and the screens would show the login page.
            return ResponseEntity.badRequest().body(Map.of("message", "The current password is wrong."));
        }
        users.changeOwnPassword(change.currentPassword(), change.newPassword(), actor);
        Authentication authentication = check(actor.username(), change.newPassword());
        if (request.getSession(false) != null) { // Scripts with HTTP Basic never get a session.
            startSession(authentication, request, response);
        }
        return ResponseEntity.ok(me(authentication));
    }

    private Me me(Authentication authentication) {
        CompanyUser user = (CompanyUser) authentication.getPrincipal();
        return Me.of(authentication, companies.name(user.getActor().companyId()));
    }

    private Authentication check(String username, String password) {
        return authenticationManager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(username, password));
    }

    private static ResponseEntity<?> throttled(LoginThrottledException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", Long.toString(e.retryAfter().toSeconds()))
                .body(Map.of("message", e.message()));
    }

    /** A new session for every login, so a session id planted before the login is worthless. */
    private void startSession(Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
        HttpSession old = request.getSession(false);
        if (old != null) {
            old.invalidate();
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
    }
}
