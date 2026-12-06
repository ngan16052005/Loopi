package com.campus.share.ui.auth;

import android.app.Dialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.lifecycle.MutableLiveData;

import com.campus.share.R;
import com.campus.share.auth.AuthErrorMessages;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.auth.GoogleSignInHelper;
import com.campus.share.databinding.DialogDeleteAccountBinding;
import com.campus.share.utils.UiSupport;
import com.google.android.gms.tasks.Task;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.FirebaseAuth;

/**
 * Reauthenticates the current Firebase user and permanently deletes their Loopi account.
 */
public final class DeleteAccountDialog extends DialogFragment {

    public static final String TAG = "delete_loopi_account";
    private static final String ARG_APP_NAME = "firebase_app_name";
    private static final String ARG_FALLBACK_EMAIL = "fallback_email";
    private static final String ARG_UID = "expected_uid";
    private static final String ARG_PROJECT = "expected_project";
    private static final String STATE_ATTEMPTED = "deletion_attempted";

    private DialogDeleteAccountBinding binding;
    private FirebaseAuthGateway auth;
    private DeleteAccountState state;
    private boolean observing;
    private boolean passwordVisible;
    private boolean googleOnlyMode;
    private boolean requestingGoogleReauth;
    private CancellationSignal googleSignal;

    public static class DeleteAccountState extends ViewModel {
        Task<Void> request;
        String feedback;
        boolean attempted;
        final MutableLiveData<String> phase = new MutableLiveData<>();

        @Nullable
        public Task<Void> getRequest() {
            return request;
        }

        public void setRequestForTest(@Nullable Task<Void> request) {
            this.request = request;
        }
    }

    public static void show(@NonNull FragmentActivity activity, @NonNull FirebaseApp firebaseApp) {
        if (activity.isFinishing() || activity.getSupportFragmentManager().isStateSaved()) return;
        if (activity.getSupportFragmentManager().findFragmentByTag(TAG) != null) return;
        FirebaseAuthGateway gateway = new FirebaseAuthGateway(activity, firebaseApp);
        FirebaseUser currentUser = gateway.getCurrentUser();
        if (currentUser == null) return;
        String email = currentUser.getEmail() == null ? "Tài khoản Loopi" : currentUser.getEmail();
        newInstance(firebaseApp.getName(), email, currentUser.getUid(), firebaseApp.getOptions().getProjectId())
                .show(activity.getSupportFragmentManager(), TAG);
    }

    @NonNull
    public static DeleteAccountDialog newInstance(@NonNull String firebaseAppName, @NonNull String fallbackEmail) {
        String uid = "";
        String project = "";
        try {
            FirebaseApp app = FirebaseApp.getInstance(firebaseAppName);
            FirebaseUser user = FirebaseAuth.getInstance(app).getCurrentUser();
            uid = user == null ? "" : user.getUid();
            project = app.getOptions().getProjectId();
        } catch (IllegalStateException unavailable) { /* Never fall back to a different Firebase app. */ }
        return newInstance(firebaseAppName, fallbackEmail, uid, project == null ? "" : project);
    }

