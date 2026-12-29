package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.domain.Role;
import dev.rameshnaik.einvoice.security.CurrentActor;
import dev.rameshnaik.einvoice.service.UserService;
import dev.rameshnaik.einvoice.service.UserService.UserSummary;
import java.net.URI;
import java.util.List;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** User management. Only admins get here (see SecurityConfig). */
@RestController
@RequestMapping("/api/users")
public class UserController {

    public record CreateUserRequest(String username, String password, Set<Role> roles) {
    }

    public record ResetPasswordRequest(String password) {
    }

    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    @GetMapping
    public List<UserSummary> list(@CurrentActor Actor admin) {
        return service.list(admin);
    }

    @PostMapping
    public ResponseEntity<UserSummary> create(@RequestBody CreateUserRequest request, @CurrentActor Actor admin) {
        UserSummary created = service.create(request.username(), request.password(), request.roles(), admin);
        return ResponseEntity.created(URI.create("/api/users/" + created.username())).body(created);
    }

    @PostMapping("/{username}/password")
    public UserSummary resetPassword(@PathVariable("username") String username,
                                     @RequestBody ResetPasswordRequest request, @CurrentActor Actor admin) {
        return service.resetPassword(username, request.password(), admin);
    }

    @PostMapping("/{username}/disable")
    public UserSummary disable(@PathVariable("username") String username, @CurrentActor Actor admin) {
        return service.disable(username, admin);
    }
}
