package dev.rameshnaik.einvoice.security;

import java.util.Set;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;

/**
 * Puts the {@link LoginThrottle} in front of the real password check. Basic logins and browser logins both go
 * through here. A blocked username is refused before its password is even looked at.
 */
class ThrottlingAuthenticationProvider implements AuthenticationProvider {

    private final AuthenticationProvider passwordCheck;
    private final LoginThrottle throttle;
    /** Accounts whose password is public anyway (the demo users): throttling them would only let anyone lock them. */
    private final Set<String> exempt;

    ThrottlingAuthenticationProvider(AuthenticationProvider passwordCheck, LoginThrottle throttle, Set<String> exempt) {
        this.passwordCheck = passwordCheck;
        this.throttle = throttle;
        this.exempt = exempt;
    }

    @Override
    public Authentication authenticate(Authentication authentication) throws AuthenticationException {
        String username = authentication.getName();
        if (exempt.contains(username)) {
            return passwordCheck.authenticate(authentication);
        }
        throttle.refuse(username).ifPresent(refusal -> {
            throw new LoginThrottledException(refusal.retryAfter(), refusal.firstOfBlock());
        });
        try {
            Authentication result = passwordCheck.authenticate(authentication);
            throttle.recordSuccess(username);
            return result;
        } catch (BadCredentialsException e) {
            // Only a wrong name or password counts. A disabled account is not a guess.
            throttle.recordFailure(username);
            throw e;
        }
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return passwordCheck.supports(authentication);
    }
}
