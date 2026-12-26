package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.domain.Role;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Calls the running app over HTTP as one of the test users. */
final class ApiClient {

    static final String PASSWORD = "integration-test-password";
    static final String UPLOADER = "it-uploader";
    static final String APPROVER = "it-approver";
    static final String APPROVER_2 = "it-approver2";
    static final String UPLOADER_AND_APPROVER = "it-both";
    static final String ADMIN = "it-admin";

    private static final Map<String, Set<Role>> TEST_USERS = new LinkedHashMap<>();
    private static final String BOUNDARY = "test-boundary";
    private static String passwordHash;

    static {
        TEST_USERS.put(UPLOADER, EnumSet.of(Role.UPLOADER));
        TEST_USERS.put(APPROVER, EnumSet.of(Role.APPROVER));
        TEST_USERS.put(APPROVER_2, EnumSet.of(Role.APPROVER));
        TEST_USERS.put(UPLOADER_AND_APPROVER, EnumSet.of(Role.UPLOADER, Role.APPROVER));
        TEST_USERS.put(ADMIN, EnumSet.of(Role.ADMIN));
    }

    private final HttpClient http = HttpClient.newHttpClient();
    private final int port;

    ApiClient(int port) {
        this.port = port;
    }

    /**
     * Makes sure the test users exist, are enabled and have the test password. The test schema keeps its
     * data between runs, so this is an upsert. BCrypt is slow on purpose, so the hash is made only once.
     */
    static void ensureTestUsers(JdbcTemplate jdbc, PasswordEncoder encoder) {
        if (passwordHash == null) {
            passwordHash = encoder.encode(PASSWORD);
        }
        for (Map.Entry<String, Set<Role>> user : TEST_USERS.entrySet()) {
            jdbc.update("""
                    INSERT INTO app_user (username, password_hash, enabled, created_at) VALUES (?, ?, TRUE, now())
                    ON CONFLICT (username) DO UPDATE SET password_hash = EXCLUDED.password_hash, enabled = TRUE
                    """, user.getKey(), passwordHash);
            jdbc.update("DELETE FROM app_user_role WHERE username = ?", user.getKey());
            for (Role role : user.getValue()) {
                jdbc.update("INSERT INTO app_user_role (username, role) VALUES (?, ?)", user.getKey(), role.name());
            }
        }
    }

    HttpResponse<String> upload(String user, String sample) throws IOException, InterruptedException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + sample
                + "\"\r\nContent-Type: application/xml\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(Samples.bytes(sample));
        body.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return http.send(as(user, PASSWORD, request("/api/invoices"))
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    /** Sends any bytes as the form field "file" to any path, for example a plain PDF to /api/drafts. */
    HttpResponse<String> uploadBytes(String user, String path, String fileName, byte[] content)
            throws IOException, InterruptedException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + fileName
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return http.send(as(user, PASSWORD, request(path))
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<byte[]> getBytes(String user, String path) throws IOException, InterruptedException {
        return http.send(as(user, PASSWORD, request(path)).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    HttpResponse<String> get(String user, String path) throws IOException, InterruptedException {
        return get(user, PASSWORD, path);
    }

    HttpResponse<String> get(String user, String password, String path) throws IOException, InterruptedException {
        return http.send(as(user, password, request(path)).build(), HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> getWithoutLogin(String path) throws IOException, InterruptedException {
        return http.send(request(path).build(), HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> post(String user, String path, String json) throws IOException, InterruptedException {
        return postAsync(user, path, json).join();
    }

    HttpResponse<String> post(String user, String password, String path, String json) {
        return postAsync(user, password, path, json).join();
    }

    CompletableFuture<HttpResponse<String>> postAsync(String user, String path, String json) {
        return postAsync(user, PASSWORD, path, json);
    }

    CompletableFuture<HttpResponse<String>> postAsync(String user, String password, String path, String json) {
        HttpRequest.Builder builder = as(user, password, request(path));
        if (json == null) {
            builder.POST(HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json));
        }
        return http.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
    }

    private static HttpRequest.Builder as(String user, String password, HttpRequest.Builder builder) {
        String credentials = Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
        return builder.header("Authorization", "Basic " + credentials);
    }
}
