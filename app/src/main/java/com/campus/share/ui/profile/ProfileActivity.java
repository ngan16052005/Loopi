package com.campus.share.ui.profile;

import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.bumptech.glide.Glide;
import com.campus.share.R;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.ProfileAvatarStore;
import com.campus.share.data.PublicProfileRepository;
import com.campus.share.data.UserProfileRepository;
import com.campus.share.databinding.ActivityProfileBinding;
import com.campus.share.model.UserProfile;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.utils.PasswordDialogHelper;
import com.campus.share.utils.VietnamLocations;
import com.google.android.gms.tasks.Task;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.FirebaseApp;
import com.google.firebase.firestore.FirebaseFirestore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** The demo profile stays local; authenticated profiles belong to their Firebase UID. */
public class ProfileActivity extends AppCompatActivity {
    private static final Pattern NON_DIGITS = Pattern.compile("[^0-9]");

    private ActivityProfileBinding binding;
    private EditText[] formFields;
    private TextInputLayout[] formContainers;
    private ActivityResultLauncher<String> pickAvatarLauncher;
    private ProfileState state;
    private UserProfileRepository repository;
    private boolean observingLoad, observingSave, applyingProfile;
    private FirebaseAuth sessionAuth;
    private FirebaseAuth.AuthStateListener authListener;
    private Snackbar feedback;
    private AlertDialog activeDialog;
    private String avatarPickerUid;

    public static class ProfileState extends ViewModel {
        String uid, authEmail = "", authName = "", avatar = "";
        UserProfile draft;
        boolean initialized, loaded, loadFailed, conflict, replaceDraftOnLoad;
        String feedback;
        Task<UserProfile> loadRequest, saveRequest;
    }

