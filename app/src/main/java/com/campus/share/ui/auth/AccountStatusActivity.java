package com.campus.share.ui.auth;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.ImageViewCompat;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.campus.share.MainActivity;
import com.campus.share.R;
import com.campus.share.auth.AuthErrorMessages;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.databinding.ActivityAccountStatusBinding;
import com.campus.share.data.UserProfileRepository;
import com.campus.share.model.UserProfile;
import com.campus.share.ui.profile.ProfileActivity;
import com.campus.share.utils.PasswordDialogHelper;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.FirebaseApp;
import com.google.firebase.firestore.FirebaseFirestore;

/** Email verification and account controls for the signed-in Firebase user. */
public class AccountStatusActivity extends AppCompatActivity {
    public static final String EXTRA_SEND_VERIFICATION = "SEND_VERIFICATION";
    private static final int COLOR_VERIFIED_FG = 0xFF137333;
    private static final int COLOR_PENDING_FG = 0xFFB45309;
    private ActivityAccountStatusBinding binding;
    private FirebaseAuthGateway auth;
    private AccountState state;
    private boolean observing;
    private boolean started;
    private boolean observingProfile;
    private UserProfileRepository profileRepository;
    private FirebaseAuth sessionAuth;
    private FirebaseAuth.AuthStateListener sessionListener;
    private VerificationResendCooldown resendCooldown;
    private final Runnable updateResendCountdown = this::updateResendButton;

    public static class AccountState extends ViewModel {
        Task<Void> request;
        AuthErrorMessages.Operation operation;
        boolean verificationRequested;
        String uid;
        String feedback;
        Task<UserProfile> profileRequest;
        UserProfile profile;
        boolean profileLoaded;
        String profileError;
    }

    protected FirebaseApp accountFirebaseApp() { return FirebaseApp.getInstance(); }

