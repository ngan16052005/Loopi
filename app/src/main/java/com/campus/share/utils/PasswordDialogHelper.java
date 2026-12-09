package com.campus.share.utils;

import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.campus.share.R;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.auth.AuthErrorMessages;
import com.campus.share.auth.AuthPolicy;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.auth.SavedAccountsStore;
import com.campus.share.databinding.DialogChangePasswordBinding;
import com.campus.share.ui.auth.LoginActivity;
import com.google.android.gms.tasks.Task;

public final class PasswordDialogHelper {
    private PasswordDialogHelper() {}

    public static void showChangePasswordDialog(Context context) {
        FragmentActivity activity = findActivity(context);
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        FirebaseAuthGateway auth = new FirebaseAuthGateway(activity);
        if (auth.getCurrentUser() == null) {
            LoopiDialogs.builder(activity)
                    .setTitle("Đăng nhập tài khoản Loopi")
                    .setMessage("Đăng nhập tài khoản Loopi để quản lý và đổi mật khẩu bảo mật.")
                    .setPositiveButton("Đăng nhập", (dialog, which) -> activity.startActivity(
                            new Intent(activity, LoginActivity.class)))
                    .setNegativeButton("Để sau", null).show();
            return;
        }
        if (!activity.getSupportFragmentManager().isStateSaved()
                && activity.getSupportFragmentManager().findFragmentByTag("change_account_password") == null) {
            new ChangePasswordDialog().show(activity.getSupportFragmentManager(), "change_account_password");
        }
    }

