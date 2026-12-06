package com.campus.share.ui.auth;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.campus.share.auth.AuthErrorMessages;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.databinding.ActivityForgotPasswordBinding;
import com.google.android.gms.tasks.Task;

public class ForgotPasswordActivity extends AppCompatActivity {
    private ActivityForgotPasswordBinding binding;
    private FirebaseAuthGateway auth;
    private ResetState state;
    private boolean observing;

    public static class ResetState extends ViewModel {
        Task<Void> request;
        String feedback;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityForgotPasswordBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        auth = new FirebaseAuthGateway(this);
        state = new ViewModelProvider(this).get(ResetState.class);
        binding.etEmail.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                binding.etEmail.setError(null);
                binding.etEmail.setActivated(false);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        binding.btnBackForgot.setOnClickListener(v -> finish());
        binding.btnSubmit.setOnClickListener(v -> sendReset());
        binding.btnBackToLogin.setOnClickListener(v -> {
            startActivity(new Intent(this, LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
            finish();
        });
        binding.etEmail.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            sendReset();
            return true;
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (state.feedback != null) showFeedback(state.feedback);
        if (state.request != null) {
            setBusy(true);
            observeReset();
        }
    }

    @Override
    protected void onStop() {
        observing = false;
        super.onStop();
    }

    private void sendReset() {
        if (state.request != null) return;
        String email = binding.etEmail.getText().toString().trim();
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.etEmail.setActivated(true);
            binding.etEmail.setError("Vui lòng nhập email hợp lệ");
            binding.etEmail.requestFocus();
            return;
        }
        binding.etEmail.setActivated(false);
        binding.etEmail.setError(null);
        state.feedback = null;
        binding.tvResetFeedback.setVisibility(View.GONE);
        setBusy(true);
        state.request = auth.sendPasswordResetEmail(email);
        observeReset();
    }

    private void observeReset() {
        if (observing || state.request == null) return;
        observing = true;
        Task<Void> request = state.request;
        request.addOnCompleteListener(this, task -> {
            observing = false;
            if (isFinishing() || isDestroyed() || state.request != request) return;
            state.request = null;
            setBusy(false);
            state.feedback = task.isSuccessful() ? AuthErrorMessages.RESET_CONFIRMATION
                    : FirebaseAuthGateway.errorMessage(task.getException(), AuthErrorMessages.Operation.RESET_PASSWORD);
            showFeedback(state.feedback);
        });
    }

    private void setBusy(boolean busy) {
        binding.btnSubmit.setEnabled(!busy);
        binding.btnSubmit.setText(busy ? "Đang gửi yêu cầu…" : "Gửi hướng dẫn");
        binding.etEmail.setEnabled(!busy);
        binding.btnBackToLogin.setEnabled(!busy);
        binding.btnBackForgot.setEnabled(!busy);
        binding.progressReset.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    private void showFeedback(String message) {
        binding.tvResetFeedback.setText(message);
        binding.tvResetFeedback.setVisibility(View.VISIBLE);
    }
}
