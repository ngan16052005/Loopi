package com.campus.share.auth;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;

public class AccountDeletionProtocolTest {
    private static final String ORIGIN = "https://loopi-photos.example.invalid";
    private static final String PROJECT = "loopi-staging";
    private static final String UID = "test-owner";

    @Test public void finalReadinessMustMatchExactIdentityAndVerificationPhase() {
        AccountDeletionStep ready = parse(payload(true, "VERIFY", 0));
        assertTrue(ready.isReady());
        assertEquals(0, ready.getRetryAfterMs());
        for (String phase : new String[]{"FREEZE", "WAITING_UPLOADS", "CHATS", "LISTINGS", "PHOTOS",
                "NAMESPACE", "LEASES", "PROFILE", "VERIFY"}) {
            assertFalse(parse(payload(false, phase, 750)).isReady());
        }
        assertThrows(AccountDeletionFailure.class, () -> parse(payload(true, "PHOTOS", 0)));
        assertThrows(AccountDeletionFailure.class, () -> parse(payload(true, "VERIFY", 750)));
    }

    @Test public void anotherProjectOrUidCannotAuthorizeDeletion() {
        assertThrows(AccountDeletionFailure.class, () -> parse(payload(true, "VERIFY", 0).replace(PROJECT, "other-project")));
        assertThrows(AccountDeletionFailure.class, () -> parse(payload(true, "VERIFY", 0).replace(UID, "another-owner")));
    }

    @Test public void rejectsMalformedSchemaUnknownStatesAndUnboundedCounts() {
        String good = payload(true, "VERIFY", 0);
        for (String value : new String[]{"[]", "null", "not-json", good.replace("READY_FOR_AUTH_DELETE", "DONE"),
                good.replace("VERIFY", "UNKNOWN"), good.replace("\"counts\":{\"photos\":0}", "\"counts\":[]"),
                good.replace("\"photos\":0", "\"photos\":-1"), good.replace("\"photos\":0", "\"photos\":1.5"),
                good.replace("\"photos\":0", "\"photos\":2147483648"), good.replace("\"photos\":0", "\"photos\":true"),
                good.replace("\"photos\":0", "\"photos\":\"0\""), good.replace("\"photos\":0", "\"photos\":{}"),
                good.replace("\"counts\":", "\"extra\":1,\"counts\":"), good.replace("\"uid\":\"" + UID + "\",", "")}) {
            assertThrows(value, AccountDeletionFailure.class, () -> parse(value));
        }
    }

    @Test public void retryDelayMustBeAnIntegerWithinBound() {
        String good = payload(false, "CHATS", 750);
        for (String delay : new String[]{"-1", "30001", "1.5", "\"750\"", "true", "null", "1e100"}) {
            assertThrows(AccountDeletionFailure.class, () -> parse(good.replace("750", delay)));
        }
    }

    @Test public void endpointMustBeAnHttpsOrigin() {
        assertEquals(ORIGIN, AccountDeletionHttpClient.normalizeOrigin(ORIGIN + "/"));
        for (String url : new String[]{"", "http://localhost", ORIGIN + "/other", ORIGIN + "?token=secret",
                ORIGIN + "#fragment", "https://user:password@example.com", "https://example.com:8443", " " + ORIGIN}) {
            assertThrows(AccountDeletionFailure.class, () -> AccountDeletionHttpClient.normalizeOrigin(url));
        }
    }

    @Test public void requestSendsOnlyEmptyObjectAndDoesNotFollowRedirects() throws Exception {
        FakeConnection connection = connection(200, payload(true, "VERIFY", 0));
        Guard guard = new Guard();
        assertTrue(client(connection, guard).step("test-token-not-real", 2_000).isReady());
        assertEquals(ORIGIN + "/v1/account-deletion/step", connection.getURL().toString());
        assertEquals("POST", connection.getRequestMethod());
        assertEquals("{}", connection.output.toString(StandardCharsets.UTF_8.name()));
        assertEquals("Bearer test-token-not-real", connection.getRequestProperty("Authorization"));
        assertEquals("application/json", connection.getRequestProperty("Content-Type"));
        assertFalse(connection.getInstanceFollowRedirects());
        assertFalse(connection.getUseCaches());
        assertTrue(connection.getConnectTimeout() <= 1_000);
        assertTrue(connection.getReadTimeout() <= 1_000);
        assertTrue(connection.disconnected);
        assertNull(guard.active);
    }

