package com.campus.share.ui.auth;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.bumptech.glide.Glide;
import com.campus.share.MainActivity;
import com.campus.share.R;
import com.campus.share.auth.AuthErrorMessages;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.auth.GoogleSignInHelper;
import com.campus.share.auth.SavedAccountsStore;
import com.campus.share.data.MockDataRepository;
import com.campus.share.databinding.ActivityLoginBinding;
import com.campus.share.databinding.ItemSavedAccountBinding;
import com.campus.share.ui.splash.LaunchRoutePolicy;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseUser;

import java.util.List;

/** Real account authentication with 1-tap Saved Account quick login and Guest marketplace browsing. */
public class LoginActivity extends AppCompatActivity {
    private ActivityLoginBinding binding;
    private FirebaseAuthGateway auth;
    private boolean passwordVisible;
    private LoginState state;
    private boolean observing;
    private boolean navigating;
    private boolean requestingGoogleCredential;
    private CancellationSignal googleSignal;

    public static class LoginState extends ViewModel {
        Task<AuthResult> request;
        String feedback;
        String pendingEmail;
        String pendingPassword;
        boolean pendingRemember;
        boolean pendingGoogle;
        boolean pendingQuickLogin;

        void clearPendingSecrets() {
            pendingEmail = null;
            pendingPassword = null;
            pendingRemember = false;
            pendingGoogle = false;
            pendingQuickLogin = false;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        applyTransparentStatusBar();
        MockDataRepository.init(this);
        auth = new FirebaseAuthGateway(this);
        state = new ViewModelProvider(this).get(LoginState.class);
        binding = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        clearErrorOnChange(binding.etEmail, binding.etEmail);
        clearErrorOnChange(binding.etPassword, binding.layoutPasswordField);
        binding.ivPasswordToggle.setOnClickListener(v -> {
            passwordVisible = !passwordVisible;
            Typeface typeface = binding.etPassword.getTypeface();
            binding.etPassword.setInputType(InputType.TYPE_CLASS_TEXT | (passwordVisible
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            binding.etPassword.setTypeface(typeface);
            binding.ivPasswordToggle.setImageResource(passwordVisible ? R.drawable.cs_ic_eye_off : R.drawable.cs_ic_eye);
            binding.ivPasswordToggle.setContentDescription(passwordVisible ? "Ẩn mật khẩu" : "Hiện mật khẩu");
            binding.etPassword.setSelection(binding.etPassword.length());
        });
        binding.tvForgotPassword.setOnClickListener(v ->
                startActivity(new Intent(this, ForgotPasswordActivity.class)));
        binding.tvSignUp.setOnClickListener(v ->
                startActivity(new Intent(this, RegisterActivity.class)));
        binding.btnLogin.setOnClickListener(v -> signIn());
        binding.btnContinueWithGoogle.setOnClickListener(v -> signInWithGoogle());
        binding.etPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            signIn();
            return true;
        });
        binding.btnExploreDemo.setOnClickListener(v -> {
            Intent intent = new Intent(this, MainActivity.class).putExtra("OPEN_DEMO", true);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });
        renderSavedAccounts();
    }

    @Override
    protected void onStart() {
        super.onStart();
        renderSavedAccounts();
        if (state.feedback != null) showFeedback(state.feedback);
        if (state.request != null) {
            setBusy(true);
            observeSignIn();
        } else if (auth.getCurrentUser() != null) openAccount();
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

    @SuppressWarnings("deprecation")
    private void applyTransparentStatusBar() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            getWindow().setStatusBarColor(Color.TRANSPARENT);
        }
    }

