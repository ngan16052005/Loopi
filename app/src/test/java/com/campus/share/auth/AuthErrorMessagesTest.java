package com.campus.share.auth;

import org.junit.Test;

import static com.campus.share.auth.AuthErrorMessages.Operation.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;

public class AuthErrorMessagesTest {
    @Test
    public void signInDoesNotDiscloseAccountExistenceOrStatus() {
        String invalidCredentials = AuthErrorMessages.forCode("ERROR_INVALID_CREDENTIAL", SIGN_IN);
        for (String code : new String[]{"ERROR_USER_NOT_FOUND", "ERROR_WRONG_PASSWORD",
                "ERROR_USER_DISABLED", "ERROR_EMAIL_ALREADY_IN_USE", "ERROR_INVALID_LOGIN_CREDENTIALS"}) {
            assertEquals(invalidCredentials, AuthErrorMessages.forCode(code, SIGN_IN));
        }
    }

    @Test
    public void resetUsesNeutralConfirmationForAccountSpecificFailures() {
        assertEquals(AuthErrorMessages.RESET_CONFIRMATION,
                AuthErrorMessages.forCode("ERROR_USER_NOT_FOUND", RESET_PASSWORD));
        assertEquals(AuthErrorMessages.RESET_CONFIRMATION,
                AuthErrorMessages.forCode("ERROR_USER_DISABLED", RESET_PASSWORD));
        assertNotEquals(AuthErrorMessages.RESET_CONFIRMATION,
                AuthErrorMessages.forCode("ERROR_NETWORK_REQUEST_FAILED", RESET_PASSWORD));
    }

    @Test
    public void unknownProviderDetailsNeverLeakIntoDisplayedMessages() {
        String providerDetail = "secret-token-or-email@example.com";
        String message = AuthErrorMessages.forCode(providerDetail, REGISTER);
        assertFalse(message.contains(providerDetail));
        assertEquals(message, AuthErrorMessages.forCode("ERROR_EMAIL_ALREADY_IN_USE", REGISTER));
        assertEquals(AuthErrorMessages.forCode(null, null), AuthErrorMessages.forCode("", SIGN_IN));
    }

    @Test
    public void reauthenticationErrorsAskForCurrentCredentials() {
        assertEquals(AuthErrorMessages.forCode("ERROR_INVALID_CREDENTIAL", CHANGE_PASSWORD),
                AuthErrorMessages.forCode("ERROR_WRONG_PASSWORD", CHANGE_PASSWORD));
        assertNotEquals(AuthErrorMessages.forCode("ERROR_WRONG_PASSWORD", SIGN_IN),
                AuthErrorMessages.forCode("ERROR_WRONG_PASSWORD", CHANGE_PASSWORD));
    }

    @Test
    public void deleteAccountErrorsAskForCurrentCredentialsAndProvideSafeFallback() {
        assertEquals(AuthErrorMessages.forCode("ERROR_WRONG_PASSWORD", CHANGE_PASSWORD),
                AuthErrorMessages.forCode("ERROR_WRONG_PASSWORD", DELETE_ACCOUNT));
        assertEquals(AuthErrorMessages.forCode("ERROR_INVALID_CREDENTIAL", CHANGE_PASSWORD),
                AuthErrorMessages.forCode("ERROR_INVALID_CREDENTIAL", DELETE_ACCOUNT));
        assertEquals("Vui lòng nhập mật khẩu.",
                AuthErrorMessages.forCode("LOOPI_PASSWORD_REQUIRED", DELETE_ACCOUNT));
        assertEquals(AuthErrorMessages.forCode("ERROR_REQUIRES_RECENT_LOGIN", CHANGE_PASSWORD),
                AuthErrorMessages.forCode("ERROR_REQUIRES_RECENT_LOGIN", DELETE_ACCOUNT));

        String rawProviderText = "internal-delete-failure-uid-123";
        String fallback = AuthErrorMessages.forCode(rawProviderText, DELETE_ACCOUNT);
        assertFalse(fallback.contains(rawProviderText));
        assertEquals("Chưa thể xóa tài khoản. Vui lòng thử lại sau.", fallback);
    }

    @Test
    public void deletionRetryExplainsPartialIrreversibleProgress() {
        for (String code : new String[]{"LOOPI_DELETE_RETRY", "LOOPI_DELETE_RESPONSE", "LOOPI_DELETE_REAUTH",
                "LOOPI_DELETE_SESSION_CHANGED", "LOOPI_DELETE_LIMIT", "LOOPI_DELETE_MEDIA_BLOCKED"}) {
            String message = AuthErrorMessages.forCode(code, DELETE_ACCOUNT);
            assertFalse(message.contains(code));
            org.junit.Assert.assertTrue(message, message.toLowerCase(java.util.Locale.ROOT).contains("một phần"));
        }
        org.junit.Assert.assertTrue(AuthErrorMessages.forCode("LOOPI_DELETE_AUTH_PENDING", DELETE_ACCOUNT)
                .contains("Dữ liệu đã được dọn"));
    }

    @Test
    public void googleAuthErrorsAreLocalizedWithoutLeakingRawCodes() {
        for (String code : new String[]{"LOOPI_GOOGLE_NOT_CONFIGURED",
                "LOOPI_GOOGLE_NO_ACCOUNT", "LOOPI_GOOGLE_FAILED"}) {
            String signInMsg = AuthErrorMessages.forCode(code, SIGN_IN);
            String deleteMsg = AuthErrorMessages.forCode(code, DELETE_ACCOUNT);
            assertFalse(signInMsg.contains(code));
            assertFalse(deleteMsg.contains(code));
            org.junit.Assert.assertTrue(signInMsg.toLowerCase(java.util.Locale.ROOT).contains("google"));
        }
    }
}