    @Test public void redirectsAndHttpFailuresNeverReadOrExposeProviderBody() throws Exception {
        for (int status : new int[]{301, 302, 307, 308, 400, 401, 403, 409, 429, 500, 503}) {
            FakeConnection connection = connection(status, "secret-provider-body");
            AccountDeletionFailure failure = assertThrows(AccountDeletionFailure.class,
                    () -> client(connection, new Guard()).step("test-token", 2_000));
            String expected = status == 401 || status == 403 ? "LOOPI_DELETE_REAUTH"
                    : status == 409 ? "LOOPI_DELETE_MEDIA_BLOCKED"
                    : status == 429 ? "LOOPI_DELETE_LIMIT" : "LOOPI_DELETE_RETRY";
            assertEquals(expected, failure.getCode());
            assertFalse(connection.inputOpened);
            assertFalse(failure.toString().contains("secret-provider-body"));
            assertTrue(connection.disconnected);
        }
    }

    @Test public void malformedMimeAndBothDeclaredAndStreamedOversizeAreRejected() throws Exception {
        FakeConnection wrongType = connection(200, payload(true, "VERIFY", 0));
        wrongType.contentType = "application/json-malicious";
        assertThrows(AccountDeletionFailure.class, () -> client(wrongType, new Guard()).step("token", 2_000));
        FakeConnection declared = connection(200, "x".repeat(AccountDeletionHttpClient.MAX_RESPONSE_BYTES + 1));
        assertThrows(AccountDeletionFailure.class, () -> client(declared, new Guard()).step("token", 2_000));
        assertFalse(declared.inputOpened);
        FakeConnection chunked = connection(200, "x".repeat(AccountDeletionHttpClient.MAX_RESPONSE_BYTES + 1));
        chunked.declaredLength = -1;
        assertThrows(AccountDeletionFailure.class, () -> client(chunked, new Guard()).step("token", 2_000));
        assertTrue(chunked.disconnected);
    }

    @Test public void sessionChangeDisconnectsAndPreventsBodyDispatch() throws Exception {
        FakeConnection connection = connection(200, payload(true, "VERIFY", 0));
        Guard guard = new Guard();
        guard.invalidateOnConnect = true;
        AccountDeletionFailure failure = assertThrows(AccountDeletionFailure.class,
                () -> client(connection, guard).step("token", 2_000));
        assertEquals("LOOPI_DELETE_SESSION_CHANGED", failure.getCode());
        assertEquals(0, connection.output.size());
        assertTrue(connection.disconnected);
    }

    @Test public void networkFailureIsSafeAndResumeDoesNotNeedClientCursor() throws Exception {
        Guard guard = new Guard();
        AccountDeletionHttpClient failed = new AccountDeletionHttpClient(ORIGIN, PROJECT, UID, guard,
                url -> { throw new IOException("provider-secret-bearer-should-never-display"); });
        AccountDeletionFailure error = assertThrows(AccountDeletionFailure.class, () -> failed.step("token", 2_000));
        assertEquals("LOOPI_DELETE_RETRY", error.getCode());
        assertFalse(error.toString().contains("provider-secret"));
        FakeConnection resumed = connection(200, payload(true, "VERIFY", 0));
        assertTrue(client(resumed, guard).step("new-fresh-token", 2_000).isReady());
        assertEquals("{}", resumed.output.toString(StandardCharsets.UTF_8.name()));
    }

    private static AccountDeletionStep parse(String json) { return AccountDeletionStep.parse(json, PROJECT, UID); }
    private static String payload(boolean ready, String phase, int retry) {
        return AccountDeletionCoordinatorTest.payload(ready, phase, retry);
    }
    private static AccountDeletionHttpClient client(FakeConnection connection, Guard guard) {
        return new AccountDeletionHttpClient(ORIGIN, PROJECT, UID, guard, url -> connection);
    }
    private static FakeConnection connection(int status, String body) throws Exception {
        return new FakeConnection(new URL(ORIGIN + "/v1/account-deletion/step"), status, body);
    }
    private static final class Guard implements AccountDeletionHttpClient.Guard {
        boolean valid = true;
        boolean invalidateOnConnect;
        HttpURLConnection active;
        @Override public void requireCurrent() {
            if (!valid) throw new AccountDeletionFailure("LOOPI_DELETE_SESSION_CHANGED");
        }
        @Override public void connectionChanged(HttpURLConnection connection) {
            active = connection;
            if (connection != null && invalidateOnConnect) valid = false;
        }
    }
    private static final class FakeConnection extends HttpURLConnection {
        final int code;
        final byte[] response;
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        boolean disconnected;
        boolean inputOpened;
        String contentType = "application/json; charset=utf-8";
        long declaredLength;
        FakeConnection(URL url, int code, String body) {
            super(url);
            this.code = code;
            response = body.getBytes(StandardCharsets.UTF_8);
            declaredLength = response.length;
        }
        @Override public int getResponseCode() { return code; }
        @Override public String getContentType() { return contentType; }
        @Override public long getContentLengthLong() { return declaredLength; }
        @Override public OutputStream getOutputStream() { return output; }
        @Override public InputStream getInputStream() { inputOpened = true; return new ByteArrayInputStream(response); }
        @Override public void disconnect() { disconnected = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { connected = true; }
    }
}