    private void renderSavedAccounts() {
        if (binding == null) return;
        List<SavedAccountsStore.SavedAccount> saved = SavedAccountsStore.list(this);
        binding.containerSavedAccounts.removeAllViews();
        if (saved.isEmpty()) {
            binding.layoutSavedAccountsSection.setVisibility(View.GONE);
            return;
        }
        binding.layoutSavedAccountsSection.setVisibility(View.VISIBLE);
        boolean busy = state.request != null || requestingGoogleCredential;
        for (SavedAccountsStore.SavedAccount account : saved) {
            ItemSavedAccountBinding row = ItemSavedAccountBinding.inflate(
                    getLayoutInflater(), binding.containerSavedAccounts, false);
            row.tvSavedDisplayName.setText(account.getDisplayName());
            row.tvSavedEmail.setText(account.getEmail());
            row.tvSavedAvatarInitials.setText(account.getInitials());
            if (account.isGoogle()) {
                row.tvSavedMethodBadge.setText(R.string.login_badge_google);
            } else if (account.hasQuickPassword()) {
                row.tvSavedMethodBadge.setText(R.string.login_badge_one_tap);
            } else {
                row.tvSavedMethodBadge.setText(R.string.login_badge_email_only);
            }

            if (!account.getAvatarUri().isEmpty()) {
                row.ivSavedAvatar.setVisibility(View.VISIBLE);
                Glide.with(this)
                        .load(account.getAvatarUri())
                        .circleCrop()
                        .into(row.ivSavedAvatar);
            } else {
                row.ivSavedAvatar.setVisibility(View.GONE);
            }

            row.rowSavedAccount.setEnabled(!busy);
            row.rowSavedAccount.setAlpha(busy ? 0.6f : 1.0f);
            row.btnRemoveSavedAccount.setEnabled(!busy);
            row.rowSavedAccount.setOnClickListener(v -> onSavedAccountClicked(account));
            row.btnRemoveSavedAccount.setOnClickListener(v -> {
                if (state.request != null || requestingGoogleCredential) return;
                SavedAccountsStore.removeByEmail(this, account.getEmail());
                renderSavedAccounts();
                Toast.makeText(this, "Đã xóa tài khoản khỏi danh sách đăng nhập nhanh",
                        Toast.LENGTH_SHORT).show();
            });
            binding.containerSavedAccounts.addView(row.getRoot());
        }
    }

    private void onSavedAccountClicked(SavedAccountsStore.SavedAccount account) {
        if (state.request != null || requestingGoogleCredential || navigating) return;
        clearValidationStates();
        if (account.isGoogle()) {
            binding.cbRememberAccount.setChecked(true);
            signInWithGoogle();
            return;
        }
        binding.etEmail.setText(account.getEmail());
        binding.etEmail.setSelection(binding.etEmail.length());
        binding.cbRememberAccount.setChecked(true);
        if (account.hasQuickPassword()) {
            String savedPassword = SavedAccountsStore.decryptPassword(this, account.getEmail());
            if (!savedPassword.isEmpty()) {
                startEmailSignIn(account.getEmail(), savedPassword, true, true);
                return;
            }
            renderSavedAccounts();
        }
        binding.etPassword.setText("");
        binding.etPassword.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(binding.etPassword, InputMethodManager.SHOW_IMPLICIT);
    }

    private void clearValidationStates() {
        state.feedback = null;
        binding.tvAuthError.setVisibility(View.GONE);
        binding.etEmail.setError(null);
        binding.etPassword.setError(null);
        binding.etEmail.setActivated(false);
        binding.etPassword.setActivated(false);
        binding.layoutPasswordField.setActivated(false);
    }

