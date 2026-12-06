package com.campus.share.auth;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Small strict transport; redirects never receive the Firebase bearer. */
final class AccountDeletionHttpClient {
    static final int MAX_RESPONSE_BYTES = 16 * 1024;
    private static final byte[] EMPTY_JSON_BODY = "{}".getBytes(StandardCharsets.UTF_8);
    interface Connections { HttpURLConnection open(URL url) throws IOException; }
    interface Guard { void requireCurrent(); void connectionChanged(HttpURLConnection connection); }
    private final String origin;
    private final String projectId;
    private final String uid;
    private final Connections connections;
    private final Guard guard;

    AccountDeletionHttpClient(String origin, String projectId, String uid, Guard guard) {
        this(origin, projectId, uid, guard, url -> (HttpURLConnection) url.openConnection());
    }

    AccountDeletionHttpClient(String origin, String projectId, String uid, Guard guard, Connections connections) {
        this.origin = normalizeOrigin(origin);
        if (projectId == null || uid == null || projectId.isEmpty() || uid.isEmpty()
                || guard == null || connections == null) throw new IllegalArgumentException("Deletion identity required.");
        this.projectId = projectId;
        this.uid = uid;
        this.guard = guard;
        this.connections = connections;
    }

    AccountDeletionStep step(String token, long remainingMs) throws Exception {
        guard.requireCurrent();
        if (token == null || token.isEmpty() || token.indexOf('\r') >= 0 || token.indexOf('\n') >= 0) {
            throw new AccountDeletionFailure("LOOPI_DELETE_REAUTH");
        }
        if (remainingMs <= 0) throw new AccountDeletionFailure("LOOPI_DELETE_RETRY");
        long deadline = System.nanoTime() + remainingMs * 1_000_000L;
        HttpURLConnection connection = null;
        try {
            connection = connections.open(new URL(origin + "/v1/account-deletion/step"));
            guard.connectionChanged(connection);
            guard.requireCurrent();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout((int) Math.max(1L, Math.min(8_000L, remainingMs / 2)));
            connection.setReadTimeout((int) Math.max(1L, Math.min(15_000L, remainingMs / 2)));
            connection.setUseCaches(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(EMPTY_JSON_BODY.length);
            guard.requireCurrent();
            try (OutputStream output = connection.getOutputStream()) { output.write(EMPTY_JSON_BODY); }
            guard.requireCurrent();
            int status = connection.getResponseCode();
            guard.requireCurrent();
            if (status != 200) {
                if (status == 401 || status == 403) throw new AccountDeletionFailure("LOOPI_DELETE_REAUTH");
                if (status == 429) throw new AccountDeletionFailure("LOOPI_DELETE_LIMIT");
                if (status == 409) throw new AccountDeletionFailure("LOOPI_DELETE_MEDIA_BLOCKED");
                throw new AccountDeletionFailure("LOOPI_DELETE_RETRY");
            }
            String type = connection.getContentType();
            int semi = type == null ? -1 : type.indexOf(';');
            String mediaType = type == null ? "" : (semi >= 0 ? type.substring(0, semi) : type).trim();
            if (!"application/json".equals(mediaType.toLowerCase(Locale.US))
                    || connection.getContentLengthLong() > MAX_RESPONSE_BYTES) throw invalid();
            String payload;
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[2048];
                for (int length; (length = input.read(buffer)) != -1;) {
                    guard.requireCurrent();
                    if (System.nanoTime() >= deadline) throw new AccountDeletionFailure("LOOPI_DELETE_RETRY");
                    if (bytes.size() + length > MAX_RESPONSE_BYTES) throw invalid();
                    bytes.write(buffer, 0, length);
                }
                payload = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            }
            guard.requireCurrent();
            return AccountDeletionStep.parse(payload, projectId, uid);
        } catch (IOException network) {
            guard.requireCurrent();
            throw new AccountDeletionFailure("LOOPI_DELETE_RETRY");
        } finally {
            if (connection != null) connection.disconnect();
            guard.connectionChanged(null);
        }
    }

    static String normalizeOrigin(String value) {
        try {
            if (value == null || !value.equals(value.trim())) throw new IllegalArgumentException();
            URI uri = new URI(value);
            String path = uri.getRawPath();
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getHost().isEmpty()
                    || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || uri.getPort() != -1 || !(path == null || path.isEmpty() || "/".equals(path))) {
                throw new IllegalArgumentException();
            }
            return "https://" + uri.getHost();
        } catch (Exception invalid) {
            throw new AccountDeletionFailure("LOOPI_DELETE_NOT_CONFIGURED");
        }
    }

    private static AccountDeletionFailure invalid() {
        return new AccountDeletionFailure("LOOPI_DELETE_RESPONSE");
    }
}
