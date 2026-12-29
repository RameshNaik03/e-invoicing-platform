package dev.rameshnaik.einvoice.security;

import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.persistence.UserRepository.StoredUser;
import java.util.Objects;
import java.util.UUID;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.User;

/** The logged-in user, who always belongs to one company. Controllers get it as an {@link Actor}. */
public class CompanyUser extends User {

    private final UUID companyId;

    CompanyUser(StoredUser user) {
        super(user.username(), user.passwordHash(), user.enabled(), true, true, true, AuthorityUtils.createAuthorityList(
                user.roles().stream().map(role -> "ROLE_" + role.name()).toArray(String[]::new)));
        this.companyId = Objects.requireNonNull(user.companyId());
    }

    public Actor getActor() {
        return new Actor(getUsername(), companyId);
    }
}
