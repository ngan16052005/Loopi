package com.campus.share.ui.auth;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.lifecycle.ViewModelProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.campus.share.FeatureUiTestSupport;
import com.campus.share.R;
import com.campus.share.auth.FirebaseAuthGateway;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseUser;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Human-assisted staging check. Sending requires an explicitly supplied, authorized mailbox.
 * Keeps the new account/session alive for the recipient to open the link; stores no password.
 * The check phase never sends an email. Never use an existing user for the send phase. */
@RunWith(AndroidJUnit4.class)
public class StagingEmailVerificationTest {
    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @Test
    public void runAuthorizedVerificationPhase() throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        assumeTrue("Email delivery requires explicit opt-in",
                "true".equals(args.getString("loopiLiveVerification")));
        assertEquals("com.campus.share.staging", context.getPackageName());
        FirebaseOptions options = FirebaseOptions.fromResource(context);
        assertNotNull(options);
        assertEquals("loopi-staging", options.getProjectId());
        String email = args.getString("loopiVerificationEmail", "").trim();
        assertTrue("Supply a mailbox whose owner authorized this check",
                android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches());
        String phase = args.getString("loopiVerificationPhase", "");
        assertTrue("Only send or check phases are supported", "send".equals(phase) || "check".equals(phase));
        FirebaseAuthGateway auth = new FirebaseAuthGateway(context);
        SharedPreferences marker = context.getSharedPreferences("staging_verification_test", Context.MODE_PRIVATE);
        Activity account = null;
        Activity register = null;
        Instrumentation.ActivityMonitor monitor = null;
        boolean registering = false;
        try {
            if ("send".equals(phase)) {
                assertNull("Do not replace an existing account session", auth.getCurrentUser());
                assertFalse("Never automatically repeat delivery for this test", marker.contains("uid"));
                register = FeatureUiTestSupport.open(RegisterActivity.class);
                monitor = instrumentation.addMonitor(AccountStatusActivity.class.getName(), null, false);
                Activity form = register;
                String password = "Loopi7!" + UUID.randomUUID();
                registering = true;
                instrumentation.runOnMainSync(() -> {
                    ((EditText) form.findViewById(R.id.etEmail)).setText(email);
                    ((EditText) form.findViewById(R.id.etPassword)).setText(password);
                    ((EditText) form.findViewById(R.id.etConfirmPassword)).setText(password);
                    form.findViewById(R.id.btnCreateAccount).performClick();
                });
                account = instrumentation.waitForMonitorWithTimeout(monitor, 45_000);
                assertNotNull("Registration must open the account screen; inspect its error if it failed", account);
                instrumentation.waitForIdleSync();
                FirebaseUser user = auth.getCurrentUser();
                assertNotNull(user);
                assertEquals(email, user.getEmail());
                assertTrue(marker.edit().putString("uid", user.getUid()).putString("email", email).commit());
                awaitAccountRequest((AccountStatusActivity) account, true);
                assertTrue("Delivery must be accepted before claiming it was sent",
                        text(account, R.id.tvAccountFeedback).startsWith("Đã gửi email xác minh."));
                assertFalse("Successful delivery must start the resend cooldown",
                        account.findViewById(R.id.btnResendVerification).isEnabled());
                assertTrue(marker.edit().putBoolean("deliveryAccepted", true).commit());
                FeatureUiTestSupport.capture("staging-email-sent");
                account = FeatureUiTestSupport.recreate(account);
                assertFalse("Recreation must preserve the cooldown",
                        account.findViewById(R.id.btnResendVerification).isEnabled());
                assertEquals(email, text(account, R.id.tvAccountEmail));
                report("deliveryAccepted", true);
            } else {
                FirebaseUser user = auth.getCurrentUser();
                assertNotNull("Keep the SDK session until the recipient opens the link", user);
                assertEquals(marker.getString("uid", ""), user.getUid());
                assertEquals(marker.getString("email", ""), email);
                assertEquals(email, user.getEmail());
                account = FeatureUiTestSupport.open(AccountStatusActivity.class);
                Activity screen = account;
                // Already-verified sessions need no hidden-button click.
                if (!user.isEmailVerified()) {
                    instrumentation.runOnMainSync(() -> screen.findViewById(R.id.btnCheckVerification).performClick());
                    awaitAccountRequest((AccountStatusActivity) account, false);
                    String feedback = text(account, R.id.tvAccountFeedback);
                    assertTrue("Reload must finish successfully", feedback.equals("Email của bạn đã được xác minh.")
                            || feedback.equals("Email chưa được xác minh. Hãy mở liên kết trong email rồi kiểm tra lại."));
                }
                boolean verified = auth.hasVerifiedEmail();
                report("emailVerified", verified);
                if ("true".equals(args.getString("loopiExpectVerified"))) {
                    assertTrue("The recipient must open the verification link first", verified);
                }
                assertEquals(verified ? "ĐÃ XÁC MINH EMAIL" : "CHỜ XÁC MINH EMAIL",
                        text(account, R.id.tvVerificationBadge));
                if (verified) {
                    assertEquals(View.GONE, account.findViewById(R.id.btnResendVerification).getVisibility());
                    assertEquals(View.GONE, account.findViewById(R.id.btnCheckVerification).getVisibility());
                }
                FeatureUiTestSupport.capture(verified ? "staging-email-verified" : "staging-email-pending");
            }
        } finally {
            // Registration can succeed even if a later UI assertion fails. Keep a precise marker;
            // do not delete the account and invalidate the recipient's verification link.
            FirebaseUser user = auth.getCurrentUser();
            if (registering && user != null && email.equals(user.getEmail()) && !marker.contains("uid")) {
                marker.edit().putString("uid", user.getUid()).putString("email", email).commit();
            }
            if (monitor != null) instrumentation.removeMonitor(monitor);
            FeatureUiTestSupport.close(register);
            FeatureUiTestSupport.close(account);
        }
    }

    private void awaitAccountRequest(AccountStatusActivity account, boolean expectSend) {
        AtomicBoolean done = new AtomicBoolean();
        long deadline = SystemClock.elapsedRealtime() + 45_000;
        while (SystemClock.elapsedRealtime() < deadline) {
            instrumentation.runOnMainSync(() -> {
                AccountStatusActivity.AccountState state = new ViewModelProvider(account)
                        .get(AccountStatusActivity.AccountState.class);
                done.set(state.request == null && (!expectSend || state.verificationRequested));
            });
            if (done.get()) return;
            SystemClock.sleep(100);
        }
        Bundle diagnostic = new Bundle();
        instrumentation.runOnMainSync(() -> {
            AccountStatusActivity.AccountState state = new ViewModelProvider(account)
                    .get(AccountStatusActivity.AccountState.class);
            diagnostic.putString("activityLifecycle", account.getLifecycle().getCurrentState().name());
            diagnostic.putString("activityDestroyed", String.valueOf(account.isDestroyed()));
            diagnostic.putString("verificationRequested", String.valueOf(state.verificationRequested));
            diagnostic.putString("requestComplete", String.valueOf(state.request != null && state.request.isComplete()));
            diagnostic.putString("requestSuccessful", String.valueOf(state.request != null && state.request.isSuccessful()));
        });
        instrumentation.sendStatus(2, diagnostic);
        fail("Account request did not finish within 45 seconds; see lifecycle diagnostics");
    }

    private static String text(Activity activity, int id) {
        return ((TextView) activity.findViewById(id)).getText().toString();
    }

    private void report(String key, boolean value) {
        Bundle result = new Bundle();
        result.putString(key, String.valueOf(value));
        instrumentation.sendStatus(2, result);
    }
}
