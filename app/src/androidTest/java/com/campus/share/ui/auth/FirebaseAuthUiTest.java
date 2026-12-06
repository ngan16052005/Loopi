package com.campus.share.ui.auth;

import android.app.Activity;
import android.app.Instrumentation;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.lifecycle.ViewModelProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.FeatureUiTestSupport;
import com.campus.share.R;
import com.campus.share.auth.AuthErrorMessages;
import com.campus.share.auth.FirebaseAuthGateway;
import com.google.android.gms.tasks.TaskCompletionSource;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.AuthResult;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** Exercises validation and asynchronous lifecycle handling without contacting an auth endpoint. */
@RunWith(AndroidJUnit4.class)
public class FirebaseAuthUiTest {
    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();

    @Before
    public void preserveAnyExistingRealSession() {
        assumeTrue("UI tests leave an existing Firebase session untouched",
                new FirebaseAuthGateway(FeatureUiTestSupport.context()).getCurrentUser() == null);
    }

    @Test
    public void loginValidationAndPendingRequestSurviveRecreation() throws Exception {
        Activity activity = FeatureUiTestSupport.open(LoginActivity.class);
        TaskCompletionSource<AuthResult> pending = new TaskCompletionSource<>();
        try {
            LoginActivity initial = (LoginActivity) activity;
            FeatureUiTestSupport.capture("auth-login");
            instrumentation.runOnMainSync(() -> {
                field(initial, R.id.etEmail).setText("email-khong-hop-le");
                field(initial, R.id.etPassword).setText("mat-khau-kiem-thu");
                initial.findViewById(R.id.btnLogin).performClick();
            });
            assertNotNull(field(initial, R.id.etEmail).getError());
            LoginActivity.LoginState originalState = new ViewModelProvider(initial)
                    .get(LoginActivity.LoginState.class);
            assertNull("Invalid email must not start sign-in", originalState.request);
            instrumentation.runOnMainSync(() -> {
                field(initial, R.id.etEmail).setText("loopi-ui@example.com");
                field(initial, R.id.etPassword).setText("");
                initial.findViewById(R.id.btnLogin).performClick();
            });
            assertNotNull(field(initial, R.id.etPassword).getError());
            assertNull("Missing password must not start sign-in", originalState.request);
            assertFalse("Passwords must never enter saved view state",
                    field(initial, R.id.etPassword).isSaveEnabled());

            instrumentation.runOnMainSync(() -> {
                field(initial, R.id.etPassword).setText("MatKhauChiTrongBoNho");
                originalState.request = pending.getTask();
            });
            activity = FeatureUiTestSupport.recreate(initial);
            LoginActivity recreated = (LoginActivity) activity;
            LoginActivity.LoginState retainedState = new ViewModelProvider(recreated)
                    .get(LoginActivity.LoginState.class);
            assertSame("The request must stay attached to its retained state", originalState, retainedState);
            assertEquals("A recreated screen must not restore a password", "",
                    field(recreated, R.id.etPassword).getText().toString());
            assertFalse(recreated.findViewById(R.id.btnLogin).isEnabled());
            assertFalse(recreated.findViewById(R.id.btnExploreDemo).isEnabled());
            assertEquals(View.VISIBLE, recreated.findViewById(R.id.progressAuth).getVisibility());
            instrumentation.runOnMainSync(() -> recreated.findViewById(R.id.btnLogin).performClick());
            assertSame("Repeated submission must not replace the pending request",
                    pending.getTask(), retainedState.request);

            instrumentation.runOnMainSync(() -> pending.setException(new FirebaseNetworkException("Controlled test failure")));
            instrumentation.waitForIdleSync();
            assertNull(retainedState.request);
            assertTrue(recreated.findViewById(R.id.btnLogin).isEnabled());
            assertTrue(recreated.findViewById(R.id.btnExploreDemo).isEnabled());
            assertEquals(View.GONE, recreated.findViewById(R.id.progressAuth).getVisibility());
            assertEquals(AuthErrorMessages.forCode("ERROR_NETWORK_REQUEST_FAILED", AuthErrorMessages.Operation.SIGN_IN),
                    text(recreated, R.id.tvAuthError));
            FeatureUiTestSupport.capture("auth-login-error");
        } finally {
            FeatureUiTestSupport.close(activity);
        }
    }

