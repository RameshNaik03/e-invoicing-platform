package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.service.DemoMode;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The two requests that need no login: is the app alive, and is it a public demo. */
@RestController
public class StatusController {

    private final JdbcTemplate jdbc;
    private final DemoMode demoMode;

    public StatusController(JdbcTemplate jdbc, DemoMode demoMode) {
        this.jdbc = jdbc;
        this.demoMode = demoMode;
    }

    /** For the platform's health check: 200 only if the database answers too. Shows no details. */
    @GetMapping("/api/health")
    public ResponseEntity<Map<String, String>> health() {
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            return ResponseEntity.ok(Map.of("status", "UP"));
        } catch (DataAccessException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("status", "DOWN"));
        }
    }

    /** Lets the login page show the demo banner and the demo logins. */
    @GetMapping("/api/demo")
    public Map<String, Object> demo() {
        return demoMode.info();
    }
}
