package com.campus.share.ui.auth;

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
import android.widget.EditText;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.campus.share.MainActivity;
import com.campus.share.R;
import com.campus.share.auth.AuthErrorMessages;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.auth.GoogleSignInHelper;
import com.campus.share.data.MockDataRepository;
import com.campus.share.databinding.ActivityLoginBinding;
import com.campus.share.ui.splash.LaunchRoutePolicy;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.AuthResult;

/** Real account authentication with optional Guest marketplace browsing. */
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
    }

    @Override
    protected void onStart() {
        super.onStart();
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

    private void signIn() {
        if (state.request != null || requestingGoogleCredential || navigating) return;
        state.feedback = null;
        binding.tvAuthError.setVisibility(View.GONE);
        binding.etEmail.setActivated(false);
        binding.etPassword.setActivated(false);
        binding.layoutPasswordField.setActivated(false);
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
        setBusy(true);
        state.request = auth.signIn(email, password);
        observeSignIn();
    }

    private void signInWithGoogle() {
        if (state.request != null || requestingGoogleCredential || navigating) return;
        state.feedback = null;
        binding.tvAuthError.setVisibility(View.GONE);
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
                        if (isFinishing() || isDestroyed()) return;
                        setBusy(false);
                    }

                    @Override
                    public void onError(String authErrorCode) {
                        requestingGoogleCredential = false;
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
            setBusy(false);
            if (task.isSuccessful() && auth.getCurrentUser() != null && task.getResult() != null
                    && task.getResult().getUser() != null && auth.getCurrentUser().getUid()
                    .equals(task.getResult().getUser().getUid())) {
                binding.etPassword.setText("");
                openAccount();
            } else {
                state.feedback = FirebaseAuthGateway.errorMessage(task.getException(), AuthErrorMessages.Operation.SIGN_IN);
                showFeedback(state.feedback);
            }
        });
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
        binding.tvForgotPassword.setEnabled(!value);
        binding.tvSignUp.setEnabled(!value);
        binding.tvSignUp.setAlpha(value ? .6f : 1f);
        binding.btnExploreDemo.setEnabled(!value);
        binding.btnExploreDemo.setAlpha(value ? .6f : 1f);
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