    @NonNull
    private static DeleteAccountDialog newInstance(String firebaseAppName, String fallbackEmail,
                                                   String expectedUid, String expectedProject) {
        DeleteAccountDialog dialog = new DeleteAccountDialog();
        Bundle args = new Bundle();
        args.putString(ARG_APP_NAME, firebaseAppName);
        args.putString(ARG_FALLBACK_EMAIL, fallbackEmail);
        args.putString(ARG_UID, expectedUid);
        args.putString(ARG_PROJECT, expectedProject);
        dialog.setArguments(args);
        return dialog;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        auth = resolveGateway();
        googleOnlyMode = auth != null && auth.isGoogleOnlyAccount();
        state = new ViewModelProvider(this).get(DeleteAccountState.class);
        if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_ATTEMPTED)) {
            state.attempted = true;
            if (state.request == null && state.feedback == null) {
                state.feedback = googleOnlyMode
                        ? "Yêu cầu trước có thể đã xóa một phần dữ liệu. Xác thực lại Google để tiếp tục xóa; dữ liệu đã xóa không thể khôi phục."
                        : "Yêu cầu trước có thể đã xóa một phần dữ liệu. Nhập lại mật khẩu để tiếp tục xóa; dữ liệu đã xóa không thể khôi phục.";
            }
        }

        Dialog dialog = new Dialog(requireContext());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        binding = DialogDeleteAccountBinding.inflate(LayoutInflater.from(requireContext()));
        UiSupport.clipToOutline(
                binding.getRoot(), binding.btnCancelDeleteAccount, binding.btnConfirmDeleteAccount);
        dialog.setContentView(binding.getRoot());

        String fallbackEmail = getArguments() == null
                ? "Tài khoản Loopi"
                : getArguments().getString(ARG_FALLBACK_EMAIL, "Tài khoản Loopi");
        binding.tvDeleteAccountEmail.setText(fallbackEmail);
        binding.layoutDeletePasswordGroup.setVisibility(googleOnlyMode ? View.GONE : View.VISIBLE);
        binding.tvDeleteGoogleReauthHint.setVisibility(googleOnlyMode ? View.VISIBLE : View.GONE);
        if (googleOnlyMode) {
            binding.btnConfirmDeleteAccount.setText("Xác thực Google & xóa");
        }
        state.phase.observe(this, phase -> renderProgress());

        binding.btnToggleDeletePassword.setOnClickListener(v -> {
            passwordVisible = !passwordVisible;
            Typeface preservedFont = binding.etDeleteAccountPassword.getTypeface();
            binding.etDeleteAccountPassword.setInputType(InputType.TYPE_CLASS_TEXT | (passwordVisible
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            if (preservedFont != null) {
                binding.etDeleteAccountPassword.setTypeface(preservedFont);
            }
            binding.btnToggleDeletePassword.setImageResource(
                    passwordVisible ? R.drawable.cs_ic_eye_off : R.drawable.cs_ic_eye);
            ImageViewCompat.setImageTintList(binding.btnToggleDeletePassword, ColorStateList.valueOf(
                    ContextCompat.getColor(requireContext(),
                            passwordVisible ? R.color.loopi_primary : R.color.text_muted)));
            binding.btnToggleDeletePassword.setContentDescription(
                    passwordVisible ? "Ẩn mật khẩu" : "Hiện mật khẩu");
            binding.etDeleteAccountPassword.setSelection(binding.etDeleteAccountPassword.length());
        });

        binding.etDeleteAccountPassword.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (binding != null && state != null && state.request == null && !requestingGoogleReauth
                        && binding.tvDeleteAccountError.getVisibility() == View.VISIBLE) {
                    state.feedback = null;
                    binding.tvDeleteAccountError.setVisibility(View.GONE);
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        binding.etDeleteAccountPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            submit();
            return true;
        });
        binding.btnCancelDeleteAccount.setOnClickListener(v -> dismiss());
        binding.btnConfirmDeleteAccount.setOnClickListener(v -> submit());
        return dialog;
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() != null && getDialog().getWindow() != null) {
            getDialog().getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = Math.min((int) (getResources().getDisplayMetrics().widthPixels * 0.92f),
                    Math.round(460 * getResources().getDisplayMetrics().density));
            getDialog().getWindow().setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            getDialog().getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        setBusy(state.request != null || requestingGoogleReauth);
        if (state.feedback != null) {
            showError(state.feedback);
        }
        observeRequest();
    }

    @Override
    public void onStop() {
        observing = false;
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        if (googleSignal != null) {
            googleSignal.cancel();
            googleSignal = null;
        }
        requestingGoogleReauth = false;
        binding = null;
        super.onDestroyView();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean(STATE_ATTEMPTED, state != null && state.attempted);
        super.onSaveInstanceState(outState);
    }

    private FirebaseAuthGateway resolveGateway() {
        String appName = getArguments() == null ? null : getArguments().getString(ARG_APP_NAME);
        if (appName != null && !appName.isEmpty()) {
            try {
                FirebaseApp app = FirebaseApp.getInstance(appName);
                String project = getArguments().getString(ARG_PROJECT, "");
                if (project.equals(app.getOptions().getProjectId())) {
                    return new FirebaseAuthGateway(requireContext(), app);
                }
            } catch (IllegalStateException ignored) {
                return null;
            }
        }
        return null;
    }

    private void submit() {
        if (state.request != null || requestingGoogleReauth || binding == null) return;
        if (auth == null) {
            showError("Không tìm thấy đúng tài khoản ban đầu. Hãy đóng hộp thoại và mở lại từ tài khoản cần xóa.");
            binding.etDeleteAccountPassword.setText("");
            return;
        }
        if (googleOnlyMode) {
            submitWithGoogleReauth();
            return;
        }
        String currentPassword = binding.etDeleteAccountPassword.getText().toString();
        if (currentPassword.isEmpty()) {
            showError("Vui lòng nhập mật khẩu hiện tại để xác nhận.");
            binding.etDeleteAccountPassword.requestFocus();
            return;
        }
        state.feedback = null;
        state.attempted = true;
        state.phase.setValue("FREEZE");
        binding.tvDeleteAccountError.setVisibility(View.GONE);
        state.request = auth.deleteAccount(currentPassword,
                requireArguments().getString(ARG_UID, ""),
                requireArguments().getString(ARG_PROJECT, ""), state.phase::postValue);
        binding.etDeleteAccountPassword.setText("");
        setBusy(true);
        observeRequest();
    }

    private void submitWithGoogleReauth() {
        String webClientId = GoogleSignInHelper.resolveWebClientId(requireContext());
        if (webClientId.isEmpty()) {
            state.feedback = AuthErrorMessages.forCode(
                    "LOOPI_GOOGLE_NOT_CONFIGURED", AuthErrorMessages.Operation.DELETE_ACCOUNT);
            showError(state.feedback);
            return;
        }
        state.feedback = null;
        binding.tvDeleteAccountError.setVisibility(View.GONE);
        if (googleSignal != null) googleSignal.cancel();
        googleSignal = new CancellationSignal();
        requestingGoogleReauth = true;
        setBusy(true);
        GoogleSignInHelper.requestIdToken(requireActivity(), webClientId, googleSignal,
                new GoogleSignInHelper.TokenCallback() {
                    @Override
                    public void onToken(@NonNull String idToken) {
                        requestingGoogleReauth = false;
                        if (!isAdded() || binding == null || state.request != null) return;
                        state.attempted = true;
                        state.phase.setValue("FREEZE");
                        state.request = auth.deleteAccountWithGoogleIdToken(idToken,
                                requireArguments().getString(ARG_UID, ""),
                                requireArguments().getString(ARG_PROJECT, ""), state.phase::postValue);
                        setBusy(true);
                        observeRequest();
                    }

                    @Override
                    public void onCancelled() {
                        requestingGoogleReauth = false;
                        if (!isAdded() || binding == null) return;
                        setBusy(false);
                    }

                    @Override
                    public void onError(@NonNull String authErrorCode) {
                        requestingGoogleReauth = false;
                        if (!isAdded() || binding == null) return;
                        setBusy(false);
                        state.feedback = AuthErrorMessages.forCode(
                                authErrorCode, AuthErrorMessages.Operation.DELETE_ACCOUNT);
                        showError(state.feedback);
                    }
                });
    }

    private void observeRequest() {
        if (observing || state.request == null) return;
        observing = true;
        Task<Void> request = state.request;
        request.addOnCompleteListener(requireActivity(), task -> {
            observing = false;
            if (!isAdded() || binding == null || state.request != request) return;
            state.request = null;
            setBusy(false);
            if (task.isSuccessful()) {
                binding.etDeleteAccountPassword.setText("");
                FragmentActivity activity = getActivity();
                if (activity != null) {
                    Toast.makeText(activity, "Đã xóa vĩnh viễn tài khoản Loopi", Toast.LENGTH_LONG).show();
                    dismissAllowingStateLoss();
                    boolean defaultRequest = FirebaseApp.DEFAULT_APP_NAME.equals(
                            requireArguments().getString(ARG_APP_NAME));
                    if (!activity.isFinishing() && defaultRequest && auth != null
                            && auth.isSignedOutOfProject(requireArguments().getString(ARG_PROJECT, ""))) {
                        activity.startActivity(new Intent(activity, LoginActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                        activity.finish();
                    }
                }
            } else {
                state.feedback = FirebaseAuthGateway.errorMessage(
                        task.getException(), AuthErrorMessages.Operation.DELETE_ACCOUNT);
                showError(state.feedback);
            }
        });
    }

    private void setBusy(boolean busy) {
        setCancelable(!busy);
        if (binding == null) return;
        binding.btnCancelDeleteAccount.setEnabled(!busy);
        binding.btnConfirmDeleteAccount.setEnabled(!busy);
        binding.btnConfirmDeleteAccount.setText(requestingGoogleReauth
                ? getString(R.string.auth_connecting_google)
                : busy ? "Đang xóa…"
                : googleOnlyMode ? "Xác thực Google & xóa" : "Xóa vĩnh viễn");
        binding.btnCancelDeleteAccount.setText(state.attempted ? "Đóng" : "Giữ tài khoản");
        binding.etDeleteAccountPassword.setEnabled(!busy);
        binding.btnToggleDeletePassword.setEnabled(!busy);
        renderProgress();
    }

    private void renderProgress() {
        if (binding == null) return;
        boolean busy = state.request != null;
        binding.tvDeleteAccountProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        String phase = state.phase.getValue();
        String message = "Đang xác nhận và chuẩn bị xóa dữ liệu…";
        if ("WAITING_UPLOADS".equals(phase) || "LEASES".equals(phase)) {
            message = "Đang chờ tác vụ ảnh kết thúc trước khi dọn dữ liệu…";
        } else if ("CHATS".equals(phase)) {
            message = "Đang dọn dữ liệu trò chuyện của tài khoản…";
        } else if ("LISTINGS".equals(phase)) {
            message = "Đang xóa các tin đã đăng…";
        } else if ("PHOTOS".equals(phase) || "NAMESPACE".equals(phase)) {
            message = "Đang xóa ảnh của tài khoản…";
        } else if ("PROFILE".equals(phase) || "VERIFY".equals(phase) || "READY".equals(phase)) {
            message = "Đang kiểm tra dữ liệu còn lại…";
        } else if ("AUTH".equals(phase)) {
            message = "Đang hoàn tất xóa tài khoản đăng nhập…";
        }
        binding.tvDeleteAccountProgress.setText(message);
    }

    private void showError(String message) {
        if (binding == null) return;
        binding.tvDeleteAccountError.setText(message);
        binding.tvDeleteAccountError.setVisibility(View.VISIBLE);
    }
}