    protected Intent profileEditorIntent() { return new Intent(this, ProfileActivity.class); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityAccountStatusBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        auth = new FirebaseAuthGateway(this, accountFirebaseApp());
        sessionAuth = FirebaseAuth.getInstance(accountFirebaseApp());
        profileRepository = new UserProfileRepository(FirebaseFirestore.getInstance(accountFirebaseApp()));
        state = new ViewModelProvider(this).get(AccountState.class);
        resendCooldown = new VerificationResendCooldown(
                getSharedPreferences("email_verification_resend_v1", MODE_PRIVATE));
        if (savedInstanceState != null) {
            state.verificationRequested |= savedInstanceState.getBoolean("verification_requested", false);
            if (state.uid == null) state.uid = savedInstanceState.getString("verification_uid");
        }
        binding.btnCheckVerification.setOnClickListener(v -> checkVerification());
        binding.btnResendVerification.setOnClickListener(v -> sendVerification());
        binding.btnChangeAccountPassword.setOnClickListener(v -> PasswordDialogHelper.showChangePasswordDialog(this));
        binding.btnAccountProfile.setOnClickListener(v -> {
            if (!sameProfileAccount()) { openLogin(); return; }
            if (state.request != null || state.profileRequest != null) return;
            if (!state.profileLoaded || state.profileError != null) loadProfileSummary();
            else startActivity(profileEditorIntent());
        });
        binding.btnBackAccountStatus.setVisibility(isTaskRoot() ? View.GONE : View.VISIBLE);
        binding.btnBackAccountStatus.setOnClickListener(v -> finish());
        binding.btnExploreAccountDemo.setOnClickListener(v -> {
            Intent intent = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
            finish();
        });
        binding.btnSignOutAccount.setOnClickListener(v -> {
            auth.signOut();
            openLogin();
        });
        binding.btnDeleteAccount.setOnClickListener(v ->
                DeleteAccountDialog.show(this, accountFirebaseApp()));
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) {
            openLogin();
            return;
        }
        if (state.uid != null && !state.uid.equals(user.getUid())) {
            state.request = null;
            state.feedback = null;
            // A registration intent must never send a verification email for a different account.
            openLogin();
            return;
        }
        state.uid = user.getUid();
        sessionListener = firebaseAuth -> {
            if (!isFinishing() && !isDestroyed() && !sameProfileAccount()) {
                binding.getRoot().setVisibility(View.INVISIBLE);
                openLogin();
            }
        };
        sessionAuth.addAuthStateListener(sessionListener);
        renderUser(user);
        setBusy(state.request != null);
        if (state.feedback != null) showFeedback(state.feedback);
        if (state.request != null) {
            setBusy(true);
            observeRequest();
        } else if (!state.verificationRequested && !user.isEmailVerified()
                && getIntent().getBooleanExtra(EXTRA_SEND_VERIFICATION, false)) {
            sendVerification();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing() || !sameProfileAccount()) return;
        // A quick save can return from the editor before this screen is stopped.
        // Refresh on resume so the saved profile appears even without another onStart.
        if (state.profileRequest == null) loadProfileSummary();
        else observeProfileSummary();
    }

    @Override
    protected void onStop() {
        started = false;
        binding.btnResendVerification.removeCallbacks(updateResendCountdown);
        observing = false;
        observingProfile = false;
        if (sessionListener != null) sessionAuth.removeAuthStateListener(sessionListener);
        sessionListener = null;
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (binding != null) {
            binding.btnResendVerification.removeCallbacks(updateResendCountdown);
        }
        if (sessionAuth != null && sessionListener != null) {
            sessionAuth.removeAuthStateListener(sessionListener);
            sessionListener = null;
        }
        super.onDestroy();
    }

    private boolean sameProfileAccount() {
        FirebaseUser user = auth.getCurrentUser();
        return user != null && user.getUid().equals(state.uid);
    }

    private void loadProfileSummary() {
        if (!sameProfileAccount() || state.profileRequest != null) return;
        state.profileError = null;
        state.profileRequest = profileRepository.load(state.uid);
        renderProfileSummary();
        observeProfileSummary();
    }

    private void observeProfileSummary() {
        if (observingProfile || state.profileRequest == null) return;
        observingProfile = true;
        Task<UserProfile> request = state.profileRequest;
        request.addOnCompleteListener(this, task -> {
            observingProfile = false;
            if (state.profileRequest != request || isFinishing() || isDestroyed()) return;
            if (!sameProfileAccount()) { openLogin(); return; }
            state.profileRequest = null;
            if (task.isSuccessful()) {
                state.profile = task.getResult();
                state.profileLoaded = true;
                state.profileError = null;
            } else state.profileError = UserProfileRepository.errorMessage(task.getException());
            renderProfileSummary();
        });
        renderProfileSummary();
    }

    private void renderProfileSummary() {
        boolean loading = state.profileRequest != null;
        String saved = state.profile == null ? "" : state.profile.getDisplayName()
                + (state.profile.getCity().isEmpty() ? "" : " · " + state.profile.getCity());
        binding.tvAccountProfileSummary.setText(state.profileError != null
                ? getString(R.string.account_profile_load_failed, saved.isEmpty() ? "" : saved + "\n")
                : loading ? getString(R.string.account_profile_loading, saved.isEmpty() ? "" : saved + "\n")
                : !state.profileLoaded ? getString(R.string.account_profile_loading, "")
                : state.profile == null ? getString(R.string.account_profile_missing)
                : getString(R.string.account_profile_saved, saved));
        binding.btnAccountProfile.setEnabled(!loading && state.request == null);
        binding.btnAccountProfile.setText(loading ? R.string.account_profile_loading_button
                : state.profileError != null ? R.string.account_profile_retry
                : state.profile == null ? R.string.account_profile_complete : R.string.account_profile_edit);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean("verification_requested", state.verificationRequested);
        outState.putString("verification_uid", state.uid);
        super.onSaveInstanceState(outState);
    }

    private void checkVerification() {
        if (state.request != null) return;
        state.operation = AuthErrorMessages.Operation.RELOAD;
        state.request = auth.reloadCurrentUser();
        setBusy(true);
        observeRequest();
    }

    private void sendVerification() {
        if (state.request != null) return;
        FirebaseUser user = auth.getCurrentUser();
        if (user == null || !user.getUid().equals(state.uid)) {
            openLogin();
            return;
        }
        state.verificationRequested = true;
        if (user.isEmailVerified()
                || resendCooldown.remainingSeconds(state.uid, System.currentTimeMillis()) > 0) {
            updateResendButton();
            return;
        }
        state.operation = AuthErrorMessages.Operation.VERIFY_EMAIL;
        state.request = auth.sendEmailVerification();
        setBusy(true);
        observeRequest();
    }

    private void observeRequest() {
        if (observing || state.request == null) return;
        observing = true;
        Task<Void> request = state.request;
        request.addOnCompleteListener(this, task -> {
            observing = false;
            if (isFinishing() || isDestroyed() || state.request != request) return;
            state.request = null;
            FirebaseUser user = auth.getCurrentUser();
            if (user == null || !user.getUid().equals(state.uid)) {
                openLogin();
                return;
            }
            if (state.operation == AuthErrorMessages.Operation.VERIFY_EMAIL) {
                resendCooldown.onSendFinished(state.uid, task.isSuccessful(), System.currentTimeMillis());
            }
            setBusy(false);
            renderUser(user);
            if (!task.isSuccessful()) {
                state.feedback = FirebaseAuthGateway.errorMessage(task.getException(), state.operation);
            } else if (state.operation == AuthErrorMessages.Operation.VERIFY_EMAIL) {
                state.feedback = "Đã gửi email xác minh. Hãy kiểm tra hộp thư và thư rác, sau đó quay lại kiểm tra xác minh.";
            } else {
                state.feedback = user.isEmailVerified() ? "Email của bạn đã được xác minh."
                        : "Email chưa được xác minh. Hãy mở liên kết trong email rồi kiểm tra lại.";
            }
            showFeedback(state.feedback);
        });
    }

    private void renderUser(FirebaseUser user) {
        boolean verified = user.isEmailVerified();
        boolean hasPassword = auth.hasPasswordProvider();
        binding.tvAccountEmail.setText(user.getEmail() == null ? "" : user.getEmail());
        binding.tvVerificationBadge.setText(verified ? "ĐÃ XÁC MINH EMAIL" : "CHỜ XÁC MINH EMAIL");
        int badgeBgRes = verified ? R.drawable.bg_fb_onboard_verified_pill : R.drawable.bg_fb_onboard_pending_pill;
        int badgeFgColor = verified ? COLOR_VERIFIED_FG : COLOR_PENDING_FG;
        binding.tvVerificationBadge.setBackgroundResource(badgeBgRes);
        binding.tvVerificationBadge.setTextColor(badgeFgColor);
        binding.frameVerificationIcon.setBackgroundResource(badgeBgRes);
        ImageViewCompat.setImageTintList(binding.ivVerificationIcon, ColorStateList.valueOf(badgeFgColor));
        binding.tvAccountStatusTitle.setText(verified ? "Email đã được xác minh" : "Xác minh email của bạn");
        binding.tvAccountStatusDescription.setText(verified
                ? (hasPassword ? "Bạn đã hoàn tất bước xác minh email cho tài khoản Loopi."
                : "Tài khoản đang liên kết với Google và đã xác minh email.")
                : "Mở liên kết trong email xác minh để bảo vệ tài khoản của bạn.");
        binding.btnCheckVerification.setVisibility(verified ? View.GONE : View.VISIBLE);
        binding.btnResendVerification.setVisibility(verified ? View.GONE : View.VISIBLE);
        binding.btnChangeAccountPassword.setVisibility(hasPassword ? View.VISIBLE : View.GONE);
        updateResendButton();
    }

    private void setBusy(boolean busy) {
        binding.progressAccount.setVisibility(busy ? View.VISIBLE : View.GONE);
        binding.btnCheckVerification.setEnabled(!busy);
        binding.btnChangeAccountPassword.setEnabled(!busy);
        binding.btnExploreAccountDemo.setEnabled(!busy);
        binding.btnSignOutAccount.setEnabled(!busy);
        binding.btnDeleteAccount.setEnabled(!busy);
        binding.btnCheckVerification.setText(busy && state.operation == AuthErrorMessages.Operation.RELOAD
                ? "Đang kiểm tra…" : "Tôi đã xác minh email");
        updateResendButton();
        renderProfileSummary();
    }

    private void updateResendButton() {
        binding.btnResendVerification.removeCallbacks(updateResendCountdown);
        FirebaseUser user = auth.getCurrentUser();
        boolean busy = state.request != null;
        long seconds = resendCooldown.remainingSeconds(state.uid, System.currentTimeMillis());
        boolean canSend = user != null && user.getUid().equals(state.uid) && !user.isEmailVerified();
        binding.btnResendVerification.setEnabled(canSend && !busy && seconds == 0);
        binding.btnResendVerification.setText(busy && state.operation == AuthErrorMessages.Operation.VERIFY_EMAIL
                ? "Đang gửi email…" : seconds > 0 ? "Gửi lại sau " + seconds + "s" : "Gửi lại email xác minh");
        if (started && canSend && seconds > 0) {
            binding.btnResendVerification.postDelayed(updateResendCountdown, 1000);
        }
    }

    /** Persist only successful sends, independently for each account; no credentials are stored. */
    static final class VerificationResendCooldown {
        private static final long INTERVAL_MILLIS = 60_000L;
        private final SharedPreferences preferences;

        VerificationResendCooldown(SharedPreferences preferences) {
            this.preferences = preferences;
        }

        void onSendFinished(String uid, boolean successful, long nowMillis) {
            if (successful && uid != null && !uid.isEmpty()) {
                preferences.edit().putLong("sent_at_" + uid, nowMillis).apply();
            }
        }

        long remainingSeconds(String uid, long nowMillis) {
            if (uid == null || uid.isEmpty()) return 0;
            long sentAt = preferences.getLong("sent_at_" + uid, 0L);
            // A clock correction must not leave a user locked out of resending.
            if (sentAt <= 0 || nowMillis < sentAt) return 0;
            long remaining = INTERVAL_MILLIS - (nowMillis - sentAt);
            return remaining <= 0 ? 0 : (remaining + 999) / 1000;
        }
    }

    private void showFeedback(String message) {
        binding.tvAccountFeedback.setText(message);
        binding.tvAccountFeedback.setVisibility(View.VISIBLE);
    }

    private void openLogin() {
        if (isFinishing()) return;
        binding.getRoot().setVisibility(View.INVISIBLE);
        startActivity(new Intent(this, LoginActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }
}