    protected FirebaseApp profileFirebaseApp() {
        return FirebaseApp.getInstance();
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MockDataRepository.init(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        binding = ActivityProfileBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        formFields = new EditText[]{
                binding.etAccountHolder, binding.etProfileEmail, binding.etPincode, binding.etAddress, binding.etCity
        };
        formContainers = new TextInputLayout[]{
                binding.inputProfileName, binding.inputProfileEmail, binding.inputProfilePhone,
                binding.inputProfileAddress, binding.inputProfileCity
        };
        state = new ViewModelProvider(this).get(ProfileState.class);
        sessionAuth = FirebaseAuth.getInstance(profileFirebaseApp());
        FirebaseUser user = sessionAuth.getCurrentUser();
        String uid = user == null ? "" : user.getUid();
        avatarPickerUid = savedInstanceState == null ? null : savedInstanceState.getString("profile_avatar_picker_uid");
        if (!state.initialized) {
            state.initialized = true;
            state.uid = uid;
            state.authEmail = user == null || user.getEmail() == null ? "" : user.getEmail();
            state.authName = user == null || user.getDisplayName() == null ? "" : user.getDisplayName();
            boolean sameSavedAccount = savedInstanceState != null
                    && uid.equals(savedInstanceState.getString("profile_uid", ""));
            if (sameSavedAccount && !uid.isEmpty() && savedInstanceState.getBoolean("cloud_profile_draft", false)) {
                state.draft = new UserProfile(savedInstanceState.getString("profile_name", ""),
                        savedInstanceState.getString("profile_email", ""), savedInstanceState.getString("profile_phone", ""),
                        savedInstanceState.getString("profile_address", ""), savedInstanceState.getString("profile_city", ""),
                        savedInstanceState.getLong("profile_revision", 0));
            }
            state.avatar = sameSavedAccount ? savedInstanceState.getString("selected_avatar", "")
                    : uid.isEmpty() ? MockDataRepository.getUserAvatarUri() : ProfileAvatarStore.get(this, profileFirebaseApp());
        }
        if (!sameSession()) { closeForSessionChange(); return; }
        showAvatar();
        if (cloud()) {
            repository = new UserProfileRepository(FirebaseFirestore.getInstance(profileFirebaseApp()));
            renderProfile(state.draft == null ? new UserProfile(state.authName, state.authEmail, "", "", "", 0) : state.draft);
            binding.tvProfileAuthEmail.setText(getString(R.string.profile_login_email, state.authEmail));
            binding.tvProfileAuthEmail.setVisibility(View.VISIBLE);
            binding.inputProfileEmail.setHint("Email liên hệ");
            binding.inputProfileEmail.setHelperText("Email liên hệ riêng tư; không thay đổi email đăng nhập.");
            binding.inputProfileAddress.setHelperText("Thông tin hồ sơ chỉ tài khoản của bạn được đọc.");
            binding.btnPickAvatarActivity.setContentDescription("Đổi ảnh đại diện trên thiết bị này");
            // Restore drafts explicitly together with their UID and revision.
            for (EditText field : fields()) field.setSaveEnabled(false);
        } else {
            binding.etProfileEmail.setText(MockDataRepository.getUserEmail());
            binding.etAccountHolder.setText(MockDataRepository.getUserName());
            binding.etPincode.setText(MockDataRepository.getUserPhone());
            binding.etAddress.setText(MockDataRepository.getUserAddress());
            binding.etCity.setText(MockDataRepository.getUserCity());
        }
        for (int i = 0; i < fields().length; i++) clearErrorOnEdit(fields()[i], containers()[i]);
        pickAvatarLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            String requestedUid = avatarPickerUid;
            avatarPickerUid = null;
            if (uri == null || !sameSession() || !Objects.equals(requestedUid, state.uid)) return;
            String localUri = copyAvatarToInternal(uri);
            if (localUri == null) {
                Toast.makeText(this, "Không thể lưu ảnh này. Vui lòng chọn lại.", Toast.LENGTH_LONG).show();
                return;
            }
            state.avatar = localUri;
            showAvatar();
            if (cloud()) {
                String fallbackName = text(binding.etAccountHolder);
                if (fallbackName.isEmpty()) fallbackName = state.authName;
                PublicProfileRepository.syncMyPublicProfile(this, state.uid, fallbackName, localUri)
                        .addOnSuccessListener(this, ignored ->
                                ProfileAvatarStore.save(this, profileFirebaseApp(), localUri));
            }
            Toast.makeText(this, cloud() ? "Đã chọn và đồng bộ ảnh đại diện mới!"
                    : "Đã chọn ảnh đại diện mới!", Toast.LENGTH_SHORT).show();
        });
        binding.etCity.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            hideSoftKeyboard(v);
            v.clearFocus();
            return true;
        });
        binding.btnBackProfile.setOnClickListener(v -> finish());
        binding.btnPickAvatarActivity.setOnClickListener(v -> {
            avatarPickerUid = state.uid;
            pickAvatarLauncher.launch("image/*");
        });
        binding.inputProfileCity.setEndIconOnClickListener(v -> {
            if (!binding.etCity.isEnabled()) return;
            hideSoftKeyboard(binding.etCity);
            VietnamLocations.showSearchableLocationDialog(
                    this,
                    "Chọn tỉnh / thành phố",
                    false,
                    text(binding.etCity),
                    picked -> {
                        binding.etCity.setText(picked);
                        binding.etCity.setSelection(picked.length());
                        clearFieldError(binding.inputProfileCity);
                    });
        });
        binding.tvChangePassword.setOnClickListener(v -> PasswordDialogHelper.showChangePasswordDialog(this));
        if (cloud() && !new FirebaseAuthGateway(this, profileFirebaseApp()).hasPasswordProvider()) {
            binding.tvChangePassword.setVisibility(View.GONE);
        }
        binding.btnSaveProfile.setOnClickListener(v -> saveProfile());
        updateAvailability();
    }

    @Override protected void onStart() {
        super.onStart();
        if (!sameSession()) { closeForSessionChange(); return; }
        authListener = auth -> { if (!sameSession()) closeForSessionChange(); };
        sessionAuth.addAuthStateListener(authListener);
        if (!cloud()) return;
        if (state.saveRequest != null) observeSave();
        else if (state.loadRequest != null) observeLoad();
        else if (!state.loaded && !state.loadFailed) loadProfile(false);
        else if (state.feedback != null) showFeedback(state.feedback);
        updateAvailability();
    }

    @Override protected void onStop() {
        if (sessionAuth != null && authListener != null) {
            sessionAuth.removeAuthStateListener(authListener);
            authListener = null;
        }
        observingLoad = false;
        observingSave = false;
        super.onStop();
    }

    private boolean cloud() { return state != null && state.uid != null && !state.uid.isEmpty(); }
    private boolean sameSession() {
        if (state == null) return false;
        FirebaseUser user = sessionAuth == null ? null : sessionAuth.getCurrentUser();
        return Objects.equals(state.uid, user == null ? "" : user.getUid());
    }
    private void closeForSessionChange() {
        applyingProfile = true;
        for (EditText field : fields()) field.setText("");
        binding.tvProfileAuthEmail.setText("");
        binding.ivProfileAvatar.setImageResource(R.drawable.ic_user_vector);
        binding.getRoot().setVisibility(View.INVISIBLE);
        applyingProfile = false;
        finish();
    }

    private void loadProfile(boolean discardDraft) {
        if (!sameSession() || state.loadRequest != null || state.saveRequest != null) return;
        state.replaceDraftOnLoad = discardDraft;
        state.loadFailed = false;
        state.feedback = null;
        if (feedback != null) feedback.dismiss();
        state.loadRequest = repository.load(state.uid);
        updateAvailability();
        observeLoad();
    }
    private void observeLoad() {
        if (observingLoad || state.loadRequest == null) return;
        observingLoad = true;
        Task<UserProfile> request = state.loadRequest;
        request.addOnCompleteListener(this, task -> {
            observingLoad = false;
            if (state.loadRequest != request || isFinishing() || isDestroyed() || binding == null) return;
            if (!sameSession()) { closeForSessionChange(); return; }
            state.loadRequest = null;
            if (task.isSuccessful()) {
                UserProfile profile = task.getResult();
                if (profile == null) profile = new UserProfile(state.authName, state.authEmail, "", "", "", 0);
                if (state.draft == null || state.replaceDraftOnLoad) {
                    state.draft = profile;
                    renderProfile(profile);
                }
                state.loaded = true;
                state.loadFailed = false;
                state.conflict = state.draft.getRevision() != profile.getRevision();
                if (state.avatar == null || state.avatar.isEmpty()) {
                    PublicProfileRepository.load(state.uid, false).addOnSuccessListener(this, pub -> {
                        if (binding != null && !isFinishing() && !isDestroyed() && pub != null && pub.hasAvatar()
                                && (state.avatar == null || state.avatar.isEmpty())) {
                            state.avatar = pub.getAvatarUrl();
                            showAvatar();
                        }
                    });
                }
                if (state.conflict) {
                    state.feedback = "Hồ sơ đã thay đổi trên thiết bị khác. Bản nháp của bạn vẫn được giữ; tải bản mới trước khi lưu.";
                    showFeedback(state.feedback);
                }
            } else {
                state.loadFailed = true;
                state.feedback = UserProfileRepository.errorMessage(task.getException());
                showFeedback(state.feedback);
            }
            updateAvailability();
        });
    }

    private void saveProfile() {
        if (!sameSession()) { closeForSessionChange(); return; }
        if (cloud()) {
            if (state.saveRequest != null || state.loadRequest != null) return;
            if (state.conflict) {
                if (activeDialog != null) activeDialog.dismiss();
                AlertDialog dialog = LoopiDialogs.builder(this).setTitle("Tải hồ sơ mới?")
                        .setMessage("Thông tin bạn đang sửa sẽ được thay bằng hồ sơ mới nhất đã lưu trên Loopi.")
                        .setNegativeButton("Giữ bản nháp", null)
                        .setPositiveButton("Tải bản mới", (d, which) -> loadProfile(true)).create();
                activeDialog = dialog;
                dialog.setOnDismissListener(ignored -> {
                    if (activeDialog == dialog) activeDialog = null;
                });
                dialog.show();
                return;
            }
            if (!state.loaded || state.loadFailed) { loadProfile(false); return; }
        }
        for (TextInputLayout container : containers()) clearFieldError(container);
        if (!validateFields()) return;
        hideSoftKeyboard(binding.getRoot());
        binding.getRoot().clearFocus();
        if (!cloud()) {
            MockDataRepository.saveUserProfile(text(binding.etAccountHolder), text(binding.etProfileEmail),
                    text(binding.etPincode), text(binding.etAddress), text(binding.etCity), state.avatar);
            Toast.makeText(this, "Đã lưu thông tin hồ sơ cá nhân!", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        rememberDraft();
        state.feedback = null;
        if (feedback != null) feedback.dismiss();
        state.saveRequest = repository.save(state.uid, state.draft);
        updateAvailability();
        observeSave();
    }
    private void observeSave() {
        if (observingSave || state.saveRequest == null) return;
        observingSave = true;
        Task<UserProfile> request = state.saveRequest;
        request.addOnCompleteListener(this, task -> {
            observingSave = false;
            if (state.saveRequest != request || isFinishing() || isDestroyed() || binding == null) return;
            if (!sameSession()) { closeForSessionChange(); return; }
            state.saveRequest = null;
            if (task.isSuccessful()) {
                state.draft = task.getResult();
                ProfileAvatarStore.save(this, profileFirebaseApp(), state.avatar);
                if (state.draft != null) {
                    PublicProfileRepository.syncMyPublicProfile(
                            this, state.uid, state.draft.getDisplayName(), state.avatar);
                }
                Toast.makeText(this, "Đã lưu hồ sơ vào tài khoản Loopi.", Toast.LENGTH_SHORT).show();
                finish();
            } else {
                state.conflict = UserProfileRepository.isConflict(task.getException());
                state.feedback = UserProfileRepository.errorMessage(task.getException());
                showFeedback(state.feedback);
                updateAvailability();
            }
        });
    }

    private boolean validateFields() {
        String name = text(binding.etAccountHolder);
        if (name.isEmpty()) return fieldError(binding.etAccountHolder, binding.inputProfileName, "Vui lòng nhập tên hiển thị");
        if (cloud() && name.length() > UserProfile.MAX_NAME_LENGTH)
            return fieldError(binding.etAccountHolder, binding.inputProfileName, "Tên hiển thị tối đa 80 ký tự");
        String rawPhone = text(binding.etPincode);
        String phone = NON_DIGITS.matcher(rawPhone).replaceAll("");
        if ((!cloud() || !rawPhone.isEmpty()) && (phone.length() < 9 || phone.length() > 11))
            return fieldError(binding.etPincode, binding.inputProfilePhone, "Số điện thoại cần từ 9 đến 11 chữ số");
        if (cloud() && rawPhone.length() > UserProfile.MAX_PHONE_LENGTH)
            return fieldError(binding.etPincode, binding.inputProfilePhone, "Số điện thoại tối đa 32 ký tự");
        String email = text(binding.etProfileEmail);
        if ((!cloud() || !email.isEmpty()) && !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches())
            return fieldError(binding.etProfileEmail, binding.inputProfileEmail, "Vui lòng nhập email hợp lệ");
        if (cloud() && email.length() > UserProfile.MAX_EMAIL_LENGTH)
            return fieldError(binding.etProfileEmail, binding.inputProfileEmail, "Email tối đa 254 ký tự");
        if (cloud() && text(binding.etAddress).length() > UserProfile.MAX_ADDRESS_LENGTH)
            return fieldError(binding.etAddress, binding.inputProfileAddress, "Địa chỉ tối đa 300 ký tự");
        if (cloud() && text(binding.etCity).length() > UserProfile.MAX_CITY_LENGTH)
            return fieldError(binding.etCity, binding.inputProfileCity, "Tỉnh / thành phố tối đa 160 ký tự");
        return true;
    }
    private boolean fieldError(EditText field, TextInputLayout container, String message) {
        container.setErrorEnabled(true);
        container.setError(message);
        field.requestFocus();
        binding.profileFormScroll.post(() -> {
            if (binding == null || isFinishing() || isDestroyed()) return;
            View scrollContent = binding.profileFormScroll.getChildAt(0);
            if (scrollContent instanceof ViewGroup) {
                Rect bounds = new Rect();
                container.getDrawingRect(bounds);
                ((ViewGroup) scrollContent).offsetDescendantRectToMyCoords(container, bounds);
                int padPx = Math.round(24 * getResources().getDisplayMetrics().density);
                binding.profileFormScroll.smoothScrollTo(0, Math.max(0, bounds.top - padPx));
            }
            InputMethodManager input = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (input != null) input.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
        });
        return false;
    }
    private void hideSoftKeyboard(View target) {
        if (target == null) return;
        InputMethodManager input = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (input != null) input.hideSoftInputFromWindow(target.getWindowToken(), 0);
    }
    private void updateAvailability() {
        if (!cloud()) return;
        boolean pending = state.loadRequest != null || state.saveRequest != null;
        boolean editable = state.loaded && !pending;
        for (EditText field : fields()) field.setEnabled(editable);
        binding.inputProfileCity.setEnabled(editable);
        binding.btnPickAvatarActivity.setEnabled(editable);
        binding.tvChangePassword.setEnabled(!pending);
        binding.btnSaveProfile.setEnabled(!pending);
        binding.btnSaveProfile.setText(state.saveRequest != null ? "Đang lưu hồ sơ…"
                : state.loadRequest != null ? "Đang tải hồ sơ…"
                : state.conflict ? "Tải hồ sơ mới" : state.loadFailed ? "Thử tải lại"
                : state.draft != null && state.draft.getRevision() == 0 ? "Tạo hồ sơ" : "Lưu thay đổi");
        binding.tvProfileStatus.setVisibility(View.VISIBLE);
        int statusColor = state.loadFailed ? R.color.loopi_form_error
                : state.conflict ? R.color.stylish_orange
                : state.loadRequest != null ? R.color.loopi_primary
                : R.color.fb_text_secondary;
        binding.tvProfileStatus.setTextColor(ContextCompat.getColor(this, statusColor));
        binding.tvProfileStatus.setText(state.loadRequest != null ? getString(R.string.profile_loading)
                : state.loadFailed ? getString(R.string.profile_load_failed, state.feedback == null ? "" : state.feedback)
                : state.conflict ? getString(R.string.profile_conflict)
                : state.loaded && state.draft != null && state.draft.getRevision() == 0 ? getString(R.string.profile_missing)
                : getString(R.string.profile_private));
    }
    private void renderProfile(UserProfile profile) {
        applyingProfile = true;
        binding.etAccountHolder.setText(profile.getDisplayName());
        binding.etProfileEmail.setText(profile.getContactEmail());
        binding.etPincode.setText(profile.getPhone());
        binding.etAddress.setText(profile.getAddress());
        binding.etCity.setText(profile.getCity());
        applyingProfile = false;
    }
    private void rememberDraft() {
        if (!cloud() || applyingProfile || state.draft == null) return;
        state.draft = new UserProfile(text(binding.etAccountHolder), text(binding.etProfileEmail),
                text(binding.etPincode), text(binding.etAddress), text(binding.etCity), state.draft.getRevision());
    }
    private void clearErrorOnEdit(EditText field, TextInputLayout container) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                clearFieldError(container);
                rememberDraft();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
    }
    private void clearFieldError(TextInputLayout container) {
        if (container.getError() != null) {
            container.setError(null);
        }
        if (container.isErrorEnabled()) {
            container.setErrorEnabled(false);
        }
    }
    private EditText[] fields() {
        return formFields;
    }
    private TextInputLayout[] containers() {
        return formContainers;
    }
    private String text(EditText field) { return field.getText().toString().trim(); }
    private void showFeedback(String message) {
        if (feedback != null) feedback.dismiss();
        Snackbar bar = Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_INDEFINITE)
                .setTextMaxLines(5);
        if (state != null && state.loadFailed) {
            bar.setAction("Thử tải lại", v -> loadProfile(false));
        } else {
            bar.setAction("Đóng", v -> {});
        }
        feedback = bar;
        feedback.show();
    }
    private void showAvatar() {
        Glide.with(this).load(state.avatar == null || state.avatar.isEmpty() ? null : state.avatar)
                .placeholder(R.drawable.ic_user_vector).error(R.drawable.ic_user_vector)
                .centerCrop().into(binding.ivProfileAvatar);
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putString("profile_avatar_picker_uid", avatarPickerUid);
        outState.putString("profile_uid", state.uid);
        outState.putString("selected_avatar", state.avatar);
        if (cloud() && state.draft != null) {
            rememberDraft();
            outState.putBoolean("cloud_profile_draft", true);
            outState.putString("profile_name", state.draft.getDisplayName());
            outState.putString("profile_email", state.draft.getContactEmail());
            outState.putString("profile_phone", state.draft.getPhone());
            outState.putString("profile_address", state.draft.getAddress());
            outState.putString("profile_city", state.draft.getCity());
            outState.putLong("profile_revision", state.draft.getRevision());
        }
        super.onSaveInstanceState(outState);
    }
    @Override protected void onRestoreInstanceState(Bundle savedInstanceState) {
        // A process restart may happen after the user changes accounts elsewhere.
        // In particular, never restore the guest's automatic EditText state into an account.
        if (Objects.equals(state.uid, savedInstanceState.getString("profile_uid", ""))) {
            super.onRestoreInstanceState(savedInstanceState);
        }
    }
    @Override protected void onDestroy() {
        if (sessionAuth != null && authListener != null) {
            sessionAuth.removeAuthStateListener(authListener);
            authListener = null;
        }
        if (activeDialog != null) {
            activeDialog.setOnDismissListener(null);
            activeDialog.dismiss();
            activeDialog = null;
        }
        if (feedback != null) {
            feedback.dismiss();
            feedback = null;
        }
        super.onDestroy();
    }
    private String copyAvatarToInternal(Uri sourceUri) {
        File outFile = null;
        try {
            outFile = new File(getFilesDir(), "avatar_" + UUID.randomUUID() + ".jpg");
            try (InputStream in = getContentResolver().openInputStream(sourceUri);
                 FileOutputStream out = new FileOutputStream(outFile)) {
                if (in == null) throw new IOException("Cannot open avatar");
                byte[] buffer = new byte[8192];
                int count;
                long total = 0;
                while ((count = in.read(buffer)) != -1) {
                    total += count;
                    if (total > 15 * 1024 * 1024) throw new IOException("Avatar exceeds size limit");
                    out.write(buffer, 0, count);
                }
            }
            return Uri.fromFile(outFile).toString();
        } catch (IOException | SecurityException error) {
            if (outFile != null) outFile.delete();
            return null;
        }
    }
}