    private static FragmentActivity findActivity(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof FragmentActivity) return (FragmentActivity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    public static class ChangePasswordState extends ViewModel {
        Task<Void> request;
        String feedback;
        String pendingNewPassword;
    }

    public static class ChangePasswordDialog extends DialogFragment {
        private DialogChangePasswordBinding binding;
        private FirebaseAuthGateway auth;
        private ChangePasswordState state;
        private boolean observing;

        @NonNull
        @Override
        public Dialog onCreateDialog(Bundle savedInstanceState) {
            auth = new FirebaseAuthGateway(requireContext());
            state = new ViewModelProvider(this).get(ChangePasswordState.class);
            Dialog dialog = new Dialog(requireContext());
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            binding = DialogChangePasswordBinding.inflate(LayoutInflater.from(requireContext()));
            binding.getRoot().setClipToOutline(true);
            dialog.setContentView(binding.getRoot());
            setupPasswordToggle(binding.etOldPassword, binding.btnToggleOldPassword);
            setupPasswordToggle(binding.etNewPassword, binding.btnToggleNewPassword);
            setupPasswordToggle(binding.etConfirmNewPassword, binding.btnToggleConfirmPassword);
            clearErrorOnEdit(binding.etOldPassword);
            clearErrorOnEdit(binding.etNewPassword);
            clearErrorOnEdit(binding.etConfirmNewPassword);
            binding.etConfirmNewPassword.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId != EditorInfo.IME_ACTION_DONE) return false;
                hideSoftKeyboard(v);
                submit();
                return true;
            });
            binding.tvPasswordAccount.setText(auth.getCurrentUser() == null ? "Tài khoản Loopi"
                    : auth.getCurrentUser().getEmail());
            binding.btnCancelPasswordDialog.setOnClickListener(v -> dismiss());
            binding.btnSubmitPasswordDialog.setOnClickListener(v -> submit());
            return dialog;
        }

        @Override
        public void onStart() {
            super.onStart();
            if (getDialog() != null && getDialog().getWindow() != null) {
                getDialog().getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                int width = Math.min((int) (getResources().getDisplayMetrics().widthPixels * .92f),
                        Math.round(460 * getResources().getDisplayMetrics().density));
                getDialog().getWindow().setLayout(width, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                getDialog().getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            }
            setBusy(state.request != null);
            if (state.feedback != null) showError(state.feedback);
            observeRequest();
        }

        @Override
        public void onStop() {
            observing = false;
            super.onStop();
        }

        @Override
        public void onDestroyView() {
            binding = null;
            super.onDestroyView();
        }

        private void submit() {
            if (state.request != null || binding == null) return;
            String oldPassword = binding.etOldPassword.getText().toString();
            String newPassword = binding.etNewPassword.getText().toString();
            if (oldPassword.isEmpty()) {
                showError("Vui lòng nhập mật khẩu hiện tại");
                binding.etOldPassword.requestFocus();
                return;
            }
            if (!AuthPolicy.isNewPasswordValid(newPassword)) {
                showError("Mật khẩu mới cần ít nhất 8 ký tự");
                binding.etNewPassword.requestFocus();
                return;
            }
            if (!newPassword.equals(binding.etConfirmNewPassword.getText().toString())) {
                showError("Mật khẩu nhập lại chưa khớp");
                binding.etConfirmNewPassword.requestFocus();
                return;
            }
            hideSoftKeyboard(binding.getRoot());
            state.feedback = null;
            state.pendingNewPassword = newPassword;
            binding.tvPasswordError.setVisibility(View.GONE);
            state.request = auth.changePassword(oldPassword, newPassword);
            setBusy(true);
            observeRequest();
        }

        private void clearErrorOnEdit(EditText field) {
            field.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    if (binding != null && binding.tvPasswordError.getVisibility() == View.VISIBLE) {
                        state.feedback = null;
                        binding.tvPasswordError.setVisibility(View.GONE);
                    }
                }
                @Override public void afterTextChanged(Editable s) {}
            });
        }

        private void hideSoftKeyboard(View view) {
            if (!isAdded() || view == null) return;
            InputMethodManager imm = (InputMethodManager) requireContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }

        private void observeRequest() {
            if (observing || state.request == null || !isAdded()) return;
            observing = true;
            Task<Void> request = state.request;
            request.addOnCompleteListener(requireActivity(), task -> {
                observing = false;
                if (!isAdded() || binding == null || state.request != request) return;
                state.request = null;
                String updatedPassword = state.pendingNewPassword;
                state.pendingNewPassword = null;
                setBusy(false);
                if (task.isSuccessful()) {
                    if (updatedPassword != null && !updatedPassword.isEmpty()) {
                        SavedAccountsStore.updatePasswordIfSaved(
                                requireContext(), auth.getCurrentUser(), updatedPassword);
                    }
                    binding.etOldPassword.setText("");
                    binding.etNewPassword.setText("");
                    binding.etConfirmNewPassword.setText("");
                    Toast.makeText(requireContext(), "Đã cập nhật mật khẩu tài khoản", Toast.LENGTH_SHORT).show();
                    dismiss();
                } else {
                    state.feedback = FirebaseAuthGateway.errorMessage(task.getException(),
                            AuthErrorMessages.Operation.CHANGE_PASSWORD);
                    showError(state.feedback);
                }
            });
        }

        private void setBusy(boolean busy) {
            if (binding == null) return;
            setCancelable(!busy);
            binding.btnCancelPasswordDialog.setEnabled(!busy);
            binding.btnSubmitPasswordDialog.setEnabled(!busy);
            binding.btnSubmitPasswordDialog.setText(busy ? "Đang cập nhật…" : "Cập nhật");
            binding.etOldPassword.setEnabled(!busy);
            binding.etNewPassword.setEnabled(!busy);
            binding.etConfirmNewPassword.setEnabled(!busy);
            binding.btnToggleOldPassword.setEnabled(!busy);
            binding.btnToggleNewPassword.setEnabled(!busy);
            binding.btnToggleConfirmPassword.setEnabled(!busy);
        }

        private void showError(String message) {
            if (binding == null) return;
            binding.tvPasswordError.setText(message);
            binding.tvPasswordError.setVisibility(View.VISIBLE);
        }
    }

    private static void setupPasswordToggle(EditText field, ImageView toggle) {
        boolean[] visible = {false};
        toggle.setOnClickListener(v -> {
            visible[0] = !visible[0];
            Typeface preservedFont = field.getTypeface();
            field.setInputType(InputType.TYPE_CLASS_TEXT | (visible[0]
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            if (preservedFont != null) field.setTypeface(preservedFont);
            toggle.setImageResource(visible[0] ? R.drawable.cs_ic_eye_off : R.drawable.cs_ic_eye);
            ImageViewCompat.setImageTintList(toggle, ColorStateList.valueOf(
                    ContextCompat.getColor(toggle.getContext(),
                            visible[0] ? R.color.loopi_primary : R.color.text_muted)));
            toggle.setContentDescription(visible[0] ? "Ẩn mật khẩu" : "Hiện mật khẩu");
            field.setSelection(field.length());
        });
    }
}
