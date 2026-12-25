package dev.rameshnaik.einvoice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

class DatabaseUrlTest {

    @Test
    void splitsAPlatformUrlIntoJdbcUrlUserAndPassword() {
        Map<String, Object> properties = DatabaseUrl.toProperties(
                "postgresql://einvoice_user:s3cr%40t+pw@dpg-abc123-a:5432/einvoice?sslmode=require");

        assertEquals("jdbc:postgresql://dpg-abc123-a:5432/einvoice?sslmode=require", properties.get("DB_URL"));
        assertEquals("einvoice_user", properties.get("DB_USER"));
        assertEquals("s3cr@t+pw", properties.get("DB_PASSWORD"), "percent-encoding is undone, '+' stays a '+'");
    }

    @Test
    void acceptsTheShortSchemeAndAMissingPort() {
        Map<String, Object> properties = DatabaseUrl.toProperties("postgres://u:p@db.example.com/name");
        assertEquals("jdbc:postgresql://db.example.com/name", properties.get("DB_URL"));
    }

    @Test
    void doesNothingWhenTheVariableIsNotSet() {
        assertTrue(DatabaseUrl.toProperties(null).isEmpty());
        assertTrue(DatabaseUrl.toProperties(" ").isEmpty());
    }

    @Test
    void refusesOtherUrlsWithoutRepeatingThePassword() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> DatabaseUrl.toProperties("mysql://u:topsecret@host/db"));
        assertFalse(error.getMessage().contains("topsecret"));
        assertThrows(IllegalStateException.class, () -> DatabaseUrl.toProperties("postgresql://u:p@host"));
    }
}