    private void signIn() {
        if (state.request != null || requestingGoogleCredential || navigating) return;
        clearValidationStates();
        String email = binding.etEmail.getText().toString().trim();
        String password = binding.etPassword.getText().toString();
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.etEmail.setActivated(true);
            binding.etEmail.setError("Vui lòng nhập email hợp lệ");
            binding.etEmail.requestFocus();
            return;
        }
        if (password.isEmpty()) {
            binding.etPassword.setActivated(true);
            binding.layoutPasswordField.setActivated(true);
            binding.etPassword.setError("Vui lòng nhập mật khẩu");
            binding.etPassword.requestFocus();
            return;
        }
        startEmailSignIn(email, password, binding.cbRememberAccount.isChecked(), false);
    }

    private void startEmailSignIn(String email, String password, boolean remember, boolean quickLogin) {
        state.pendingEmail = email;
        state.pendingPassword = remember ? password : null;
        state.pendingRemember = remember;
        state.pendingGoogle = false;
        state.pendingQuickLogin = quickLogin;
        setBusy(true);
        state.request = auth.signIn(email, password);
        observeSignIn();
    }

    private void signInWithGoogle() {
        if (state.request != null || requestingGoogleCredential || navigating) return;
        clearValidationStates();
        String webClientId = GoogleSignInHelper.resolveWebClientId(this);
        if (webClientId.isEmpty()) {
            state.feedback = AuthErrorMessages.forCode(
                    "LOOPI_GOOGLE_NOT_CONFIGURED", AuthErrorMessages.Operation.SIGN_IN);
            showFeedback(state.feedback);
            return;
        }
        if (googleSignal != null) googleSignal.cancel();
        googleSignal = new CancellationSignal();
        requestingGoogleCredential = true;
        state.clearPendingSecrets();
        state.pendingRemember = binding.cbRememberAccount.isChecked();
        state.pendingGoogle = true;
        setBusy(true);
        GoogleSignInHelper.requestIdToken(this, webClientId, googleSignal,
                new GoogleSignInHelper.TokenCallback() {
                    @Override
                    public void onToken(String idToken) {
                        requestingGoogleCredential = false;
                        if (isFinishing() || isDestroyed()) return;
                        state.request = auth.signInWithGoogleIdToken(idToken);
                        observeSignIn();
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
                        state.feedback = AuthErrorMessages.forCode(
                                authErrorCode, AuthErrorMessages.Operation.SIGN_IN);
                        showFeedback(state.feedback);
                    }
                });
    }

    private void observeSignIn() {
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
            boolean wasQuickLogin = state.pendingQuickLogin;
            state.clearPendingSecrets();
            setBusy(false);

            FirebaseUser current = auth.getCurrentUser();
            if (task.isSuccessful() && current != null && task.getResult() != null
                    && task.getResult().getUser() != null && current.getUid()
                    .equals(task.getResult().getUser().getUid())) {
                if (wasGoogle) {
                    if (shouldRemember) {
                        SavedAccountsStore.saveGoogleAccount(this, current);
                    }
                } else if (shouldRemember && passwordToSave != null && !passwordToSave.isEmpty()) {
                    SavedAccountsStore.savePasswordAccount(this, current, attemptedEmail, passwordToSave);
                } else if (!shouldRemember && attemptedEmail != null && !attemptedEmail.isEmpty()) {
                    SavedAccountsStore.removeByEmail(this, attemptedEmail);
                }
                binding.etPassword.setText("");
                openAccount();
            } else {
                Exception error = task.getException();
                if (wasQuickLogin && attemptedEmail != null && isInvalidPasswordError(error)) {
                    SavedAccountsStore.clearBrokenPassword(this, attemptedEmail);
                    renderSavedAccounts();
                    binding.etEmail.setText(attemptedEmail);
                    binding.etPassword.setText("");
                    binding.etPassword.requestFocus();
                    state.feedback = "Mật khẩu đã lưu không còn hiệu lực. Vui lòng nhập mật khẩu mới để cập nhật.";
                } else {
                    state.feedback = FirebaseAuthGateway.errorMessage(error, AuthErrorMessages.Operation.SIGN_IN);
                }
                showFeedback(state.feedback);
            }
        });
    }

    private static boolean isInvalidPasswordError(Exception error) {
        if (error instanceof FirebaseAuthInvalidCredentialsException) return true;
        if (error instanceof FirebaseAuthException) {
            String code = ((FirebaseAuthException) error).getErrorCode();
            return "ERROR_WRONG_PASSWORD".equals(code) || "ERROR_INVALID_CREDENTIAL".equals(code);
        }
        return false;
    }

    private void setBusy(boolean value) {
        binding.btnLogin.setEnabled(!value);
        binding.btnLogin.setAlpha(value ? .6f : 1f);
        binding.btnLogin.setText(value && !requestingGoogleCredential ? "Đang đăng nhập…" : "Đăng nhập");
        binding.btnContinueWithGoogle.setEnabled(!value);
        binding.btnContinueWithGoogle.setAlpha(value ? .6f : 1f);
        binding.btnContinueWithGoogle.setText(requestingGoogleCredential
                ? "Đang kết nối…" : getString(R.string.auth_google_short));
        binding.progressAuth.setVisibility(value ? View.VISIBLE : View.GONE);
        binding.etEmail.setEnabled(!value);
        binding.etPassword.setEnabled(!value);
        binding.ivPasswordToggle.setEnabled(!value);
        binding.cbRememberAccount.setEnabled(!value);
        binding.tvForgotPassword.setEnabled(!value);
        binding.tvSignUp.setEnabled(!value);
        binding.tvSignUp.setAlpha(value ? .6f : 1f);
        binding.btnExploreDemo.setEnabled(!value);
        binding.btnExploreDemo.setAlpha(value ? .6f : 1f);
        int childCount = binding.containerSavedAccounts.getChildCount();
        for (int i = 0; i < childCount; i++) {
            View row = binding.containerSavedAccounts.getChildAt(i);
            row.setEnabled(!value);
            row.setAlpha(value ? 0.6f : 1.0f);
            View removeBtn = row.findViewById(R.id.btnRemoveSavedAccount);
            if (removeBtn != null) removeBtn.setEnabled(!value);
        }
    }

    private void showFeedback(String message) {
        binding.tvAuthError.setText(message);
        binding.tvAuthError.setVisibility(View.VISIBLE);
    }

    private void openAccount() {
        if (navigating || isFinishing()) return;
        navigating = true;
        LaunchRoutePolicy.Destination destination =
                LaunchRoutePolicy.resolveSignedIn(auth.hasVerifiedEmail());
        Class<?> target = destination == LaunchRoutePolicy.Destination.MAIN
                ? MainActivity.class : AccountStatusActivity.class;
        Intent intent = new Intent(this, target);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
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
