package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.view.View;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.auth.AuthErrorMessages;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.auth.GoogleSignInHelper;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.auth.RegisterActivity;
import com.google.firebase.auth.FirebaseUser;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/**
 * Verifies Store-ready shell behavior: no top demo banner, proper status-bar inset on
 * fragmentContainer, and clean Guest entry copy on LoginActivity.
 */
@RunWith(AndroidJUnit4.class)
public class StoreShellUiTest {

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @Test
    public void mainActivityHidesDemoBannerAndAppliesTopStatusBarInset() throws Exception {
        String originalUid = currentUid();
        Activity main = null;
        try {
            main = FeatureUiTestSupport.open(MainActivity.class);
            FeatureUiTestSupport.capture("store-main-home");

            View demoNotice = main.findViewById(R.id.demoNotice);
            assertNotNull("demoNotice binding ID must remain intact", demoNotice);
            assertEquals("Top demo banner must be hidden for Store release",
                    View.GONE, demoNotice.getVisibility());
            assertFalse("Top demo banner must not be shown", demoNotice.isShown());

            View topShell = main.findViewById(R.id.topShellContainer);
            assertNotNull(topShell);
            assertTrue("topShellContainer must absorb top status-bar inset",
                    topShell.getPaddingTop() > 0);

            MainActivity host = (MainActivity) main;
            instrumentation.runOnMainSync(() -> host.selectTab(4));
            instrumentation.waitForIdleSync();
            FeatureUiTestSupport.capture("store-main-account");
            assertEquals(originalUid, currentUid());
        } finally {
            FeatureUiTestSupport.close(main);
        }
    }

    @Test
    public void loginScreenUsesGuestEntryCopyWithoutTrialLabel() throws Exception {
        assumeTrue("Preserve any signed-in Firebase session", currentUid().isEmpty());
        Activity login = null;
        Instrumentation.ActivityMonitor mainMonitor = instrumentation.addMonitor(
                MainActivity.class.getName(),
                new Instrumentation.ActivityResult(Activity.RESULT_OK, null),
                true);
        try {
            login = FeatureUiTestSupport.open(LoginActivity.class);
            FeatureUiTestSupport.capture("store-login");

            View googleButton = login.findViewById(R.id.btnContinueWithGoogle);
            TextView guestAction = login.findViewById(R.id.btnExploreDemo);
            assertNotNull(googleButton);
            assertNotNull(guestAction);
            String guestLabel = guestAction.getText().toString();
            assertEquals("Khách", guestLabel);
            assertFalse("Guest copy must never say Dung thu", guestLabel.contains("Dùng thử"));
            assertTrue("Google and Guest actions must be aligned side-by-side",
                    Math.abs(googleButton.getTop() - guestAction.getTop()) <= 4
                            && googleButton.getRight() <= guestAction.getLeft());

            Activity loginScreen = login;
            instrumentation.runOnMainSync(() -> loginScreen.findViewById(R.id.btnExploreDemo).performClick());
            instrumentation.waitForIdleSync();
            assertEquals("Guest action must launch MainActivity", 1, mainMonitor.getHits());
            assertTrue(currentUid().isEmpty());
        } finally {
            instrumentation.removeMonitor(mainMonitor);
            FeatureUiTestSupport.close(login);
        }
    }

    @Test
    public void loginAndRegisterExposeGoogleSignInActionSafely() throws Exception {
        assumeTrue("Preserve any signed-in Firebase session", currentUid().isEmpty());
        Activity login = null;
        Activity register = null;
        try {
            login = FeatureUiTestSupport.open(LoginActivity.class);
            View loginGoogle = login.findViewById(R.id.btnContinueWithGoogle);
            assertNotNull("LoginActivity must expose btnContinueWithGoogle", loginGoogle);
            assertEquals(View.VISIBLE, loginGoogle.getVisibility());
            if (GoogleSignInHelper.resolveWebClientId(login).isEmpty()) {
                instrumentation.runOnMainSync(loginGoogle::performClick);
                instrumentation.waitForIdleSync();
                TextView error = login.findViewById(R.id.tvAuthError);
                assertEquals(View.VISIBLE, error.getVisibility());
                assertEquals(AuthErrorMessages.forCode(
                                "LOOPI_GOOGLE_NOT_CONFIGURED", AuthErrorMessages.Operation.SIGN_IN),
                        error.getText().toString());
            }
            FeatureUiTestSupport.capture("store-login-google");
            FeatureUiTestSupport.close(login);
            login = null;

            register = FeatureUiTestSupport.open(RegisterActivity.class);
            View registerGoogle = register.findViewById(R.id.btnContinueWithGoogle);
            assertNotNull("RegisterActivity must expose btnContinueWithGoogle", registerGoogle);
            assertEquals(View.VISIBLE, registerGoogle.getVisibility());
            FeatureUiTestSupport.capture("store-register-google");
        } finally {
            FeatureUiTestSupport.close(register);
            FeatureUiTestSupport.close(login);
        }
    }

    private String currentUid() {
        FirebaseUser user = new FirebaseAuthGateway(context).getCurrentUser();
        return user == null ? "" : user.getUid();
    }
}
