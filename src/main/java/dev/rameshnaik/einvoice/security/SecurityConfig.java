package dev.rameshnaik.einvoice.security;

import dev.rameshnaik.einvoice.persistence.UserRepository;
import dev.rameshnaik.einvoice.service.DemoMode;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationEventPublisher;
import org.springframework.security.authentication.DefaultAuthenticationEventPublisher;
import org.springframework.security.authentication.event.AuthenticationFailureLockedEvent;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * Who may call what, and how to log in. Two ways, both checked against the same users:
 * <ul>
 *   <li><b>Browser:</b> POST /api/login creates a session cookie (HttpOnly, SameSite=Strict). Because the
 *   browser sends that cookie by itself, every changing request also needs the CSRF token: the server puts it in
 *   the XSRF-TOKEN cookie and the frontend sends it back in the X-XSRF-TOKEN header.</li>
 *   <li><b>Scripts and curl:</b> HTTP Basic. Those requests carry an Authorization header, which a browser never
 *   adds to a forged cross-site request on its own: the 401 answer has no WWW-Authenticate challenge, so browsers
 *   never store a Basic password, and a cross-site request with such a header needs CORS, which is not enabled.
 *   So the CSRF check is skipped only for requests with an Authorization header and without a session. A request
 *   with a session always needs the token, whatever other headers it has.</li>
 * </ul>
 * Basic sends the password with every request, so the app listens only on 127.0.0.1 unless the prod profile runs it
 * behind an HTTPS proxy. Both ways of logging in go through the {@link LoginThrottle}.
 */
@Configuration
public class SecurityConfig {

    /** Only this server's own files; frames, objects and forms only towards ourselves. */
    static final String CONTENT_SECURITY_POLICY = "default-src 'self'; img-src 'self' data:; object-src 'none'; "
            + "frame-src 'self'; frame-ancestors 'self'; base-uri 'none'; form-action 'self'";

    @Bean
    public SecurityFilterChain api(HttpSecurity http, AuthenticationManager authenticationManager,
                                   UserRepository userRepository) throws Exception {
        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
        // Load the token on every request, so the XSRF-TOKEN cookie is always there for the frontend to read.
        csrfHandler.setCsrfRequestAttributeName(null);
        CookieCsrfTokenRepository csrfCookie = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfCookie.setCookieCustomizer(cookie -> cookie.sameSite("Strict").path("/"));

        http.authenticationManager(authenticationManager)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/csrf", "/api/health", "/api/demo").permitAll()
                        // The built screens (Docker image). They contain no data; every API call still needs a login.
                        .requestMatchers(HttpMethod.GET, "/", "/index.html", "/assets/**", "/favicon.ico").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/invoices").hasRole("UPLOADER")
                        .requestMatchers(HttpMethod.POST, "/api/invoices/*/approve", "/api/invoices/*/reject")
                        .hasRole("APPROVER")
                        .requestMatchers("/api/users", "/api/users/**", "/api/audit-events").hasRole("ADMIN")
            // Drafts are part of uploading: only uploaders send PDFs to the AI and confirm the result.
            .requestMatchers("/api/drafts", "/api/drafts/**").hasRole("UPLOADER")
                        .anyRequest().authenticated())
                .httpBasic(basic -> basic
                        .authenticationEntryPoint(pleaseLogIn())
                        // A Basic login is valid for this one request only and is never stored in a session,
                        // so script clients never get a session cookie (BrowserLoginIT checks this).
                        .securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(pleaseLogIn()))
                // Spring itself never creates a session. Only LoginController does, on purpose, at /api/login.
                // Every request still reads an existing session, so the browser stays logged in.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(context -> context.securityContextRepository(new DelegatingSecurityContextRepository(
                        new RequestAttributeSecurityContextRepository(), new HttpSessionSecurityContextRepository())))
                .requestCache(cache -> cache.disable())
                // A user disabled by an admin loses an open browser session at the next request.
                .addFilterBefore(new DisabledUserSessionFilter(userRepository), AuthorizationFilter.class)
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfCookie)
                        .csrfTokenRequestHandler(csrfHandler)
                        .ignoringRequestMatchers(request -> request.getHeader("Authorization") != null
                                && request.getSession(false) == null))
                // The draft screen shows the PDF in a frame next to the form. Only our own pages may frame it.
                // The policy allows only our own scripts and styles, so injected HTML could not run code. HSTS
                // (Spring's default) is sent on HTTPS requests, which behind the cloud proxy means all of them.
                .headers(headers -> headers
                        .frameOptions(frame -> frame.sameOrigin())
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY)))
                .logout(logout -> logout
                        .logoutUrl("/api/logout")
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessHandler((request, response, authentication) ->
                                response.setStatus(HttpServletResponse.SC_NO_CONTENT)));
        return http.build();
    }

    /**
     * One AuthenticationManager for Basic and for /api/login, so failed logins are audited and throttled the same
     * way.
     */
    @Bean
    public AuthenticationManager authenticationManager(UserDetailsService users, PasswordEncoder passwordEncoder,
                                                       AuthenticationEventPublisher eventPublisher,
                                                       LoginThrottle loginThrottle,
                                                       @Value("${app.demo.enabled:false}") boolean demo) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(passwordEncoder);
        Set<String> exempt = demo ? DemoMode.USERNAMES : Set.of();
        ProviderManager manager = new ProviderManager(new ThrottlingAuthenticationProvider(provider, loginThrottle, exempt));
        manager.setAuthenticationEventPublisher(eventPublisher);
        return manager;
    }

    @Bean
    public LoginThrottle loginThrottle() {
        return new LoginThrottle(Clock.systemUTC());
    }

    /** Spring's publisher, told that a blocked login is a failed login too, so the audit log records it. */
    @Bean
    public AuthenticationEventPublisher authenticationEventPublisher(ApplicationEventPublisher events) {
        DefaultAuthenticationEventPublisher publisher = new DefaultAuthenticationEventPublisher(events);
        publisher.setAdditionalExceptionMappings(
                Map.of(LoginThrottledException.class, AuthenticationFailureLockedEvent.class));
        return publisher;
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /** Stores BCrypt hashes with a {bcrypt} prefix, so the algorithm can be changed later without a reset. */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /**
     * A 401 without a WWW-Authenticate challenge, so browsers do not pop up their own login box. A blocked Basic
     * login gets 429 with Retry-After instead.
     */
    private static AuthenticationEntryPoint pleaseLogIn() {
        return (request, response, exception) -> {
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            if (exception instanceof LoginThrottledException throttled) {
                response.setStatus(429);
                response.setHeader("Retry-After", Long.toString(throttled.retryAfter().toSeconds()));
                response.getWriter().write("{\"message\":\"" + throttled.message() + "\"}");
                return;
            }
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.getWriter().write("{\"message\":\"Please log in.\"}");
        };
    }
}
