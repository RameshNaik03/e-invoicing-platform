package dev.rameshnaik.einvoice;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns a database URL as cloud platforms give it ({@code postgresql://user:password@host:5432/name?sslmode=require})
 * into the three values application.yaml reads: DB_URL (JDBC, without the login), DB_USER and DB_PASSWORD.
 * The JDBC driver cannot take the login inside the URL, so it is split off here.
 */
final class DatabaseUrl {

    private DatabaseUrl() {
    }

    static Map<String, Object> toProperties(String databaseUrl) {
        Map<String, Object> properties = new LinkedHashMap<>();
        if (databaseUrl == null || databaseUrl.isBlank()) {
            return properties;
        }
        URI uri;
        try {
            uri = new URI(databaseUrl.trim());
        } catch (URISyntaxException e) {
            // Never repeat the value: it contains the database password.
            throw new IllegalStateException("DATABASE_URL is not a valid URL.");
        }
        String scheme = uri.getScheme();
        if (!"postgresql".equals(scheme) && !"postgres".equals(scheme)) {
            throw new IllegalStateException("DATABASE_URL must start with postgresql://");
        }
        if (uri.getHost() == null || uri.getPath() == null || uri.getPath().length() < 2) {
            throw new IllegalStateException("DATABASE_URL needs a host and a database name.");
        }
        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(uri.getHost());
        if (uri.getPort() != -1) {
            jdbc.append(':').append(uri.getPort());
        }
        jdbc.append(uri.getRawPath());
        if (uri.getRawQuery() != null) {
            jdbc.append('?').append(uri.getRawQuery());
        }
        properties.put("DB_URL", jdbc.toString());
        String userInfo = uri.getRawUserInfo();
        if (userInfo != null) {
            int colon = userInfo.indexOf(':');
            properties.put("DB_USER", decode(colon < 0 ? userInfo : userInfo.substring(0, colon)));
            if (colon >= 0) {
                properties.put("DB_PASSWORD", decode(userInfo.substring(colon + 1)));
            }
        }
        return properties;
    }

    private static String decode(String value) {
        // URLDecoder would turn '+' into a space, which is wrong inside a URL's user part.
        return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
    }
}
