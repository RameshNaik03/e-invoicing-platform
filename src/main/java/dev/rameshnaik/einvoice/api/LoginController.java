package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.api.AccountController.Me;
import dev.rameshnaik.einvoice.persistence.CompanyRepository;
import dev.rameshnaik.einvoice.security.CompanyUser;
import dev.rameshnaik.einvoice.security.LoginThrottledException;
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

/** Browser login with a session cookie. Logout is handled by Spring Security at POST /api/logout. */
@RestController
public class LoginController {

    public record LoginRequest(String username, String password) {
    }

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final CompanyRepository companies;

    public LoginController(AuthenticationManager authenticationManager,
                           SecurityContextRepository securityContextRepository, CompanyRepository companies) {
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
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
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(login.username(), login.password()));
        } catch (LoginThrottledException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header("Retry-After", Long.toString(e.retryAfter().toSeconds()))
                    .body(Map.of("message", e.message()));
        } catch (AuthenticationException e) {
            // The same answer for a wrong name, a wrong password and a disabled account, so nobody can probe
            // which accounts exist. The audit log records the real reason.
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Wrong username or password."));
        }
        // A new session for every login, so a session id planted before the login is worthless.
        HttpSession old = request.getSession(false);
        if (old != null) {
            old.invalidate();
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        CompanyUser user = (CompanyUser) authentication.getPrincipal();
        return ResponseEntity.ok(Me.of(authentication, companies.name(user.getActor().companyId())));
    }
}
