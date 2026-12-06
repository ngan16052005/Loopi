package com.campus.share.auth;

import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.NoCredentialException;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class GoogleSignInHelperTest {

    @Test
    public void validatesAndPrefersGeneratedWebClientIdOverManualOverride() {
        assertFalse(GoogleSignInHelper.isValidWebClientId(null));
        assertFalse(GoogleSignInHelper.isValidWebClientId(""));
        assertFalse(GoogleSignInHelper.isValidWebClientId("invalid-id"));
        assertTrue(GoogleSignInHelper.isValidWebClientId("12345-abc.apps.googleusercontent.com"));

        assertEquals("generated-123.apps.googleusercontent.com",
                GoogleSignInHelper.resolveWebClientId(
                        " generated-123.apps.googleusercontent.com ",
                        "manual-456.apps.googleusercontent.com"));
        assertEquals("manual-456.apps.googleusercontent.com",
                GoogleSignInHelper.resolveWebClientId(
                        "",
                        " manual-456.apps.googleusercontent.com "));
        assertEquals("", GoogleSignInHelper.resolveWebClientId("", "not-a-web-client"));
    }

    @Test
    public void mapsCredentialExceptionsToCancellationOrLocalizedAuthCodes() {
        assertNull(GoogleSignInHelper.errorCodeFromException(
                new GetCredentialCancellationException("cancelled")));
        assertEquals("LOOPI_GOOGLE_NO_ACCOUNT",
                GoogleSignInHelper.errorCodeFromException(new NoCredentialException("empty")));
        assertEquals("LOOPI_GOOGLE_FAILED",
                GoogleSignInHelper.errorCodeFromException(new RuntimeException("unexpected")));
        assertFalse(GoogleSignInHelper.isGoogleOnlyUser(null));
    }
}
