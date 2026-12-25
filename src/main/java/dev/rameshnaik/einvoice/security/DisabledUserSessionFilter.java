package dev.rameshnaik.einvoice.security;

import dev.rameshnaik.einvoice.persistence.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * A browser session remembers who logged in. If an admin disables that user later, the session must stop working
 * at once, not when it times out. So every request that comes with a session checks the account again (one small
 * query). Basic requests need no check: their password is checked against the database on every request anyway.
 * <p>
 * Created in SecurityConfig, not a @Component, so Spring Boot does not also run it outside the security chain.
 */
class DisabledUserSessionFilter extends OncePerRequestFilter {

    private final UserRepository users;

    DisabledUserSessionFilter(UserRepository users) {
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (session != null && request.getHeader("Authorization") == null && authentication != null
                && authentication.isAuthenticated() && !(authentication instanceof AnonymousAuthenticationToken)) {
            boolean stillAllowed = users.find(authentication.getName()).map(UserRepository.StoredUser::enabled)
                    .orElse(false);
            if (!stillAllowed) {
                session.invalidate();
                SecurityContextHolder.clearContext();
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                response.getWriter().write("{\"message\":\"Please log in.\"}");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