    @Test
    public void registerValidationAndFailureSurviveRecreation() throws Exception {
        Activity activity = FeatureUiTestSupport.open(RegisterActivity.class);
        TaskCompletionSource<AuthResult> pending = new TaskCompletionSource<>();
        try {
            RegisterActivity initial = (RegisterActivity) activity;
            FeatureUiTestSupport.capture("auth-register");
            RegisterActivity.RegistrationState originalState = new ViewModelProvider(initial)
                    .get(RegisterActivity.RegistrationState.class);
            instrumentation.runOnMainSync(() -> {
                field(initial, R.id.etEmail).setText("loopi-ui@example.com");
                field(initial, R.id.etPassword).setText("1234567");
                field(initial, R.id.etConfirmPassword).setText("1234567");
                initial.findViewById(R.id.btnCreateAccount).performClick();
            });
            assertNotNull(field(initial, R.id.etPassword).getError());
            assertNull("A short password must not create an account", originalState.request);
            instrumentation.runOnMainSync(() -> {
                field(initial, R.id.etPassword).setText("MatKhauKiemThu123");
                field(initial, R.id.etConfirmPassword).setText("KhongKhop123");
                initial.findViewById(R.id.btnCreateAccount).performClick();
            });
            assertNotNull(field(initial, R.id.etConfirmPassword).getError());
            assertNull("A mismatched confirmation must not create an account", originalState.request);
            assertFalse(field(initial, R.id.etPassword).isSaveEnabled());
            assertFalse(field(initial, R.id.etConfirmPassword).isSaveEnabled());
            instrumentation.runOnMainSync(() -> originalState.request = pending.getTask());

            activity = FeatureUiTestSupport.recreate(initial);
            RegisterActivity recreated = (RegisterActivity) activity;
            RegisterActivity.RegistrationState retainedState = new ViewModelProvider(recreated)
                    .get(RegisterActivity.RegistrationState.class);
            assertSame(originalState, retainedState);
            assertEquals("", field(recreated, R.id.etPassword).getText().toString());
            assertEquals("", field(recreated, R.id.etConfirmPassword).getText().toString());
            assertFalse(recreated.findViewById(R.id.btnCreateAccount).isEnabled());
            assertFalse(recreated.findViewById(R.id.tvLogin).isEnabled());
            instrumentation.runOnMainSync(() -> recreated.findViewById(R.id.btnCreateAccount).performClick());
            assertSame("Duplicate registration must remain blocked", pending.getTask(), retainedState.request);
            instrumentation.runOnMainSync(() -> pending.setException(new FirebaseNetworkException("Controlled test failure")));
            instrumentation.waitForIdleSync();
            assertNull(retainedState.request);
            assertTrue(recreated.findViewById(R.id.btnCreateAccount).isEnabled());
            String failure = AuthErrorMessages.forCode("ERROR_NETWORK_REQUEST_FAILED", AuthErrorMessages.Operation.REGISTER);
            assertEquals(failure, text(recreated, R.id.tvRegisterFeedback));
            activity = FeatureUiTestSupport.recreate(recreated);
            assertEquals("Failure must remain understandable after another rotation", failure,
                    text(activity, R.id.tvRegisterFeedback));
            FeatureUiTestSupport.capture("auth-register-error");
        } finally {
            FeatureUiTestSupport.close(activity);
        }
    }

    @Test
    public void resetValidatesEmailAndReattachesPendingRequest() throws Exception {
        Activity activity = FeatureUiTestSupport.open(ForgotPasswordActivity.class);
        TaskCompletionSource<Void> pending = new TaskCompletionSource<>();
        try {
            ForgotPasswordActivity initial = (ForgotPasswordActivity) activity;
            FeatureUiTestSupport.capture("auth-reset");
            ForgotPasswordActivity.ResetState originalState = new ViewModelProvider(initial)
                    .get(ForgotPasswordActivity.ResetState.class);
            instrumentation.runOnMainSync(() -> {
                field(initial, R.id.etEmail).setText("email-khong-hop-le");
                initial.findViewById(R.id.btnSubmit).performClick();
            });
            assertNotNull(field(initial, R.id.etEmail).getError());
            assertNull("Invalid email must never send a reset request", originalState.request);
            instrumentation.runOnMainSync(() -> {
                field(initial, R.id.etEmail).setText("loopi-ui@example.com");
                originalState.request = pending.getTask();
            });
            assertNull("Correcting the email must clear its stale validation error",
                    field(initial, R.id.etEmail).getError());
            activity = FeatureUiTestSupport.recreate(initial);
            ForgotPasswordActivity recreated = (ForgotPasswordActivity) activity;
            ForgotPasswordActivity.ResetState retainedState = new ViewModelProvider(recreated)
                    .get(ForgotPasswordActivity.ResetState.class);
            assertSame(originalState, retainedState);
            assertFalse(recreated.findViewById(R.id.btnSubmit).isEnabled());
            assertEquals(View.VISIBLE, recreated.findViewById(R.id.progressReset).getVisibility());
            instrumentation.runOnMainSync(() -> recreated.findViewById(R.id.btnSubmit).performClick());
            assertSame("Duplicate reset must remain blocked", pending.getTask(), retainedState.request);
            instrumentation.runOnMainSync(() -> pending.setResult(null));
            instrumentation.waitForIdleSync();
            assertNull(retainedState.request);
            assertTrue(recreated.findViewById(R.id.btnSubmit).isEnabled());
            assertEquals(AuthErrorMessages.RESET_CONFIRMATION, text(recreated, R.id.tvResetFeedback));
            assertNull("A successful reset must not display an invalid-email indicator",
                    field(recreated, R.id.etEmail).getError());
            activity = FeatureUiTestSupport.recreate(recreated);
            assertEquals(AuthErrorMessages.RESET_CONFIRMATION, text(activity, R.id.tvResetFeedback));
            assertNull("Recreation must not restore the corrected email's old error",
                    field(activity, R.id.etEmail).getError());
            FeatureUiTestSupport.capture("auth-reset-confirmation");
        } finally {
            FeatureUiTestSupport.close(activity);
        }
    }

    private EditText field(Activity activity, int viewId) {
        return activity.findViewById(viewId);
    }

    private String text(Activity activity, int viewId) {
        return ((TextView) activity.findViewById(viewId)).getText().toString();
    }
}
