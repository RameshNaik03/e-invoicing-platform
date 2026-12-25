package dev.rameshnaik.einvoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** The start-up checks of demo mode. They run before any user is touched, so no UserService is needed. */
class DemoModeTest {

    @Test
    void aiHelpCannotBeOnInDemoMode() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> new DemoMode(null, true, "a-long-demo-password", true));
        assertTrue(error.getMessage().contains("AI help cannot be switched on in demo mode"), error.getMessage());
    }

    @Test
    void demoModeNeedsALongEnoughPassword() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> new DemoMode(null, true, "short", false));
        assertTrue(error.getMessage().contains("DEMO_PASSWORD"), error.getMessage());
    }

    @Test
    void withoutDemoModeNothingIsPublished() {
        DemoMode off = new DemoMode(null, false, "", true);
        assertEquals(Map.of("demo", false), off.info());
    }
}
