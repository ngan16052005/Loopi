package com.campus.share.ui.auth;

import android.app.Activity;
import android.view.View;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.campus.share.FeatureUiTestSupport;
import com.campus.share.R;
import com.campus.share.auth.FirebaseAuthGateway;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseUser;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Explicit opt-in; creates and deletes only a unique test identity, and sends no emails. */
@RunWith(AndroidJUnit4.class)
public class FirebaseAuthIntegrationTest {
    @Test
    public void realFirebaseAccountLifecycleAndPasswordReauthentication() throws Exception {
        assumeTrue("Live integration is opt-in",
                "true".equals(InstrumentationRegistry.getArguments().getString("loopiLiveAuth")));
        FirebaseAuthGateway auth = new FirebaseAuthGateway(FeatureUiTestSupport.context());
        assertTrue("Firebase configuration must be available", auth.isConfigured());
        assumeTrue("Never replace an existing real session", auth.getCurrentUser() == null);
        String unique = UUID.randomUUID().toString().replace("-", "");
        String email = "loopi-qa-" + unique + "@example.invalid";
        String password = "A7!" + unique + "z ";
        String replacement = "B8!" + UUID.randomUUID() + "x ";
        FirebaseUser createdUser = null;
        Activity account = null;
        boolean changed = false;
        try {
            AuthResult created = await(auth.register(email, password));
            createdUser = created.getUser();
            assertNotNull("Registration must return a real Firebase user", createdUser);
            assertFalse("A new account must not be treated as email verified", auth.hasVerifiedEmail());
            String uid = createdUser.getUid();
            assertEquals(uid, auth.getCurrentUser().getUid());

            account = FeatureUiTestSupport.open(AccountStatusActivity.class);
            assertEquals("CHỜ XÁC MINH EMAIL", ((TextView) account.findViewById(
                    R.id.tvVerificationBadge)).getText().toString());
            assertEquals(email, ((TextView) account.findViewById(R.id.tvAccountEmail)).getText().toString());
            assertEquals(View.VISIBLE, account.findViewById(R.id.btnResendVerification).getVisibility());
            FeatureUiTestSupport.capture("auth-account-pending");
            Activity screen = account;
            FeatureUiTestSupport.instrumentation().runOnMainSync(() ->
                    screen.findViewById(R.id.btnChangeAccountPassword).performClick());
            FeatureUiTestSupport.instrumentation().waitForIdleSync();
            FeatureUiTestSupport.capture("auth-password-dialog");
            FeatureUiTestSupport.close(account);
            account = null;

            auth.signOut();
            assertNull("Signing out must clear the SDK session", auth.getCurrentUser());
            expectCredentialRejection(auth.signIn(email, password.trim()));
            assertNull("Incorrect credentials must not create a session", auth.getCurrentUser());
            assertEquals(uid, await(auth.signIn(email, password)).getUser().getUid());
            expectCredentialRejection(auth.changePassword("DefinitelyWrongPassword!", replacement));
            await(auth.changePassword(password, replacement));
            changed = true;
            auth.signOut();
            expectCredentialRejection(auth.signIn(email, password));
            assertNull(auth.getCurrentUser());
            assertEquals(uid, await(auth.signIn(email, replacement)).getUser().getUid());
        } finally {
            FeatureUiTestSupport.close(account);
            if (createdUser != null) {
                FirebaseUser current = auth.getCurrentUser();
                if (current == null) current = await(auth.signIn(email, changed ? replacement : password)).getUser();
                assertNotNull("The test identity must be available for cleanup", current);
                assertEquals("Cleanup must only delete this test's unique identity",
                        createdUser.getUid(), current.getUid());
                await(current.delete());
                auth.signOut();
                assertNull("No test session may remain", auth.getCurrentUser());
            }
        }
    }

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 35, TimeUnit.SECONDS);
    }

    private static void expectCredentialRejection(Task<?> task) throws Exception {
        try {
            await(task);
            fail("Invalid credentials must be rejected by Firebase");
        } catch (ExecutionException error) {
            Throwable cause = error.getCause();
            assertTrue("Credential rejection must come from Firebase Auth", cause instanceof FirebaseAuthException);
            String code = ((FirebaseAuthException) cause).getErrorCode();
            assertTrue("Unexpected Auth error code: " + code,
                    "ERROR_INVALID_CREDENTIAL".equals(code) || "ERROR_WRONG_PASSWORD".equals(code)
                            || "ERROR_USER_NOT_FOUND".equals(code) || "ERROR_INVALID_LOGIN_CREDENTIALS".equals(code));
        }
    }
}
