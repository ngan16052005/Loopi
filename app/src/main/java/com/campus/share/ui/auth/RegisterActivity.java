package com.campus.share.ui.auth;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.campus.share.MainActivity;
import com.campus.share.R;
import com.campus.share.auth.AuthErrorMessages;
import com.campus.share.auth.AuthPolicy;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.auth.GoogleSignInHelper;
import com.campus.share.auth.SavedAccountsStore;
import com.campus.share.databinding.ActivityRegisterBinding;
import com.campus.share.ui.common.LoopiLegalDialogFragment;
import com.campus.share.ui.splash.LaunchRoutePolicy;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseUser;

public class RegisterActivity extends AppCompatActivity {
    private ActivityRegisterBinding binding;
    private FirebaseAuthGateway auth;
    private RegistrationState state;
    private boolean observing;
    private boolean passwordVisible;
    private boolean confirmationVisible;
    private boolean requestingGoogleCredential;
    private CancellationSignal googleSignal;

    public static class RegistrationState extends ViewModel {
        Task<AuthResult> request;
        String feedback;
        boolean sendVerificationAfterSuccess;
        String pendingEmail;
        String pendingPassword;
        boolean pendingRemember;
        boolean pendingGoogle;

        void clearPendingSecrets() {
            pendingEmail = null;
            pendingPassword = null;
            pendingRemember = false;
            pendingGoogle = false;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityRegisterBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        auth = new FirebaseAuthGateway(this);
        state = new ViewModelProvider(this).get(RegistrationState.class);
        clearErrorOnChange(binding.etEmail, binding.etEmail);
        clearErrorOnChange(binding.etPassword, binding.layoutPasswordField);
        clearErrorOnChange(binding.etConfirmPassword, binding.layoutConfirmPasswordField);
        binding.ivPasswordToggle.setOnClickListener(v -> {
            passwordVisible = !passwordVisible;
            applyPasswordVisibility(binding.etPassword, binding.ivPasswordToggle, passwordVisible,
                    "Ẩn mật khẩu", "Hiện mật khẩu");
        });
        binding.ivConfirmPasswordToggle.setOnClickListener(v -> {
            confirmationVisible = !confirmationVisible;
            applyPasswordVisibility(binding.etConfirmPassword, binding.ivConfirmPasswordToggle, confirmationVisible,
                    "Ẩn mật khẩu nhập lại", "Hiện mật khẩu nhập lại");
        });
        binding.btnCreateAccount.setOnClickListener(v -> register());
        binding.btnContinueWithGoogle.setOnClickListener(v -> continueWithGoogle());
        binding.btnRegisterLegal.setOnClickListener(v -> LoopiLegalDialogFragment.show(
                getSupportFragmentManager(), LoopiLegalDialogFragment.TAB_TERMS));
        binding.etConfirmPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            register();
            return true;
        });
        binding.tvLogin.setOnClickListener(v -> {
            startActivity(new Intent(this, LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
            finish();
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (state.feedback != null) showFeedback(state.feedback);
        if (state.request != null) {
            setBusy(true);
            observeRegistration();
        } else if (auth.getCurrentUser() != null) {
            routeAfterAuthentication(false);
        }
    }

    @Override
    protected void onStop() {
        observing = false;
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (googleSignal != null) {
            googleSignal.cancel();
            googleSignal = null;
        }
        super.onDestroy();
    }

    private void register() {
        if (state.request != null || requestingGoogleCredential) return;
        state.feedback = null;
        binding.tvRegisterFeedback.setVisibility(View.GONE);
        binding.etEmail.setActivated(false);
        binding.etPassword.setActivated(false);
        binding.layoutPasswordField.setActivated(false);
        binding.etConfirmPassword.setActivated(false);
        binding.layoutConfirmPasswordField.setActivated(false);
        String email = binding.etEmail.getText().toString().trim();
        String password = binding.etPassword.getText().toString();
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.etEmail.setActivated(true);
            binding.etEmail.setError("Vui lòng nhập email hợp lệ");
            binding.etEmail.requestFocus();
            return;
        }
        if (password.length() < AuthPolicy.MIN_NEW_PASSWORD_LENGTH) {
            binding.etPassword.setActivated(true);
            binding.layoutPasswordField.setActivated(true);
            binding.etPassword.setError("Mật khẩu cần ít nhất " + AuthPolicy.MIN_NEW_PASSWORD_LENGTH + " ký tự");
            binding.etPassword.requestFocus();
            return;
        }
        if (!password.equals(binding.etConfirmPassword.getText().toString())) {
            binding.etConfirmPassword.setActivated(true);
            binding.layoutConfirmPasswordField.setActivated(true);
            binding.etConfirmPassword.setError("Mật khẩu nhập lại chưa khớp");
            binding.etConfirmPassword.requestFocus();
            return;
        }
        setBusy(true);
        state.sendVerificationAfterSuccess = true;
        state.pendingEmail = email;
        state.pendingRemember = binding.cbRememberRegister.isChecked();
        state.pendingPassword = state.pendingRemember ? password : null;
        state.pendingGoogle = false;
        state.request = auth.register(email, password);
        observeRegistration();
    }

    private void continueWithGoogle() {
        if (state.request != null || requestingGoogleCredential) return;
        state.feedback = null;
        binding.tvRegisterFeedback.setVisibility(View.GONE);
        String webClientId = GoogleSignInHelper.resolveWebClientId(this);
        if (webClientId.isEmpty()) {
            showFeedback(AuthErrorMessages.forCode(
                    "LOOPI_GOOGLE_NOT_CONFIGURED", AuthErrorMessages.Operation.SIGN_IN));
            return;
        }
        if (googleSignal != null) googleSignal.cancel();
        googleSignal = new CancellationSignal();
        requestingGoogleCredential = true;
        state.clearPendingSecrets();
        state.pendingRemember = binding.cbRememberRegister.isChecked();
        state.pendingGoogle = true;
        setBusy(true);
        GoogleSignInHelper.requestIdToken(this, webClientId, googleSignal,
                new GoogleSignInHelper.TokenCallback() {
                    @Override
                    public void onToken(String idToken) {
                        requestingGoogleCredential = false;
                        if (isFinishing() || isDestroyed()) return;
                        state.sendVerificationAfterSuccess = false;
                        state.request = auth.signInWithGoogleIdToken(idToken);
                        observeRegistration();
                    }

                    @Override
                    public void onCancelled() {
                        requestingGoogleCredential = false;
                        state.clearPendingSecrets();
                        if (isFinishing() || isDestroyed()) return;
                        setBusy(false);
                    }

                    @Override
                    public void onError(String authErrorCode) {
                        requestingGoogleCredential = false;
                        state.clearPendingSecrets();
                        if (isFinishing() || isDestroyed()) return;
                        setBusy(false);
                        showFeedback(AuthErrorMessages.forCode(
                                authErrorCode, AuthErrorMessages.Operation.SIGN_IN));
                    }
                });
    }

    private void observeRegistration() {
        if (observing || state.request == null) return;
        observing = true;
        Task<AuthResult> request = state.request;
        request.addOnCompleteListener(this, task -> {
            observing = false;
            if (isFinishing() || isDestroyed() || state.request != request) return;
            state.request = null;
            String attemptedEmail = state.pendingEmail;
            String passwordToSave = state.pendingPassword;
            boolean shouldRemember = state.pendingRemember;
            boolean wasGoogle = state.pendingGoogle;
            state.clearPendingSecrets();
            setBusy(false);
            if (!task.isSuccessful()) {
                AuthErrorMessages.Operation op = state.sendVerificationAfterSuccess
                        ? AuthErrorMessages.Operation.REGISTER : AuthErrorMessages.Operation.SIGN_IN;
                state.feedback = FirebaseAuthGateway.errorMessage(task.getException(), op);
                showFeedback(state.feedback);
                return;
            }
            FirebaseUser user = auth.getCurrentUser();
            FirebaseUser created = task.getResult() == null ? null : task.getResult().getUser();
            if (user == null || created == null || !user.getUid().equals(created.getUid())) {
                state.feedback = "Phiên đăng nhập đã thay đổi. Vui lòng đăng nhập lại.";
                showFeedback(state.feedback);
                return;
            }
            if (shouldRemember) {
                if (wasGoogle) {
                    SavedAccountsStore.saveGoogleAccount(this, user);
                } else if (passwordToSave != null && !passwordToSave.isEmpty()) {
                    SavedAccountsStore.savePasswordAccount(this, user, attemptedEmail, passwordToSave);
                }
            }
            binding.etPassword.setText("");
            binding.etConfirmPassword.setText("");
            routeAfterAuthentication(state.sendVerificationAfterSuccess);
        });
    }

    private void routeAfterAuthentication(boolean sendVerification) {
        LaunchRoutePolicy.Destination destination =
                LaunchRoutePolicy.resolveSignedIn(auth.hasVerifiedEmail());
        Intent intent = destination == LaunchRoutePolicy.Destination.MAIN
                ? new Intent(this, MainActivity.class)
                : new Intent(this, AccountStatusActivity.class)
                        .putExtra(AccountStatusActivity.EXTRA_SEND_VERIFICATION, sendVerification);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void setBusy(boolean busy) {
        binding.btnCreateAccount.setEnabled(!busy);
        binding.btnCreateAccount.setText(busy ? "Đang tạo tài khoản…" : "Tạo tài khoản");
        binding.btnContinueWithGoogle.setEnabled(!busy);
        binding.btnContinueWithGoogle.setText(requestingGoogleCredential
                ? R.string.auth_connecting_google : R.string.auth_continue_google);
        binding.progressRegister.setVisibility(busy ? View.VISIBLE : View.GONE);
        binding.etEmail.setEnabled(!busy);
        binding.etPassword.setEnabled(!busy);
        binding.etConfirmPassword.setEnabled(!busy);
        binding.ivPasswordToggle.setEnabled(!busy);
        binding.ivConfirmPasswordToggle.setEnabled(!busy);
        binding.cbRememberRegister.setEnabled(!busy);
        binding.btnRegisterLegal.setEnabled(!busy);
        binding.tvLogin.setEnabled(!busy);
    }

    private void showFeedback(String message) {
        state.feedback = message;
        binding.tvRegisterFeedback.setText(message);
        binding.tvRegisterFeedback.setVisibility(View.VISIBLE);
    }

    private void applyPasswordVisibility(EditText field, ImageView toggle, boolean visible,
                                         String hideDesc, String showDesc) {
        Typeface typeface = field.getTypeface();
        field.setInputType(visible
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setTypeface(typeface);
        toggle.setImageResource(visible ? R.drawable.cs_ic_eye_off : R.drawable.cs_ic_eye);
        toggle.setContentDescription(visible ? hideDesc : showDesc);
        field.setSelection(field.length());
    }

    private void clearErrorOnChange(EditText field, View borderTarget) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                field.setError(null);
                field.setActivated(false);
                borderTarget.setActivated(false);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
    }
}
