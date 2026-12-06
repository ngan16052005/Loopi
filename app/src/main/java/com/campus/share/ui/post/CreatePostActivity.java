package com.campus.share.ui.post;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.DigitsKeyListener;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.TouchDelegate;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.view.ViewCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.lifecycle.MutableLiveData;

import com.bumptech.glide.Glide;
import com.campus.share.R;
import com.campus.share.ui.common.LoopiBottomSheets;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.NotificationCenterStore;
import com.campus.share.data.ProfileAvatarStore;
import com.campus.share.data.PublicProfileRepository;
import com.campus.share.data.SocialCommunityRepository;
import com.campus.share.data.UserProfileRepository;
import com.campus.share.data.ListingPhotoPolicy;
import com.campus.share.data.ListingPhotoRepository;
import com.campus.share.data.CloudinaryPhotoRepository;
import com.campus.share.model.CommunityGroup;
import com.campus.share.model.ListingPhotoRef;
import com.campus.share.model.PublicProfile;
import com.campus.share.model.UserProfile;
import com.campus.share.databinding.ActivityCreatePostBinding;
import com.campus.share.model.PostItem;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.utils.ContentModerationFilter;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.NotificationHelper;
import com.campus.share.utils.VietnamLocations;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.FirebaseApp;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.storage.FirebaseStorage;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public class CreatePostActivity extends AppCompatActivity {
    public static final String EXTRA_TARGET_GROUP_ID = "TARGET_GROUP_ID";
    public static final String EXTRA_TARGET_GROUP_NAME = "TARGET_GROUP_NAME";
    public static final String EXTRA_TARGET_GROUP_REQUIRE_POST_APPROVAL = "TARGET_GROUP_REQUIRE_POST_APPROVAL";
    public static final String EXTRA_TARGET_GROUP_OWNER_UID = "TARGET_GROUP_OWNER_UID";
    public static final String EXTRA_INITIAL_POST_TYPE = "INITIAL_POST_TYPE";

    private static final Pattern NON_DIGITS = Pattern.compile("[^0-9]");
    private static final int COLOR_STATUS_CLOSED = 0xFF6A707C;
    private static final int COLOR_STATUS_EXCHANGE = 0xFF6A3EA1;
    private static final int COLOR_STATUS_LOST = 0xFFEB3030;
    private static final int COLOR_STATUS_BLUE = 0xFF2F80ED;
    private static final int COLOR_STATUS_ORANGE = 0xFFFF6B2C;
    private static final int COLOR_STATUS_GREEN = 0xFF27AE60;
    private static final int COLOR_DESC_LIMIT_DANGER = 0xFFD93025;

    private static final ExecutorService PHOTO_IMPORT_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "loopi-photo-import");
        thread.setDaemon(true);
        return thread;
    });
    private static final long MAX_IMPORT_BYTES = 20L * 1024 * 1024;
    private static final PostItem.PostType[] POST_TYPES = new PostItem.PostType[]{
            PostItem.PostType.DO_CU,
            PostItem.PostType.TRAO_DOI,
            PostItem.PostType.THAT_LAC,
            PostItem.PostType.NHAT_DUOC,
            PostItem.PostType.NHA_TRO,
            PostItem.PostType.TANG_DO
    };

    private ActivityCreatePostBinding binding;
    private Typeface brandFont;
    private Dialog activeDialog;
    private final TextWatcher descCounterWatcher = new TextWatcher() {
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) { updateDescCounter(); }
        @Override public void afterTextChanged(Editable s) {}
    };
    private boolean formInitialized = false;
    private boolean submitted = false;
    private boolean submissionInFlight;
    private SubmissionState submissionState;
    private boolean observingSubmission;
    private CharSequence submitButtonLabel;
    private final List<View> disabledDuringSubmit = new ArrayList<>();
    private PostItem.PostType selectedType = PostItem.PostType.DO_CU;
    private String selectedGroupId = "";
    private String selectedGroupName = "";
    private boolean selectedGroupRequirePostApproval = false;
    private String selectedGroupOwnerUid = "";
    private String pendingAutoModerationReason = "";
    private String userEnteredPriceDraft = "";
    private String selectedRoomStatus = "Còn phòng";
    private PostItem editingPost;
    private String editDraftPreferences;
    private final int[] sampleImages = new int[]{
            R.drawable.ic_post_wallet_id,
            R.drawable.figma_asset_17,
            R.drawable.figma_asset_08,
            R.drawable.figma_asset_24,
            R.drawable.ic_post_room_rental,
            R.drawable.ic_post_books
    };
    private int currentImageIndex = 0;
    private boolean sampleImageSelected = false;
    private final List<String> selectedImageUris = new ArrayList<>();
    private ActivityResultLauncher<String> pickImagesLauncher;
    private String formUid;
    private String createDraftPreferences;
    private FirebaseAuth.AuthStateListener formAuthListener;
    private boolean observingProfile;
    private boolean applyingProfile;
    private boolean observingPhotoImport;
    private boolean formStarted;

    public static class SubmissionState extends ViewModel {
        Task<?> request;
        PostItem post;
        boolean editing;
        Exception lastFailure;
        String ownerScope;
        boolean profileInitialized;
        boolean profileEligible;
        boolean contactNameEdited;
        boolean contactPhoneEdited;
        boolean contactLocationEdited;
        UserProfile contactProfile;
        Task<UserProfile> profileRequest;
        Task<List<String>> photoImport;
        final MutableLiveData<String> photoProgress = new MutableLiveData<>();
    }

    protected FirebaseApp postFirebaseApp() { return FirebaseApp.getInstance(); }

    /** Only the debug fixture routes photo traffic to the local Firebase emulators. */
    protected boolean useFirebasePhotoEmulator() { return false; }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        FirebaseUser formUser = FirebaseAuth.getInstance(postFirebaseApp()).getCurrentUser();
        formUid = formUser == null ? "" : formUser.getUid();
        String extraGroupDraftId = getIntent().getStringExtra(EXTRA_TARGET_GROUP_ID);
        String groupDraftSuffix = (extraGroupDraftId != null && !extraGroupDraftId.trim().isEmpty())
                ? "_grp_" + extraGroupDraftId.trim() : "";
        createDraftPreferences = draftPreferences(formUid) + groupDraftSuffix;
        if (savedInstanceState != null && !createDraftPreferences.equals(
                savedInstanceState.getString("post_owner_scope", "post_draft_v1"))) savedInstanceState = null;
        super.onCreate(savedInstanceState);
        binding = ActivityCreatePostBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        brandFont = ResourcesCompat.getFont(this, R.font.be_vietnam_pro);
        ViewCompat.setAccessibilityHeading(binding.tvCreatePostHeader, true);
        submissionState = new ViewModelProvider(this).get(SubmissionState.class);
        if (submissionState.ownerScope == null) submissionState.ownerScope = createDraftPreferences;
        if (!createDraftPreferences.equals(submissionState.ownerScope)) {
            closeForSessionChange();
            return;
        }
        MockDataRepository.init(this);
        String editPostId = getIntent().getStringExtra("EDIT_POST_ID");
        if (editPostId != null) {
            PostItem passedPost = readPostExtra(getIntent(), "EDIT_POST_ITEM");
            editingPost = passedPost != null && editPostId.equals(passedPost.getId())
                    ? passedPost : MockDataRepository.findPostById(editPostId);
            FirebaseUser currentUser = new FirebaseAuthGateway(this, postFirebaseApp()).getCurrentUser();
            boolean remoteOwner = editingPost != null && editingPost.isCloudBacked()
                    && currentUser != null
                    && currentUser.getUid().equals(editingPost.getSellerUid());
            if (editingPost == null || (editingPost.isCloudBacked()
                    ? !remoteOwner : !editingPost.isOwnedByCurrentUser())) {
                Toast.makeText(this, "Không thể chỉnh sửa tin đăng này", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            editDraftPreferences = "post_edit_draft_" + editPostId
                    + (formUid.isEmpty() ? "" : "_" + createDraftPreferences);
        }

        pickImagesLauncher = registerForActivityResult(
                new ActivityResultContracts.GetMultipleContents(),
                uris -> {
                    if (isFinishing() || !formUid.equals(currentUid())) return;
                    if (uris != null && !uris.isEmpty()) importSelectedPhotos(uris);
                }
        );

        binding.btnBackCreatePost.setOnClickListener(v -> finish());
        installTopBarTouchDelegate();
        setChipStartIcon(binding.btnClearDraft, R.drawable.ic_form_delete, 15, R.color.fb_text_primary);

        binding.chipRoomAvailable.setOnClickListener(v -> updateRoomStatusUI("Còn phòng"));
        binding.chipRoomShared.setOnClickListener(v -> updateRoomStatusUI("Tìm ở ghép"));

        binding.btnPickFromDevice.setOnClickListener(v -> choosePhotos());
        binding.btnAddPostPhotos.setOnClickListener(v -> choosePhotos());
        binding.tileComposerGallery.setOnClickListener(v -> choosePhotos());

        View.OnClickListener openTypePickerListener = v -> openPostTypePicker();
        binding.btnChoosePostType.setOnClickListener(openTypePickerListener);
        binding.tileComposerCategory.setOnClickListener(openTypePickerListener);
        binding.btnBottomCategoryPill.setOnClickListener(openTypePickerListener);

        binding.chipQuickPrice.setOnClickListener(v -> {
            if (binding.etPostPrice.isEnabled()) {
                scrollToSectionAndFocus(binding.cardComposeMeta, binding.etPostPrice, true);
            } else {
                scrollToSectionAndFocus(binding.cardComposeMeta, binding.etPostLocation, false);
            }
        });
        binding.chipQuickLocation.setOnClickListener(v -> openQuickCityPicker());
        binding.tileComposerLocation.setOnClickListener(v -> openQuickCityPicker());
        binding.chipQuickStatus.setOnClickListener(v -> {
            if (selectedType == PostItem.PostType.NHA_TRO) {
                scrollToSectionAndFocus(binding.layoutRoomStatusChoice, null, false);
            } else {
                scrollToSectionAndFocus(binding.cardComposeContact, binding.etContactPhone, true);
            }
        });
        binding.tileComposerDetails.setOnClickListener(v -> scrollToMarketplaceDetails());
        binding.btnChoosePostTarget.setOnClickListener(v -> showPostAudienceInfo());

        View.OnClickListener cycleSampleListener = v -> {
            if (!selectedImageUris.isEmpty()) return;
            selectedImageUris.clear();
            sampleImageSelected = true;
            currentImageIndex = (currentImageIndex + 1) % sampleImages.length;
            binding.ivPostPreview.setImageResource(sampleImages[currentImageIndex]);
            binding.cardPostPreview.setVisibility(View.VISIBLE);
            binding.layoutPhotoEmpty.setVisibility(View.GONE);
            binding.btnChangeSamplePhoto.setVisibility(View.GONE);
            binding.tvPhotoCountBadge.setText(
                    "Ảnh minh họa mẫu (" + (currentImageIndex + 1) + "/" + sampleImages.length + ")");
            binding.tvPhotoCountBadge.setVisibility(View.VISIBLE);
            renderPhotoThumbnails();
            updateSubmitButtonVisualState();
            updateQuickActionChips();
            saveDraft();
            Toast.makeText(this, "Đã đổi ảnh minh họa mẫu", Toast.LENGTH_SHORT).show();
        };
        binding.btnChangeSamplePhoto.setOnClickListener(cycleSampleListener);
        binding.btnSelectSamplePhoto.setOnClickListener(cycleSampleListener);
        binding.cardPickImage.setOnClickListener(v -> choosePhotos());

        binding.btnQuickPickCity.setOnClickListener(v -> openQuickCityPicker());

        binding.btnSubmitPost.setOnClickListener(v -> validateAndPreview());
        binding.btnClearDraft.setOnClickListener(v -> trackDialog(LoopiDialogs.destructive(this)
                .setTitle("Xóa bản nháp?")
                .setMessage("Nội dung và ảnh đang chọn sẽ được xóa khỏi bản nháp.")
                .setNegativeButton("Giữ lại", null)
                .setPositiveButton("Xóa bản nháp", (dialog, which) -> {
                    getSharedPreferences(createDraftPreferences, MODE_PRIVATE).edit().clear().apply();
                    selectedImageUris.clear();
                    submissionState.lastFailure = null;
                    renderPhotoProgress();
                    sampleImageSelected = false;
                    currentImageIndex = 0;
                    userEnteredPriceDraft = "";
                    updateRoomStatusUI("Còn phòng");
                    selectedType = PostItem.PostType.DO_CU;
                    updateFieldsForPostType(selectedType);
                    binding.etPostTitle.setText("");
                    binding.etPostDesc.setText("");
                    binding.etPostLocation.setText(formUid.isEmpty() ? MockDataRepository.getUserCity()
                            : submissionState.contactProfile == null ? "" : submissionState.contactProfile.getCity());
                    binding.ivPostPreview.setImageResource(sampleImages[0]);
                    binding.cardPostPreview.setVisibility(View.GONE);
                    binding.layoutPhotoEmpty.setVisibility(View.VISIBLE);
                    binding.btnChangeSamplePhoto.setVisibility(View.GONE);
                    binding.tvPhotoCountBadge.setVisibility(View.GONE);
                    renderPhotoThumbnails();
                    for (TextView error : new TextView[]{binding.tvErrorTitle, binding.tvErrorPrice,
                            binding.tvErrorDesc, binding.tvErrorLocation, binding.tvErrorPhone,
                            binding.tvErrorContactName}) {
                        error.setVisibility(View.GONE);
                    }
                    binding.etContactName.setError(null);
                    for (EditText field : new EditText[]{binding.etPostTitle, binding.etPostPrice,
                            binding.etPostDesc, binding.etPostLocation, binding.etContactName,
                            binding.etContactPhone}) field.setActivated(false);
                    binding.layoutPostLocation.setActivated(false);
                    binding.dividerPostTitle.setBackgroundColor(
                            ContextCompat.getColor(this, R.color.fb_surface_gray));
                    updateDescCounter();
                    updateSubmitButtonVisualState();
                    updateQuickActionChips();
                    Toast.makeText(this, "Đã xóa bản nháp", Toast.LENGTH_SHORT).show();
                }).show()));
        restoreDraft();
        if (editingPost != null) {
            initializeEditMode();
            setSelectedGroupTarget(editingPost.getGroupId(), editingPost.getGroupName());
        } else {
            String extraGrpId = getIntent().getStringExtra(EXTRA_TARGET_GROUP_ID);
            String extraGrpName = getIntent().getStringExtra(EXTRA_TARGET_GROUP_NAME);
            if (extraGrpId != null && !extraGrpId.trim().isEmpty()) {
                selectedGroupRequirePostApproval = getIntent()
                        .getBooleanExtra(EXTRA_TARGET_GROUP_REQUIRE_POST_APPROVAL, false);
                String ownerUidExtra = getIntent().getStringExtra(EXTRA_TARGET_GROUP_OWNER_UID);
                selectedGroupOwnerUid = ownerUidExtra == null ? "" : ownerUidExtra.trim();
                setSelectedGroupTarget(extraGrpId, extraGrpName);
            } else {
                setSelectedGroupTarget("", "");
            }
            String initialTypeRaw = getIntent().getStringExtra(EXTRA_INITIAL_POST_TYPE);
            if (initialTypeRaw != null) {
                try {
                    PostItem.PostType initialType = PostItem.PostType.valueOf(initialTypeRaw);
                    for (PostItem.PostType candidate : POST_TYPES) {
                        if (candidate == initialType) {
                            selectedType = initialType;
                            updateFieldsForPostType(selectedType);
                            break;
                        }
                    }
                } catch (IllegalArgumentException ignored) {}
            }
        }
        clearErrorOnEdit(binding.etPostTitle, binding.tvErrorTitle);
        clearErrorOnEdit(binding.etPostPrice, binding.tvErrorPrice);
        clearErrorOnEdit(binding.etPostDesc, binding.tvErrorDesc);
        clearErrorOnEdit(binding.etPostLocation, binding.tvErrorLocation);
        clearErrorOnEdit(binding.etContactName, binding.tvErrorContactName);
        clearErrorOnEdit(binding.etContactPhone, binding.tvErrorPhone);
        binding.etPostDesc.addTextChangedListener(descCounterWatcher);
        updateDescCounter();
        updateSubmitButtonVisualState();
        updateQuickActionChips();
        renderComposerAuthor();
        binding.etContactPhone.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            hideSoftKeyboard(view);
            view.clearFocus();
            return true;
        });
        formInitialized = true;
        renderPhotoThumbnails();
        submissionState.photoProgress.observe(this, progress -> {
            if (binding == null || !formUid.equals(currentUid())) return;
            binding.tvPostUploadStatus.setText(progress == null ? "" : progress);
            renderPhotoProgress();
        });
        if (!submissionState.profileInitialized) {
            submissionState.profileInitialized = true;
            submissionState.profileEligible = !formUid.isEmpty() && editingPost == null
                    && !getSharedPreferences(createDraftPreferences, MODE_PRIVATE).contains("title");
            if (submissionState.profileEligible) {
                submissionState.profileRequest = new UserProfileRepository(
                        FirebaseFirestore.getInstance(postFirebaseApp())).load(formUid);
            }
        }
        if (submissionState.profileEligible) watchContactEdits();
    }

    private String currentUid() {
        FirebaseUser user = FirebaseAuth.getInstance(postFirebaseApp()).getCurrentUser();
        return user == null ? "" : user.getUid();
    }

    private String draftPreferences(String uid) {
        if (uid.isEmpty()) return "post_draft_v1";
        String identity = postFirebaseApp().getOptions().getProjectId() + ":" + uid;
        return "post_draft_v1_" + Base64.encodeToString(
                identity.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP | Base64.URL_SAFE);
    }

    private void closeForSessionChange() {
        if (binding != null) binding.getRoot().setVisibility(View.INVISIBLE);
        Toast.makeText(this, "Tài khoản đã thay đổi. Vui lòng mở lại trang đăng tin.", Toast.LENGTH_LONG).show();
        finish();
    }

    private void observeContactProfile() {
        if (observingProfile || submissionState.profileRequest == null) return;
        observingProfile = true;
        Task<UserProfile> request = submissionState.profileRequest;
        request.addOnCompleteListener(this, task -> {
            observingProfile = false;
            if (submissionState.profileRequest != request || isFinishing() || isDestroyed() || binding == null) return;
            if (!formUid.equals(currentUid())) { closeForSessionChange(); return; }
            submissionState.profileRequest = null;
            if (!task.isSuccessful()) {
                Toast.makeText(this, "Chưa tải được hồ sơ. Bạn có thể nhập thông tin liên hệ cho tin này.", Toast.LENGTH_LONG).show();
                return;
            }
            UserProfile profile = task.getResult();
            submissionState.contactProfile = profile;
            if (profile == null) return;
            applyingProfile = true;
            if (!submissionState.contactNameEdited) binding.etContactName.setText(profile.getDisplayName());
            if (!submissionState.contactPhoneEdited) binding.etContactPhone.setText(profile.getPhone());
            if (!submissionState.contactLocationEdited) binding.etPostLocation.setText(profile.getCity());
            applyingProfile = false;
            renderComposerAuthor();
        });
    }

    private void watchContactEdits() {
        for (EditText field : new EditText[]{binding.etContactName, binding.etContactPhone, binding.etPostLocation}) {
            field.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    if (applyingProfile) return;
                    if (field == binding.etContactName) submissionState.contactNameEdited = true;
                    if (field == binding.etContactPhone) submissionState.contactPhoneEdited = true;
                    if (field == binding.etPostLocation) submissionState.contactLocationEdited = true;
                }
                @Override public void afterTextChanged(Editable s) {}
            });
        }
    }

    private void initializeEditMode() {
        binding.tvCreatePostHeader.setText("Chỉnh sửa tin");
        binding.btnSubmitPost.setText("Tiếp");
        binding.btnClearDraft.setVisibility(View.GONE);
        selectedType = editingPost.getPostType();
        binding.etPostTitle.setText(editingPost.getTitle());
        binding.etPostPrice.setText(editingPost.getPrice());
        binding.etPostDesc.setText(editingPost.getDescription());
        binding.etPostLocation.setText(editingPost.getLocation());
        binding.etContactName.setText(editingPost.getContactName());
        binding.etContactPhone.setText(editingPost.getContactPhone());
        selectedImageUris.clear();
        selectedImageUris.addAll(editingPost.getImageUris());
        sampleImageSelected = selectedImageUris.isEmpty() && isSampleImage(editingPost.getImageResId());
        currentImageIndex = sampleImageIndex(editingPost.getImageResId());

        SharedPreferences draft = getSharedPreferences(editDraftPreferences, MODE_PRIVATE);
        String initialPrice = editingPost.getPrice();
        String fallbackRoomStatus = "Tìm ở ghép".equals(editingPost.getStatusTag())
                ? "Tìm ở ghép" : "Còn phòng";
        String initialRoomStatus = fallbackRoomStatus;
        if (draft.contains("title")) {
            try {
                selectedType = PostItem.PostType.valueOf(draft.getString("type", selectedType.name()));
            } catch (IllegalArgumentException ignored) {
                selectedType = editingPost.getPostType();
            }
            initialPrice = draft.getString("price", editingPost.getPrice());
            initialRoomStatus = draft.getString("room_status", fallbackRoomStatus);
            binding.etPostTitle.setText(draft.getString("title", editingPost.getTitle()));
            binding.etPostPrice.setText(initialPrice);
            binding.etPostDesc.setText(draft.getString("description", editingPost.getDescription()));
            binding.etPostLocation.setText(draft.getString("location", editingPost.getLocation()));
            binding.etContactName.setText(draft.getString("name", editingPost.getContactName()));
            binding.etContactPhone.setText(draft.getString("phone", editingPost.getContactPhone()));
            currentImageIndex = Math.floorMod(draft.getInt("sample", currentImageIndex), sampleImages.length);
            sampleImageSelected = draft.getBoolean("sampleSelected", sampleImageSelected);
            selectedImageUris.clear();
            readDraftImages(draft);
        }

        if (draft.contains("user_price_draft")) {
            userEnteredPriceDraft = draft.getString("user_price_draft", "");
        } else {
            userEnteredPriceDraft = isPreservablePrice(initialPrice) ? initialPrice.trim() : "";
        }
        updateRoomStatusUI(initialRoomStatus);
        boolean canSwitchCategory = !editingPost.isCloudBacked();
        float catAlpha = canSwitchCategory ? 1f : 0.5f;
        binding.btnChoosePostType.setEnabled(canSwitchCategory);
        binding.btnChoosePostType.setAlpha(catAlpha);
        binding.tileComposerCategory.setEnabled(canSwitchCategory);
        binding.tileComposerCategory.setAlpha(catAlpha);
        binding.btnBottomCategoryPill.setEnabled(canSwitchCategory);
        binding.btnBottomCategoryPill.setAlpha(catAlpha);

        updateFieldsForPostType(selectedType);
        if (binding.etPostPrice.isEnabled()) {
            binding.etPostPrice.setText(selectedType == PostItem.PostType.THAT_LAC
                    && !isPreservablePrice(initialPrice) ? "" : initialPrice);
        }
        showEditingPhoto();
    }

    private int sampleImageIndex(int imageResId) {
        for (int i = 0; i < sampleImages.length; i++) {
            if (sampleImages[i] == imageResId) return i;
        }
        return 0;
    }

    private boolean isSampleImage(int imageResId) {
        for (int sampleImage : sampleImages) if (sampleImage == imageResId) return true;
        return false;
    }

    private void showEditingPhoto() {
        binding.layoutPhotoEmpty.setVisibility(View.GONE);
        binding.cardPostPreview.setVisibility(View.VISIBLE);
        binding.btnChangeSamplePhoto.setVisibility(View.GONE);
        if (!selectedImageUris.isEmpty()) {
            Glide.with(this).load(Uri.parse(selectedImageUris.get(0)))
                    .placeholder(editingPost.getImageResId()).error(editingPost.getImageResId())
                    .centerCrop().into(binding.ivPostPreview);
            binding.tvPhotoCountBadge.setText("Đã chọn " + selectedImageUris.size() + " ảnh");
        } else {
            binding.ivPostPreview.setImageResource(sampleImageSelected
                    ? sampleImages[currentImageIndex] : editingPost.getImageResId());
            binding.tvPhotoCountBadge.setText(sampleImageSelected
                    ? "Ảnh minh họa mẫu (" + (currentImageIndex + 1) + "/" + sampleImages.length + ")"
                    : "Ảnh bài đăng");
        }
        binding.tvPhotoCountBadge.setVisibility(View.VISIBLE);
        renderPhotoThumbnails();
        updateSubmitButtonVisualState();
        updateQuickActionChips();
    }

    private void choosePhotos() {
        if (submissionInFlight || submissionState.photoImport != null) return;
        if (selectedImageUris.size() >= ListingPhotoPolicy.MAX_PHOTOS) {
            Toast.makeText(this, R.string.post_photos_limit, Toast.LENGTH_LONG).show();
            return;
        }
        pickImagesLauncher.launch("image/*");
    }

    private void importSelectedPhotos(List<Uri> uris) {
        if (submissionState.photoImport != null || submissionInFlight) return;
        int room = ListingPhotoPolicy.MAX_PHOTOS - selectedImageUris.size();
        if (room <= 0) return;
        List<Uri> selected = new ArrayList<>(uris.subList(0, Math.min(room, uris.size())));
        Context appContext = getApplicationContext();
        submissionState.lastFailure = null;
        submissionState.photoProgress.setValue(getString(R.string.post_photos_importing));
        submissionState.photoImport = Tasks.call(PHOTO_IMPORT_EXECUTOR,
                () -> copySelectedPhotos(appContext, selected));
        setSubmissionInFlight(true);
        observePhotoImport();
    }

    private void observePhotoImport() {
        if (observingPhotoImport || submissionState.photoImport == null) return;
        observingPhotoImport = true;
        Task<List<String>> request = submissionState.photoImport;
        request.addOnCompleteListener(this, task -> {
            observingPhotoImport = false;
            if (submissionState.photoImport != request || isFinishing() || isDestroyed() || binding == null) return;
            if (!formUid.equals(currentUid())) { closeForSessionChange(); return; }
            submissionState.photoImport = null;
            setSubmissionInFlight(submissionState.request != null);
            if (!task.isSuccessful()) {
                submissionState.lastFailure = task.getException();
                submissionState.photoProgress.setValue(getString(R.string.post_photos_import_failed));
                renderPhotoProgress();
                Toast.makeText(this, R.string.post_photos_import_failed, Toast.LENGTH_LONG).show();
                return;
            }
            int room = ListingPhotoPolicy.MAX_PHOTOS - selectedImageUris.size();
            selectedImageUris.addAll(task.getResult().subList(0, Math.min(room, task.getResult().size())));
            sampleImageSelected = false;
            submissionState.photoProgress.setValue("");
            renderSelectedPhotos();
            saveDraft();
        });
    }

    private static List<String> copySelectedPhotos(Context appContext, List<Uri> sources)
            throws IOException {
        List<String> result = new ArrayList<>();
        List<File> copiedFiles = new ArrayList<>();
        try {
            for (Uri source : sources) {
                if (!"content".equals(source.getScheme())) throw new IOException("Invalid picker URI.");
                File target = new File(appContext.getFilesDir(), "post_img_" + UUID.randomUUID() + ".img");
                copiedFiles.add(target);
                try (InputStream in = appContext.getContentResolver().openInputStream(source);
                     FileOutputStream out = new FileOutputStream(target)) {
                    if (in == null) throw new IOException("Image provider returned no data.");
                    byte[] buffer = new byte[8192];
                    long size = 0;
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        size += count;
                        if (size > MAX_IMPORT_BYTES) throw new IOException("Image is too large.");
                        out.write(buffer, 0, count);
                    }
                    if (size == 0) throw new IOException("Image is empty.");
                }
                result.add(Uri.fromFile(target).toString());
            }
            return result;
        } catch (IOException | RuntimeException failure) {
            for (File copied : copiedFiles) {
                if (copied.exists() && !copied.delete()) Log.w("CreatePostActivity", "Could not remove an incomplete imported image.");
            }
            throw failure;
        }
    }

    private void renderSelectedPhotos() {
        boolean hasPhotos = !selectedImageUris.isEmpty();
        binding.cardPostPreview.setVisibility(hasPhotos || sampleImageSelected ? View.VISIBLE : View.GONE);
        binding.layoutPhotoEmpty.setVisibility(hasPhotos || sampleImageSelected ? View.GONE : View.VISIBLE);
        binding.tvPhotoCountBadge.setVisibility(hasPhotos || sampleImageSelected ? View.VISIBLE : View.GONE);
        binding.btnChangeSamplePhoto.setVisibility(View.GONE);
        if (hasPhotos) {
            Glide.with(this).load(Uri.parse(selectedImageUris.get(0)))
                    .placeholder(R.drawable.ic_cat_secondhand).error(R.drawable.ic_cat_secondhand)
                    .centerCrop().into(binding.ivPostPreview);
            binding.tvPhotoCountBadge.setText(getString(R.string.post_photos_count, selectedImageUris.size()));
        } else if (sampleImageSelected) {
            binding.ivPostPreview.setImageResource(sampleImages[currentImageIndex]);
            binding.tvPhotoCountBadge.setText(getString(R.string.post_photo_sample_count,
                    currentImageIndex + 1, sampleImages.length));
        }
        renderPhotoThumbnails();
        updateSubmitButtonVisualState();
        updateQuickActionChips();
    }

    private void renderPhotoThumbnails() {
        binding.layoutPostPhotoThumbnails.removeAllViews();
        binding.scrollPostPhotoThumbnails.setVisibility(selectedImageUris.isEmpty() ? View.GONE : View.VISIBLE);
        binding.btnAddPostPhotos.setVisibility(selectedImageUris.isEmpty() ? View.GONE : View.VISIBLE);
        binding.btnAddPostPhotos.setText(selectedImageUris.size() >= ListingPhotoPolicy.MAX_PHOTOS
                ? R.string.post_photos_manage : R.string.post_photos_add);
        binding.tvPostPhotosHint.setVisibility(selectedImageUris.isEmpty() ? View.GONE : View.VISIBLE);
        int labelColor = ContextCompat.getColor(this, R.color.loopi_forest);
        ShapeAppearanceModel thumbShape = ShapeAppearanceModel.builder()
                .setAllCornerSizes(dp(10)).build();
        for (int index = 0; index < selectedImageUris.size(); index++) {
            final int position = index;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams itemParams = new LinearLayout.LayoutParams(dp(88),
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            itemParams.setMarginEnd(dp(8));
            item.setLayoutParams(itemParams);
            item.setPadding(dp(4), dp(4), dp(4), 0);
            item.setBackgroundResource(index == 0 ? R.drawable.bg_loopi_photo_cover : R.drawable.bg_loopi_form_panel);
            item.setClickable(true);
            item.setFocusable(true);
            item.setContentDescription(getString(index == 0 ? R.string.post_photo_cover_description
                    : R.string.post_photo_description, index + 1));
            ShapeableImageView photo = new ShapeableImageView(this);
            photo.setLayoutParams(new LinearLayout.LayoutParams(dp(80), dp(68)));
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo.setShapeAppearanceModel(thumbShape);
            photo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            Glide.with(this).load(Uri.parse(selectedImageUris.get(index)))
                    .placeholder(R.drawable.ic_cat_secondhand).error(R.drawable.ic_cat_secondhand)
                    .centerCrop().into(photo);
            item.addView(photo);
            String labelText = index == 0 ? getString(R.string.post_photo_cover)
                    : getString(R.string.post_photo_number, index + 1);
            TextView label = previewText(labelText, 11, index == 0, labelColor);
            label.setGravity(Gravity.CENTER);
            label.setMinHeight(dp(32));
            item.addView(label);
            item.setOnClickListener(v -> showPhotoActions(position));
            binding.layoutPostPhotoThumbnails.addView(item);
        }
    }

    private void showPhotoActions(int position) {
        if (submissionInFlight || isFinishing() || isDestroyed() || position >= selectedImageUris.size()) return;
        List<LoopiBottomSheets.ActionItem> sheetActions = new ArrayList<>();
        if (position != 0) {
            sheetActions.add(LoopiBottomSheets.ActionItem.standard(
                    getString(R.string.post_photo_make_cover),
                    "Hiển thị làm ảnh đại diện đầu tiên của bài đăng",
                    R.drawable.ic_form_move_up,
                    () -> applyPhotoAction(position, 0)));
        }
        if (position > 0) {
            sheetActions.add(LoopiBottomSheets.ActionItem.standard(
                    getString(R.string.post_photo_move_left),
                    null,
                    R.drawable.ic_chevron_left,
                    () -> applyPhotoAction(position, 1)));
        }
        if (position < selectedImageUris.size() - 1) {
            sheetActions.add(LoopiBottomSheets.ActionItem.standard(
                    getString(R.string.post_photo_move_right),
                    null,
                    R.drawable.ic_chevron_right,
                    () -> applyPhotoAction(position, 2)));
        }
        sheetActions.add(LoopiBottomSheets.ActionItem.danger(
                getString(R.string.post_photo_remove),
                "Gỡ ảnh này khỏi bài đăng",
                R.drawable.ic_form_delete,
                () -> applyPhotoAction(position, 3)));
        trackDialog(LoopiBottomSheets.showActions(
                this,
                getString(R.string.post_photo_number, position + 1),
                null,
                sheetActions,
                getString(R.string.post_photo_actions_close)));
    }

    private void applyPhotoAction(int position, int actionCode) {
        if (submissionInFlight || position >= selectedImageUris.size()) return;
        String uri = selectedImageUris.remove(position);
        switch (actionCode) {
            case 0: selectedImageUris.add(0, uri); break;
            case 1: selectedImageUris.add(position - 1, uri); break;
            case 2: selectedImageUris.add(position + 1, uri); break;
            default: break;
        }
        sampleImageSelected = false;
        renderSelectedPhotos();
        saveDraft();
    }

    private void renderPhotoProgress() {
        boolean busy = submissionState.request != null || submissionState.photoImport != null;
        binding.layoutPostUploadProgress.setVisibility(busy || submissionState.lastFailure != null
                ? View.VISIBLE : View.GONE);
        binding.progressPostUpload.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    private void clearErrorOnEdit(EditText field, TextView error) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                error.setVisibility(View.GONE);
                field.setActivated(false);
                if (field == binding.etPostLocation) binding.layoutPostLocation.setActivated(false);
                if (field == binding.etPostTitle) {
                    binding.dividerPostTitle.setBackgroundColor(
                            ContextCompat.getColor(CreatePostActivity.this, R.color.fb_surface_gray));
                }
                if (field == binding.etPostTitle || field == binding.etPostDesc) {
                    updateSubmitButtonVisualState();
                }
                if (field == binding.etPostPrice || field == binding.etPostLocation) {
                    updateQuickActionChips();
                }
                if (field == binding.etContactName && !applyingProfile) {
                    renderComposerAuthor();
                }
            }
            @Override public void afterTextChanged(Editable text) {}
        });
    }

    private void restoreDraft() {
        SharedPreferences draft = getSharedPreferences(createDraftPreferences, MODE_PRIVATE);
        binding.etContactName.setText(formUid.isEmpty() ? MockDataRepository.getUserName() : "");
        binding.etContactPhone.setText(formUid.isEmpty() ? MockDataRepository.getUserPhone() : "");
        binding.etPostLocation.setText(formUid.isEmpty() ? MockDataRepository.getUserCity() : "");
        try {
            selectedType = PostItem.PostType.valueOf(draft.getString("type", "DO_CU"));
        } catch (IllegalArgumentException ignored) {
            selectedType = PostItem.PostType.DO_CU;
        }
        String savedPrice = draft.getString("price", "");
        if (draft.contains("user_price_draft")) {
            userEnteredPriceDraft = draft.getString("user_price_draft", "");
        } else {
            userEnteredPriceDraft = isPreservablePrice(savedPrice) ? savedPrice.trim() : "";
        }
        updateRoomStatusUI(draft.getString("room_status", "Còn phòng"));
        updateFieldsForPostType(selectedType);
        if (!draft.contains("title")) return;
        binding.etPostTitle.setText(draft.getString("title", ""));
        if (binding.etPostPrice.isEnabled()) {
            binding.etPostPrice.setText(selectedType == PostItem.PostType.THAT_LAC
                    && !isPreservablePrice(savedPrice) ? "" : savedPrice);
        }
        binding.etPostDesc.setText(draft.getString("description", ""));
        binding.etPostLocation.setText(draft.getString("location", ""));
        binding.etContactName.setText(draft.getString("name", ""));
        binding.etContactPhone.setText(draft.getString("phone", ""));
        currentImageIndex = Math.floorMod(draft.getInt("sample", 0), sampleImages.length);
        readDraftImages(draft);
        if (selectedImageUris.isEmpty()) {
            sampleImageSelected = draft.getBoolean("sampleSelected", false);
            if (sampleImageSelected) {
                binding.ivPostPreview.setImageResource(sampleImages[currentImageIndex]);
                binding.cardPostPreview.setVisibility(View.VISIBLE);
                binding.layoutPhotoEmpty.setVisibility(View.GONE);
                binding.btnChangeSamplePhoto.setVisibility(View.GONE);
                binding.tvPhotoCountBadge.setText("Ảnh minh họa mẫu (" + (currentImageIndex + 1)
                        + "/" + sampleImages.length + ")");
                binding.tvPhotoCountBadge.setVisibility(View.VISIBLE);
            }
        } else {
            Glide.with(this).load(Uri.parse(selectedImageUris.get(0)))
                    .error(sampleImages[currentImageIndex]).centerCrop().into(binding.ivPostPreview);
            sampleImageSelected = false;
            binding.cardPostPreview.setVisibility(View.VISIBLE);
            binding.layoutPhotoEmpty.setVisibility(View.GONE);
            binding.btnChangeSamplePhoto.setVisibility(View.GONE);
            binding.tvPhotoCountBadge.setText("Đã chọn " + selectedImageUris.size() + " ảnh");
            binding.tvPhotoCountBadge.setVisibility(View.VISIBLE);
        }
        updateSubmitButtonVisualState();
        updateQuickActionChips();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (isFinishing()) return;
        formStarted = true;
        if (!formUid.equals(currentUid())) {
            closeForSessionChange();
            return;
        }
        formAuthListener = auth -> {
            if (formStarted && !isFinishing() && formInitialized && !formUid.equals(currentUid())) {
                closeForSessionChange();
            }
        };
        FirebaseAuth.getInstance(postFirebaseApp()).addAuthStateListener(formAuthListener);
        if (formInitialized) observeContactProfile();
        if (formInitialized && submissionState.request != null) {
            setSubmissionInFlight(true);
            observeSubmission();
        }
        if (formInitialized && submissionState.photoImport != null) {
            setSubmissionInFlight(true);
            observePhotoImport();
        }
    }

    @Override
    protected void onStop() {
        formStarted = false;
        if (formAuthListener != null) FirebaseAuth.getInstance(postFirebaseApp()).removeAuthStateListener(formAuthListener);
        formAuthListener = null;
        observingSubmission = false;
        observingProfile = false;
        observingPhotoImport = false;
        super.onStop();
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveDraft();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        captureUserEnteredPriceDraft();
        state.putString("post_owner_scope", createDraftPreferences);
        state.putString("user_price_draft", userEnteredPriceDraft);
        state.putString("room_status", selectedRoomStatus);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onRestoreInstanceState(Bundle state) {
        // Android receives the original bundle again here, even if onCreate discarded it.
        if (isFinishing() || !formUid.equals(currentUid()) || !createDraftPreferences.equals(
                state.getString("post_owner_scope", "post_draft_v1"))) return;
        applyingProfile = true;
        try {
            super.onRestoreInstanceState(state);
        } finally {
            applyingProfile = false;
        }
        userEnteredPriceDraft = state.getString("user_price_draft", userEnteredPriceDraft);
        updateRoomStatusUI(state.getString("room_status", selectedRoomStatus));
    }

    private void saveDraft() {
        if (submitted || binding == null || !formInitialized) return;
        captureUserEnteredPriceDraft();
        String preferences = editingPost == null ? createDraftPreferences : editDraftPreferences;
        getSharedPreferences(preferences, MODE_PRIVATE).edit()
                .putString("type", selectedType.name())
                .putString("title", binding.etPostTitle.getText().toString())
                .putString("price", binding.etPostPrice.getText().toString())
                .putString("user_price_draft", userEnteredPriceDraft)
                .putString("room_status", selectedRoomStatus)
                .putString("description", binding.etPostDesc.getText().toString())
                .putString("location", binding.etPostLocation.getText().toString())
                .putString("name", binding.etContactName.getText().toString())
                .putString("phone", binding.etContactPhone.getText().toString())
                .putInt("sample", currentImageIndex)
                .putBoolean("sampleSelected", sampleImageSelected)
                .putString("images", new JSONArray(selectedImageUris).toString())
                .apply();
    }

    private void readDraftImages(@NonNull SharedPreferences draft) {
        try {
            JSONArray images = new JSONArray(draft.getString("images", "[]"));
            for (int i = 0; i < Math.min(5, images.length()); i++) {
                selectedImageUris.add(images.getString(i));
            }
        } catch (JSONException ignored) {}
    }

    private boolean isPreservablePrice(String raw) {
        if (raw == null) return false;
        String price = raw.trim();
        return !price.isEmpty() && !"Miễn phí (0đ)".equals(price) && !"Xin cảm ơn và hậu tạ".equals(price);
    }

    private void captureUserEnteredPriceDraft() {
        if (binding != null && binding.etPostPrice.isEnabled()) {
            String entered = binding.etPostPrice.getText().toString().trim();
            if (isPreservablePrice(entered)) userEnteredPriceDraft = entered;
        }
    }

    private void updateRoomStatusUI(String roomStatus) {
        selectedRoomStatus = "Tìm ở ghép".equals(roomStatus) ? "Tìm ở ghép" : "Còn phòng";
        if (binding == null) return;
        boolean available = "Còn phòng".equals(selectedRoomStatus);
        binding.chipRoomAvailable.setSelected(available);
        binding.chipRoomAvailable.setBackgroundResource(
                available ? R.drawable.bg_fb_flow_room_pill_active : R.drawable.bg_fb_flow_room_pill_inactive);
        binding.chipRoomAvailable.setTextColor(
                ContextCompat.getColor(this, available ? R.color.white : R.color.fb_text_primary));
        binding.chipRoomAvailable.setTypeface(brandFont, available ? Typeface.BOLD : Typeface.NORMAL);
        binding.chipRoomShared.setSelected(!available);
        binding.chipRoomShared.setBackgroundResource(
                !available ? R.drawable.bg_fb_flow_room_pill_active : R.drawable.bg_fb_flow_room_pill_inactive);
        binding.chipRoomShared.setTextColor(
                ContextCompat.getColor(this, !available ? R.color.white : R.color.fb_text_primary));
        binding.chipRoomShared.setTypeface(brandFont, !available ? Typeface.BOLD : Typeface.NORMAL);
        updateQuickActionChips();
    }

    private void updateFieldsForPostType(PostItem.PostType type) {
        binding.tvErrorPrice.setVisibility(View.GONE);
        binding.etPostPrice.setActivated(false);
        binding.tvPhotoSectionHint.setText(R.string.post_photo_format_limit);
        binding.layoutRoomStatusChoice.setVisibility(
                type == PostItem.PostType.NHA_TRO ? View.VISIBLE : View.GONE);
        if (type == PostItem.PostType.DO_CU || type == PostItem.PostType.NHA_TRO) {
            binding.etPostPrice.setInputType(InputType.TYPE_CLASS_NUMBER);
            binding.etPostPrice.setKeyListener(DigitsKeyListener.getInstance("0123456789."));
        } else {
            binding.etPostPrice.setInputType(
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        }
        boolean freeFixedPrice = type == PostItem.PostType.NHAT_DUOC || type == PostItem.PostType.TANG_DO;
        binding.etPostPrice.setTextColor(ContextCompat.getColor(this,
                freeFixedPrice ? R.color.loopi_primary : R.color.fb_text_primary));
        binding.btnChoosePostType.setText(getTypeLabel(type));
        binding.etPostDesc.setHint("Bạn đang nghĩ gì?");
        switch (type) {
            case TRAO_DOI:
                binding.tvEmptyPhotoTitle.setText("Thêm ảnh món muốn trao đổi");
                binding.tvLocationLabel.setText("Khu vực giao lưu *");
                binding.tvPriceLabel.setText("Món muốn đổi lấy (hoặc để trống)");
                binding.etPostPrice.setEnabled(true);
                binding.etPostPrice.setText(userEnteredPriceDraft);
                binding.etPostPrice.setHint("Ví dụ: Đổi kệ sách / Nhận trao đổi");
                binding.etPostTitle.setHint("Ví dụ: Dư bàn gỗ muốn đổi kệ sách hoặc đèn học");
                break;
            case DO_CU:
                binding.tvEmptyPhotoTitle.setText("Thêm ảnh món đồ");
                binding.tvLocationLabel.setText("Khu vực giao dịch *");
                binding.tvPriceLabel.setText("Giá bán thanh lý (VNĐ) *");
                binding.etPostPrice.setEnabled(true);
                binding.etPostPrice.setText(userEnteredPriceDraft);
                binding.etPostPrice.setHint("Ví dụ: 1.200.000 đ");
                binding.etPostTitle.setHint("Ví dụ: Tủ lạnh Aqua 90L");
                break;
            case THAT_LAC:
                binding.tvEmptyPhotoTitle.setText("Thêm ảnh minh họa");
                binding.tvLocationLabel.setText("Khu vực thất lạc *");
                binding.tvPriceLabel.setText("Mức hậu tạ (hoặc để trống)");
                binding.etPostPrice.setEnabled(true);
                binding.etPostPrice.setText(userEnteredPriceDraft);
                binding.etPostPrice.setHint("Ví dụ: Xin cảm ơn và hậu tạ / 500.000 đ");
                binding.etPostTitle.setHint("Ví dụ: Ví da màu đen");
                break;
            case NHAT_DUOC:
                binding.tvEmptyPhotoTitle.setText("Thêm ảnh vật nhặt được");
                binding.tvPhotoSectionHint.setText(R.string.post_photo_found_tip);
                binding.tvLocationLabel.setText("Khu vực nhặt được *");
                binding.tvPriceLabel.setText("Chi phí nhận lại");
                binding.etPostPrice.setText("Miễn phí (0đ)");
                binding.etPostPrice.setEnabled(false);
                binding.etPostTitle.setHint("Ví dụ: Nhặt được ví tại công viên");
                break;
            case NHA_TRO:
                binding.tvEmptyPhotoTitle.setText("Thêm ảnh phòng / nhà");
                binding.tvLocationLabel.setText("Khu vực phòng trọ *");
                binding.tvPriceLabel.setText("Giá thuê / tháng (VNĐ) *");
                binding.etPostPrice.setEnabled(true);
                binding.etPostPrice.setText(userEnteredPriceDraft);
                binding.etPostPrice.setHint("Ví dụ: 2.500.000 đ/tháng");
                binding.etPostTitle.setHint("Ví dụ: Phòng 25m² gần trung tâm");
                break;
            case TANG_DO:
                binding.tvEmptyPhotoTitle.setText("Thêm ảnh món đồ tặng");
                binding.tvLocationLabel.setText("Khu vực nhận đồ *");
                binding.tvPriceLabel.setText("Giá trị chia sẻ");
                binding.etPostPrice.setText("Miễn phí (0đ)");
                binding.etPostPrice.setEnabled(false);
                binding.etPostTitle.setHint("Ví dụ: Tặng lại bàn học");
                break;
        }
        updateQuickActionChips();
    }

    private void validateAndPreview() {
        if (submitted || submissionInFlight) return;
        String title = binding.etPostTitle.getText().toString().trim();
        String price = binding.etPostPrice.getText().toString().trim();
        String desc = binding.etPostDesc.getText().toString().trim();
        String location = binding.etPostLocation.getText().toString().trim();
        String contactName = binding.etContactName.getText().toString().trim();
        String phone = binding.etContactPhone.getText().toString().trim();

        boolean valid = true;
        EditText firstInvalid = null;

        if (title.length() < 6 || title.length() > 120) {
            binding.tvErrorTitle.setText(title.length() > 120
                    ? "Tiêu đề bài đăng không được vượt quá 120 ký tự"
                    : "Vui lòng nhập tiêu đề bài đăng (tối thiểu 6 ký tự)");
            binding.tvErrorTitle.setVisibility(View.VISIBLE);
            if (firstInvalid == null) firstInvalid = binding.etPostTitle;
            valid = false;
        } else {
            binding.tvErrorTitle.setVisibility(View.GONE);
        }

        String formattedPrice = formatSubmittedPrice(price, selectedType);
        String priceDigits = NON_DIGITS.matcher(price).replaceAll("");
        boolean priceRequired = selectedType == PostItem.PostType.DO_CU
                || selectedType == PostItem.PostType.NHA_TRO;
        boolean priceMissing = priceRequired && priceDigits.isEmpty();
        boolean cloudPriceTooLarge = !priceMissing
                && MarketplaceListingRepository.parsePriceAmount(price) > MarketplaceListingRepository.MAX_PRICE_AMOUNT;
        boolean cloudPriceTextTooLong = !cloudPriceTooLarge && formattedPrice.length() > 40;
        if (priceMissing || cloudPriceTooLarge || cloudPriceTextTooLong) {
            binding.tvErrorPrice.setText(cloudPriceTooLarge
                    ? "Mức giá không được vượt quá 100 tỷ đồng."
                    : cloudPriceTextTooLong
                    ? "Thông tin giá không được vượt quá 40 ký tự" : "Vui lòng nhập mức giá hợp lệ");
            binding.tvErrorPrice.setVisibility(View.VISIBLE);
            if (firstInvalid == null) firstInvalid = binding.etPostPrice;
            valid = false;
        } else {
            binding.tvErrorPrice.setText("Vui lòng nhập mức giá hợp lệ");
            binding.tvErrorPrice.setVisibility(View.GONE);
        }

        if (desc.length() < 10 || desc.length() > 2000) {
            binding.tvErrorDesc.setText(desc.length() > 2000
                    ? "Mô tả chi tiết không được vượt quá 2000 ký tự"
                    : "Vui lòng mô tả ít nhất 10 ký tự để mọi người hiểu rõ hơn.");
            binding.tvErrorDesc.setVisibility(View.VISIBLE);
            if (firstInvalid == null) firstInvalid = binding.etPostDesc;
            valid = false;
        } else {
            binding.tvErrorDesc.setVisibility(View.GONE);
        }

        boolean invalidLocation = !MarketplaceListingRepository.isValidLocation(location);
        if (location.isEmpty() || invalidLocation) {
            binding.tvErrorLocation.setText(location.isEmpty()
                    ? "Vui lòng nhập khu vực bài đăng" : "Khu vực không được vượt quá 160 ký tự.");
            binding.tvErrorLocation.setVisibility(View.VISIBLE);
            if (firstInvalid == null) firstInvalid = binding.etPostLocation;
            valid = false;
        } else {
            binding.tvErrorLocation.setVisibility(View.GONE);
        }

        if (contactName.isEmpty() || contactName.length() > 80) {
            binding.tvErrorContactName.setText(contactName.length() > 80
                    ? "Tên liên hệ không được vượt quá 80 ký tự" : "Vui lòng nhập tên liên hệ");
            binding.tvErrorContactName.setVisibility(View.VISIBLE);
            if (firstInvalid == null) firstInvalid = binding.etContactName;
            valid = false;
        } else {
            binding.tvErrorContactName.setVisibility(View.GONE);
        }

        String digitsOnly = NON_DIGITS.matcher(phone).replaceAll("");
        if (digitsOnly.length() < 9 || digitsOnly.length() > 11) {
            binding.tvErrorPhone.setVisibility(View.VISIBLE);
            if (firstInvalid == null) firstInvalid = binding.etContactPhone;
            valid = false;
        } else {
            binding.tvErrorPhone.setVisibility(View.GONE);
        }

        boolean titleErrorVisible = binding.tvErrorTitle.getVisibility() == View.VISIBLE;
        binding.etPostTitle.setActivated(titleErrorVisible);
        binding.dividerPostTitle.setBackgroundColor(titleErrorVisible
                ? COLOR_DESC_LIMIT_DANGER : ContextCompat.getColor(this, R.color.fb_surface_gray));
        binding.etPostPrice.setActivated(binding.tvErrorPrice.getVisibility() == View.VISIBLE);
        binding.etPostDesc.setActivated(binding.tvErrorDesc.getVisibility() == View.VISIBLE);
        boolean locationErrorVisible = binding.tvErrorLocation.getVisibility() == View.VISIBLE;
        binding.etPostLocation.setActivated(locationErrorVisible);
        binding.layoutPostLocation.setActivated(locationErrorVisible);
        binding.etContactName.setActivated(binding.tvErrorContactName.getVisibility() == View.VISIBLE);
        binding.etContactPhone.setActivated(binding.tvErrorPhone.getVisibility() == View.VISIBLE);
        if (!valid) {
            if (firstInvalid != null) {
                EditText field = firstInvalid;
                View scrollAnchor = field == binding.etPostLocation ? binding.layoutPostLocation : field;
                field.requestFocus();
                binding.scrollCreatePost.post(() -> {
                    if (binding == null || isFinishing() || isDestroyed()) return;
                    Rect fieldBounds = new Rect();
                    scrollAnchor.getDrawingRect(fieldBounds);
                    binding.formPostContent.offsetDescendantRectToMyCoords(scrollAnchor, fieldBounds);
                    binding.scrollCreatePost.smoothScrollTo(0, Math.max(0, fieldBounds.top - dp(56)));
                });
            }
            Toast.makeText(this, "Vui lòng kiểm tra các mục được đánh dấu", Toast.LENGTH_SHORT).show();
            return;
        }

        ContentModerationFilter.FilterVerdict verdict =
                ContentModerationFilter.evaluateListing(title, desc, location);
        if (verdict.isBlocked()) {
            trackDialog(LoopiDialogs.destructive(this).setTitle("Bài đăng chưa đạt tiêu chuẩn")
                    .setMessage(verdict.reason + "\n\nVui lòng chỉnh sửa nội dung cho phù hợp cộng đồng Loopi.")
                    .setPositiveButton("Sửa lại", (d, w) -> binding.etPostDesc.requestFocus()).show());
            return;
        }
        if (verdict.needsAdminReview()) {
            trackDialog(LoopiDialogs.builder(this).setTitle("Bài viết cần kiểm duyệt")
                    .setMessage(verdict.reason + "\n\nBạn có thể chỉnh sửa lại câu chữ hoặc gửi bài vào hàng chờ Quản trị viên duyệt.")
                    .setNegativeButton("Sửa lại", (d, w) -> binding.etPostDesc.requestFocus())
                    .setPositiveButton("Gửi chờ duyệt", (d, w) -> {
                        pendingAutoModerationReason = verdict.reason;
                        showPostPreview(title, formattedPrice, desc, location, contactName, digitsOnly);
                    })
                    .show());
            return;
        }
        pendingAutoModerationReason = "";
        if (editingPost == null && ContentModerationFilter
                .isRapidDuplicateListing(this, title, System.currentTimeMillis())) {
            trackDialog(LoopiDialogs.builder(this)
                    .setTitle("Phát hiện tin trùng lặp")
                    .setMessage("Bạn vừa đăng một bài có tiêu đề tương tự cách đây vài phút. Hãy kiểm tra lại để tránh spam cộng đồng.")
                    .setNegativeButton("Sửa tiêu đề", (d, w) -> binding.etPostTitle.requestFocus())
                    .setPositiveButton("Vẫn xem trước", (d, w) ->
                            showPostPreview(title, formattedPrice, desc, location, contactName, digitsOnly))
                    .show());
            return;
        }
        showPostPreview(title, formattedPrice, desc, location, contactName, digitsOnly);
    }

    private void showPostPreview(String title, String price, String desc,
                                 String location, String contactName, String digitsOnly) {
        if (isFinishing() || isDestroyed() || binding == null) return;
        hideSoftKeyboard(binding.getRoot());
        binding.getRoot().clearFocus();

        int primaryTextColor = ContextCompat.getColor(this, R.color.fb_text_primary);
        int secondaryTextColor = ContextCompat.getColor(this, R.color.fb_text_secondary);
        int brandBlue = ContextCompat.getColor(this, R.color.loopi_primary);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(8), dp(20), dp(12));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(content);

        boolean needsApproval = !selectedGroupId.isEmpty()
                && PostItem.GROUP_APPROVAL_PENDING.equals(resolveGroupApprovalForUser(currentUid()));
        String targetLabel = selectedGroupId.isEmpty()
                ? "Công khai"
                : (selectedGroupName.isEmpty() ? "Hội nhóm" : selectedGroupName)
                        + (needsApproval ? " · Chờ duyệt" : "");
        String categoryBadgeText = selectedType == PostItem.PostType.NHA_TRO
                ? getTypeLabel(selectedType) + " · " + selectedRoomStatus
                : getTypeLabel(selectedType);

        // Top audience & category pills (horizontally scrollable for narrow screens / large font)
        HorizontalScrollView pillScroll = new HorizontalScrollView(this);
        pillScroll.setHorizontalScrollBarEnabled(false);
        pillScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout pillRow = new LinearLayout(this);
        pillRow.setOrientation(LinearLayout.HORIZONTAL);
        pillRow.setGravity(Gravity.CENTER_VERTICAL);
        pillRow.addView(previewPill(targetLabel, R.drawable.bg_chip_soft_blue_pill, brandBlue, 0));
        pillRow.addView(previewPill(categoryBadgeText, R.drawable.bg_chip_unselected_pill, primaryTextColor, dp(6)));
        pillScroll.addView(pillRow);
        content.addView(pillScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Title & price highlight
        TextView heading = previewText(title, 18, true, primaryTextColor);
        heading.setMaxLines(3);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        headingParams.topMargin = dp(10);
        content.addView(heading, headingParams);

        TextView priceView = previewText(price, 17, true, brandBlue);
        LinearLayout.LayoutParams priceParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        priceParams.topMargin = dp(4);
        content.addView(priceView, priceParams);

        // Optional cover photo with photo count badge
        if (!selectedImageUris.isEmpty() || sampleImageSelected) {
            FrameLayout photoFrame = new FrameLayout(this);
            LinearLayout.LayoutParams frameParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(164));
            frameParams.topMargin = dp(12);
            ShapeableImageView photo = new ShapeableImageView(this);
            photo.setLayoutParams(new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo.setShapeAppearanceModel(photo.getShapeAppearanceModel().toBuilder()
                    .setAllCornerSizes(dp(12)).build());
            photo.setContentDescription("Ảnh xem trước bài đăng");
            if (!selectedImageUris.isEmpty()) {
                Glide.with(this).load(Uri.parse(selectedImageUris.get(0))).centerCrop().into(photo);
            } else {
                photo.setImageResource(sampleImages[currentImageIndex]);
            }
            photoFrame.addView(photo);
            if (selectedImageUris.size() > 1) {
                TextView countBadge = previewPill(
                        selectedImageUris.size() + " ảnh",
                        R.drawable.bg_status_tag_pill,
                        ContextCompat.getColor(this, R.color.white),
                        0);
                FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.END);
                badgeParams.setMargins(dp(8), dp(8), dp(8), dp(8));
                photoFrame.addView(countBadge, badgeParams);
            }
            content.addView(photoFrame, frameParams);
        }

        // Structured listing detail box (Location + Description)
        LinearLayout detailsCard = new LinearLayout(this);
        detailsCard.setOrientation(LinearLayout.VERTICAL);
        detailsCard.setBackgroundResource(R.drawable.bg_fb_flow_preview_box);
        detailsCard.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams detailsCardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        detailsCardParams.topMargin = dp(12);

        LinearLayout locRow = new LinearLayout(this);
        locRow.setOrientation(LinearLayout.HORIZONTAL);
        locRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView locIcon = new ImageView(this);
        locIcon.setImageResource(R.drawable.ic_location_pin);
        locIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ImageViewCompat.setImageTintList(locIcon, ColorStateList.valueOf(brandBlue));
        locRow.addView(locIcon, new LinearLayout.LayoutParams(dp(18), dp(18)));

        LinearLayout locCopy = new LinearLayout(this);
        locCopy.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams locCopyParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        locCopyParams.setMarginStart(dp(8));
        locCopy.addView(previewText("Khu vực", 11, true, secondaryTextColor));
        TextView locValue = previewText(location, 13, true, primaryTextColor);
        locValue.setPadding(0, dp(1), 0, 0);
        locCopy.addView(locValue);
        locRow.addView(locCopy, locCopyParams);
        detailsCard.addView(locRow);

        View innerDivider = new View(this);
        innerDivider.setBackgroundColor(ContextCompat.getColor(this, R.color.fb_circle_btn));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dividerParams.topMargin = dp(10);
        dividerParams.bottomMargin = dp(10);
        detailsCard.addView(innerDivider, dividerParams);

        detailsCard.addView(previewText("Mô tả chi tiết", 11, true, secondaryTextColor));
        TextView description = previewText(desc, 13, false, primaryTextColor);
        description.setPadding(0, dp(3), 0, 0);
        detailsCard.addView(description);
        content.addView(detailsCard, detailsCardParams);

        // Structured contact summary box
        LinearLayout contactCard = new LinearLayout(this);
        contactCard.setOrientation(LinearLayout.VERTICAL);
        contactCard.setBackgroundResource(R.drawable.bg_fb_flow_preview_box);
        contactCard.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams contactCardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        contactCardParams.topMargin = dp(10);

        contactCard.addView(previewText("Thông tin liên hệ", 11, true, secondaryTextColor));
        contactCard.addView(previewMetaRow("Người đăng", contactName, primaryTextColor, secondaryTextColor, dp(6)));
        contactCard.addView(previewMetaRow("Điện thoại", digitsOnly, primaryTextColor, secondaryTextColor, dp(4)));
        content.addView(contactCard, contactCardParams);

        if (editingPost == null || editingPost.isCloudBacked()) {
            TextView cloudNote = previewText(
                    getString(selectedImageUris.isEmpty() ? R.string.post_cloud_preview_no_photos
                            : R.string.post_cloud_preview_photos),
                    12, false, secondaryTextColor);
            LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            noteParams.topMargin = dp(10);
            content.addView(cloudNote, noteParams);
        }

        AlertDialog dialog = LoopiDialogs.builder(this)
                .setTitle(editingPost == null ? "Xem trước bài đăng" : "Xem trước thay đổi")
                .setView(scroll)
                .setNegativeButton("Chỉnh sửa", null)
                .setPositiveButton(editingPost != null ? R.string.post_save_changes
                        : needsApproval ? R.string.post_submit_for_approval : R.string.post_publish_action, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    dialog.dismiss();
                    submitPost(title, price, desc, location, contactName, digitsOnly);
                }));
        trackDialog(dialog);
        dialog.show();
    }

    private TextView previewPill(String text, int bgRes, int textColor, int startMarginPx) {
        TextView pill = new TextView(this);
        pill.setText(text);
        pill.setTextSize(11.5f);
        pill.setTextColor(textColor);
        pill.setSingleLine(true);
        pill.setEllipsize(TextUtils.TruncateAt.END);
        pill.setBackgroundResource(bgRes);
        pill.setPadding(dp(10), dp(4), dp(10), dp(4));
        pill.setTypeface(brandFont, Typeface.BOLD);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMarginStart(startMarginPx);
        pill.setLayoutParams(params);
        return pill;
    }

    private LinearLayout previewMetaRow(String label, String value, int valueColor, int labelColor, int topMarginPx) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = topMarginPx;
        row.setLayoutParams(rowParams);

        TextView labelView = previewText(label + ":", 13, false, labelColor);
        labelView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        row.addView(labelView);

        TextView valueView = previewText(value, 13, true, valueColor);
        LinearLayout.LayoutParams valParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        valParams.setMarginStart(dp(6));
        row.addView(valueView, valParams);
        return row;
    }

    private void hideSoftKeyboard(View target) {
        if (target == null) return;
        InputMethodManager keyboard = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(target.getWindowToken(), 0);
    }

    private TextView previewText(String text, int sizeSp, boolean bold, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setLineSpacing(dp(3), 1f);
        view.setTypeface(brandFont, bold ? Typeface.BOLD : Typeface.NORMAL);
        view.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void installTopBarTouchDelegate() {
        binding.layoutComposerTopBar.post(() -> {
            if (binding == null || isFinishing() || isDestroyed()) return;
            Rect hitRect = new Rect();
            binding.btnSubmitPost.getHitRect(hitRect);
            int minTouch = dp(48);
            int extraHeight = Math.max(0, minTouch - hitRect.height());
            int extraWidth = Math.max(0, minTouch - hitRect.width());
            hitRect.top -= extraHeight / 2;
            hitRect.bottom += (extraHeight + 1) / 2;
            hitRect.left -= extraWidth / 2;
            hitRect.right += (extraWidth + 1) / 2;
            binding.layoutComposerTopBar.setTouchDelegate(
                    new TouchDelegate(hitRect, binding.btnSubmitPost));
        });
    }

    private void openPostTypePicker() {
        if (submissionInFlight
                || !binding.btnChoosePostType.isEnabled()
                || (editingPost != null && editingPost.isCloudBacked())) {
            return;
        }
        hideSoftKeyboard(binding.getRoot());
        String[] labels = new String[POST_TYPES.length];
        int selected = 0;
        for (int i = 0; i < POST_TYPES.length; i++) {
            labels[i] = getTypeLabel(POST_TYPES[i]);
            if (POST_TYPES[i] == selectedType) selected = i;
        }
        trackDialog(LoopiBottomSheets.showSingleChoice(
                this,
                getString(R.string.post_type_picker_title),
                "Chọn đúng loại tin để bài đăng hiển thị chuẩn danh mục",
                labels,
                selected,
                which -> {
                    if (selectedType != POST_TYPES[which]) {
                        captureUserEnteredPriceDraft();
                        selectedType = POST_TYPES[which];
                        updateFieldsForPostType(selectedType);
                        saveDraft();
                    }
                }));
    }

    private void openQuickCityPicker() {
        if (submissionInFlight || binding == null) return;
        hideSoftKeyboard(binding.getRoot());
        VietnamLocations.showSearchableLocationDialog(
                this,
                "Chọn Khu Vực",
                false,
                binding.etPostLocation.getText().toString(),
                picked -> {
                    if (binding == null || isFinishing() || isDestroyed()) return;
                    binding.etPostLocation.setText(picked);
                    binding.etPostLocation.setSelection(picked.length());
                    updateQuickActionChips();
                    saveDraft();
                });
    }

    private void scrollToMarketplaceDetails() {
        if (submissionInFlight || binding == null) return;
        boolean focusPrice = binding.etPostPrice.isEnabled()
                && (binding.etPostPrice.getText() == null
                || binding.etPostPrice.getText().toString().trim().isEmpty());
        EditText target = focusPrice ? binding.etPostPrice : binding.etContactPhone;
        View anchor = focusPrice ? binding.cardComposeMeta : binding.cardComposeContact;
        scrollToSectionAndFocus(anchor, target, true);
    }

    private void scrollToSectionAndFocus(@NonNull View sectionAnchor,
                                         @Nullable EditText focusTarget,
                                         boolean showKeyboard) {
        if (binding == null || isFinishing() || isDestroyed()) return;
        binding.scrollCreatePost.post(() -> {
            if (binding == null || isFinishing() || isDestroyed()) return;
            Rect bounds = new Rect();
            sectionAnchor.getDrawingRect(bounds);
            binding.formPostContent.offsetDescendantRectToMyCoords(sectionAnchor, bounds);
            binding.scrollCreatePost.smoothScrollTo(0, Math.max(0, bounds.top - dp(20)));
            if (focusTarget != null && focusTarget.isEnabled()) {
                focusTarget.requestFocus();
                if (focusTarget.getText() != null) {
                    focusTarget.setSelection(focusTarget.getText().length());
                }
                if (showKeyboard) {
                    InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(focusTarget, InputMethodManager.SHOW_IMPLICIT);
                }
            }
        });
    }

    private void showPostAudienceInfo() {
        if (submissionInFlight || isFinishing() || isDestroyed()) return;
        hideSoftKeyboard(binding.getRoot());
        boolean inGroup = !selectedGroupId.isEmpty();
        if (inGroup) {
            String safeGroup = selectedGroupName.isEmpty() ? "Hội nhóm Loopi" : selectedGroupName;
            boolean needsApproval = PostItem.GROUP_APPROVAL_PENDING.equals(
                    resolveGroupApprovalForUser(currentUid()));
            String detail = needsApproval
                    ? "Bài viết sẽ được gửi tới Quản trị viên nhóm \"" + safeGroup + "\" duyệt trước khi hiển thị."
                    : "Bài viết sẽ hiển thị trực tiếp cho các thành viên trong nhóm \"" + safeGroup + "\".";
            trackDialog(LoopiDialogs.builder(this)
                    .setTitle("Đăng trong hội nhóm")
                    .setMessage(detail)
                    .setPositiveButton("Đã hiểu", null)
                    .show());
        } else {
            trackDialog(LoopiDialogs.builder(this)
                    .setTitle("Đối tượng: Công khai")
                    .setMessage("Bài viết của bạn sẽ hiển thị công khai trên bảng tin cộng đồng Loopi để mọi thành viên đều có thể tìm kiếm và liên hệ.")
                    .setPositiveButton("Đã hiểu", null)
                    .show());
        }
    }

    private void updateSubmitButtonVisualState() {
        if (binding == null) return;
        if (!binding.btnSubmitPost.isEnabled()) {
            binding.btnSubmitPost.setActivated(false);
            binding.btnSubmitPost.setTextColor(ContextCompat.getColor(this, R.color.fb_text_secondary));
            return;
        }
        String title = binding.etPostTitle.getText() == null
                ? "" : binding.etPostTitle.getText().toString().trim();
        String desc = binding.etPostDesc.getText() == null
                ? "" : binding.etPostDesc.getText().toString().trim();
        boolean readyVisual = editingPost != null
                || !title.isEmpty()
                || !desc.isEmpty()
                || !selectedImageUris.isEmpty()
                || sampleImageSelected;
        binding.btnSubmitPost.setActivated(readyVisual);
        binding.btnSubmitPost.setTextColor(ContextCompat.getColor(this,
                readyVisual ? R.color.white : R.color.fb_text_secondary));
    }

    private void updateQuickActionChips() {
        if (binding == null) return;
        setChipStartIcon(binding.btnChoosePostType,
                R.drawable.cs_ic_composer_tag, 17, R.color.fb_text_primary);
        binding.btnChoosePostType.setText(getTypeLabel(selectedType));

        setChipStartIcon(binding.btnBottomCategoryPill,
                R.drawable.cs_ic_composer_tag, 15, R.color.fb_text_primary);
        binding.btnBottomCategoryPill.setText(getShortTypeLabel(selectedType));

        boolean freeType = selectedType == PostItem.PostType.TANG_DO
                || selectedType == PostItem.PostType.NHAT_DUOC;
        String rawPrice = binding.etPostPrice.getText() == null
                ? "" : binding.etPostPrice.getText().toString().trim();
        String priceChipLabel = freeType
                ? "Miễn phí 0đ"
                : (!rawPrice.isEmpty()
                        ? ellipsizeChipValue(formatSubmittedPrice(rawPrice, selectedType), 18)
                        : "Giá / Giao dịch");
        setChipStartIcon(binding.chipQuickPrice,
                R.drawable.cs_ic_composer_price, 17, R.color.fb_text_primary);
        binding.chipQuickPrice.setText(priceChipLabel);

        String rawLoc = binding.etPostLocation.getText() == null
                ? "" : binding.etPostLocation.getText().toString().trim();
        String locChipLabel = rawLoc.isEmpty() ? "Vị trí" : ellipsizeChipValue(rawLoc, 16);
        setChipStartIcon(binding.chipQuickLocation,
                R.drawable.cs_ic_composer_pin, 17, R.color.fb_text_primary);
        binding.chipQuickLocation.setText(locChipLabel);

        String statusChipLabel = selectedType == PostItem.PostType.NHA_TRO
                ? selectedRoomStatus
                : "Tình trạng / Liên hệ";
        setChipStartIcon(binding.chipQuickStatus,
                R.drawable.cs_ic_composer_feeling, 17, R.color.fb_text_primary);
        binding.chipQuickStatus.setText(statusChipLabel);

        boolean hasMedia = !selectedImageUris.isEmpty() || sampleImageSelected;
        binding.tileComposerGallery.setActivated(hasMedia);
    }

    private void setChipStartIcon(@NonNull TextView chip, int drawableRes, int sizeDp, int tintColorRes) {
        Drawable raw = ContextCompat.getDrawable(this, drawableRes);
        if (raw == null) return;
        Drawable icon = raw.mutate();
        int px = dp(sizeDp);
        icon.setBounds(0, 0, px, px);
        icon.setTint(ContextCompat.getColor(this, tintColorRes));
        chip.setCompoundDrawablesRelative(icon, null, null, null);
    }

    private static String ellipsizeChipValue(@NonNull String raw, int maxChars) {
        String clean = raw.trim();
        if (clean.length() <= maxChars) return clean;
        return clean.substring(0, Math.max(1, maxChars - 1)).trim() + "…";
    }

    private String getShortTypeLabel(PostItem.PostType type) {
        switch (type) {
            case TRAO_DOI: return "Trao đổi";
            case THAT_LAC: return "Tìm đồ";
            case NHAT_DUOC: return "Của rơi";
            case NHA_TRO: return "Phòng trọ";
            case TANG_DO: return "Tặng 0đ";
            case DO_CU:
            default: return "Đồ cũ";
        }
    }

    private String getTypeLabel(PostItem.PostType type) {
        switch (type) {
            case TRAO_DOI: return "Giao lưu / Trao đổi đồ";
            case THAT_LAC: return "Cần tìm đồ thất lạc";
            case NHAT_DUOC: return "Nhặt được của rơi";
            case NHA_TRO: return "Phòng trọ";
            case TANG_DO: return "Tặng đồ miễn phí";
            case DO_CU:
            default: return "Thanh lý đồ cũ";
        }
    }

    private void submitPost(String title, String price, String desc, String location,
                            String contactName, String digitsOnly) {
        if (submitted || submissionInFlight) return;
        if (!formUid.equals(currentUid())) {
            Toast.makeText(this, "Tài khoản đã thay đổi. Vui lòng mở lại trang đăng tin.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (editingPost != null) {
            if (editingPost.isCloudBacked()) {
                FirebaseUser user = new FirebaseAuthGateway(this, postFirebaseApp()).getCurrentUser();
                if (user == null || !user.getUid().equals(editingPost.getSellerUid())) {
                    Toast.makeText(this, "Vui lòng đăng nhập đúng tài khoản người đăng tin.",
                            Toast.LENGTH_LONG).show();
                    return;
                }

                String publicName = contactName.isEmpty() ? "Người dùng Loopi" : contactName;
                int imageRes = selectedImageUris.isEmpty() && !sampleImageSelected
                        ? (selectedType == editingPost.getPostType()
                        ? editingPost.getImageResId()
                        : defaultImageResIdForType(selectedType, selectedRoomStatus))
                        : sampleImages[currentImageIndex];
                String oldPrice = selectedType == editingPost.getPostType()
                        ? editingPost.getOldPrice() : "";
                String normalizedPrev = ListingText.normalize(editingPost.getStatusTag());
                boolean wasClosed = normalizedPrev.startsWith("da ") || normalizedPrev.contains("dong");
                String nextStatusTag = wasClosed
                        ? completedStatusForType(selectedType)
                        : activeStatusForType(selectedType, selectedRoomStatus);
                int nextStatusColor = wasClosed
                        ? COLOR_STATUS_CLOSED
                        : activeStatusColorForType(selectedType, nextStatusTag);
                List<String> localImages = new ArrayList<>(selectedImageUris);
                PostItem updatedPost = new PostItem(
                        editingPost.getId(), title, desc, price, oldPrice, location,
                        editingPost.getTimeAgo(), nextStatusTag,
                        nextStatusColor, imageRes, selectedType,
                        digitsOnly, publicName, true, new ArrayList<>(localImages), 0.7f);
                updatedPost.setCloudBacked(true, user.getUid());
                updatedPost.setGroupContext(selectedGroupId, selectedGroupName);
                updatedPost.setGroupApprovalStatus(resolveGroupApprovalForUser(user.getUid()));
                if (!pendingAutoModerationReason.isEmpty()) {
                    updatedPost.setModerationStatus(PostItem.MODERATION_PENDING_REVIEW);
                    updatedPost.setModerationReason(pendingAutoModerationReason);
                } else if (editingPost.isPendingAdminReview()) {
                    updatedPost.setModerationStatus(PostItem.MODERATION_PENDING_REVIEW);
                    updatedPost.setModerationReason(editingPost.getModerationReason());
                }
                saveDraft();
                submissionState.post = updatedPost;
                submissionState.editing = true;
                submissionState.lastFailure = null;
                submissionState.request = uploadAndPublish(updatedPost, user.getUid(), true);
                setSubmissionInFlight(true);
                Toast.makeText(this, "Đang cập nhật tin trên Loopi…", Toast.LENGTH_SHORT).show();
                observeSubmission();
                return;
            }

            boolean updated = MockDataRepository.updateOwnedPost(editingPost.getId(), title, desc,
                    price, location, selectedType, digitsOnly, contactName,
                    selectedImageUris.isEmpty() && !sampleImageSelected
                            ? editingPost.getImageResId() : sampleImages[currentImageIndex],
                    selectedImageUris);
            if (!updated) {
                Toast.makeText(this, "Không tìm thấy tin để cập nhật", Toast.LENGTH_SHORT).show();
                return;
            }
            if (selectedType == PostItem.PostType.NHA_TRO) {
                PostItem editedLocal = MockDataRepository.findPostById(editingPost.getId());
                String normalizedStatus = editedLocal == null ? ""
                        : ListingText.normalize(editedLocal.getStatusTag());
                boolean alreadyClosed = normalizedStatus.startsWith("da ")
                        || normalizedStatus.contains("dong");
                if (!alreadyClosed) {
                    String roomStatus = "Tìm ở ghép".equals(selectedRoomStatus) ? "Tìm ở ghép" : "Còn phòng";
                    int roomColor = "Tìm ở ghép".equals(roomStatus)
                            ? COLOR_STATUS_BLUE : COLOR_STATUS_GREEN;
                    MockDataRepository.updatePostStatus(editingPost.getId(), roomStatus, roomColor);
                }
            }
            submitted = true;
            getSharedPreferences(editDraftPreferences, MODE_PRIVATE).edit().clear().apply();
            NotificationCenterStore.add(this, editingPost.getId(), "Bài đăng của bạn đã được cập nhật",
                    title + " • Khu vực: " + location);
            Toast.makeText(this, "Đã cập nhật bài đăng", Toast.LENGTH_SHORT).show();
            setResult(RESULT_OK);
            finish();
            return;
        }

        FirebaseUser postingUser = new FirebaseAuthGateway(this, postFirebaseApp()).getCurrentUser();
        if (postingUser == null) {
            showLoginRequired();
            return;
        }

        String statusTag = activeStatusForType(selectedType, selectedRoomStatus);
        int statusColor = activeStatusColorForType(selectedType, statusTag);
        int imageRes = sampleImageSelected
                ? sampleImages[currentImageIndex]
                : defaultImageResIdForType(selectedType, selectedRoomStatus);
        String uid = postingUser.getUid();

        PostItem newPost = new PostItem(
                getPendingListingId(uid),
                title,
                desc,
                price,
                "",
                location,
                "Vừa xong",
                statusTag,
                statusColor,
                imageRes,
                selectedType,
                digitsOnly,
                contactName.isEmpty() ? "Người dùng Loopi" : contactName,
                true,
                new ArrayList<>(selectedImageUris),
                0.7f,
                false,
                0
        );

        saveDraft();
        newPost.setCloudBacked(true, uid);
        newPost.setGroupContext(selectedGroupId, selectedGroupName);
        newPost.setGroupApprovalStatus(resolveGroupApprovalForUser(uid));
        if (!pendingAutoModerationReason.isEmpty()) {
            newPost.setModerationStatus(PostItem.MODERATION_PENDING_REVIEW);
            newPost.setModerationReason(pendingAutoModerationReason);
        }
        submissionState.post = newPost;
        submissionState.editing = false;
        submissionState.lastFailure = null;
        submissionState.request = uploadAndPublish(newPost, uid, false);
        setSubmissionInFlight(true);
        Toast.makeText(this, "Đang đăng tin lên Loopi…", Toast.LENGTH_SHORT).show();
        observeSubmission();
    }

    private Task<String> uploadAndPublish(PostItem post, String uid, boolean editing) {
        FirebaseApp firebaseApp = postFirebaseApp();
        Context appContext = getApplicationContext();
        SubmissionState retained = submissionState;
        MarketplaceListingRepository listings = new MarketplaceListingRepository(FirebaseFirestore.getInstance(firebaseApp));
        retained.photoProgress.setValue(getString(R.string.post_photos_upload_start));
        ListingPhotoRepository.ProgressListener progress = (completed, total, percent) ->
                retained.photoProgress.postValue(total == 0 ? appContext.getString(R.string.post_listing_saving)
                        : appContext.getString(R.string.post_photos_upload_progress,
                        Math.min(completed + 1, total), total, percent));
        Task<Void> photoRequest;
        List<String> selected = new ArrayList<>(selectedImageUris);
        boolean migratedGallery = editing && editingPost != null && editingPost.hasCloudPhotos();
        if (useFirebasePhotoEmulator()) {
            ListingPhotoRepository photos = new ListingPhotoRepository(appContext, FirebaseStorage.getInstance(firebaseApp));
            photoRequest = photos.upload(uid, post.getId(), selected, progress).onSuccessTask(paths -> {
                post.setCloudImagePaths(paths);
                List<String> urls = new ArrayList<>();
                for (String path : paths) urls.add(ListingPhotoRepository.publicImageUrl(firebaseApp, path));
                post.setImageUris(urls);
                return Tasks.forResult(null);
            });
        } else {
            CloudinaryPhotoRepository photos = new CloudinaryPhotoRepository(appContext, firebaseApp);
            photoRequest = photos.upload(uid, post.getId(), selected, progress).onSuccessTask(refs -> {
                boolean hasCloudinary = false;
                List<String> legacyPaths = new ArrayList<>();
                for (ListingPhotoRef ref : refs) {
                    if (ListingPhotoRef.CLOUDINARY.equals(ref.getProvider())) hasCloudinary = true;
                    else legacyPaths.add(ref.getPath());
                }
                // Preserve the old schema until a gallery actually uses the new photo provider.
                // Explicit empty refs on a migrated listing still remove all of its photos.
                if (migratedGallery || hasCloudinary) post.setCloudPhotos(refs);
                else post.setCloudImagePaths(legacyPaths);
                List<String> urls = new ArrayList<>();
                for (ListingPhotoRef ref : refs) {
                    urls.add(ListingPhotoRef.FIREBASE.equals(ref.getProvider())
                            ? ListingPhotoRepository.publicImageUrl(firebaseApp, ref.getPath()) : ref.cloudinaryUrl());
                }
                post.setImageUris(urls);
                return Tasks.forResult(null);
            });
        }
        return photoRequest.onSuccessTask(ignored -> {
                    FirebaseUser current = FirebaseAuth.getInstance(firebaseApp).getCurrentUser();
                    if (current == null || !uid.equals(current.getUid())) {
                        return Tasks.forException(new IllegalStateException("Tài khoản đã thay đổi. Vui lòng mở lại trang đăng tin."));
                    }
                    retained.photoProgress.postValue(appContext.getString(R.string.post_listing_saving));
                    if (!editing) {
                        return listings.createListing(post, uid).onSuccessTask(listingId -> {
                            ContentModerationFilter.recordListingPublished(
                                    appContext, post.getTitle(), System.currentTimeMillis());
                            return Tasks.forResult(listingId);
                        });
                    }
                    return listings.updateListing(post).continueWith(task -> {
                        if (!task.isSuccessful()) throw task.getException() == null
                                ? new IllegalStateException("Chưa thể cập nhật tin.") : task.getException();
                        return post.getId();
                    });
                });
    }

    private void setSubmissionInFlight(boolean inFlight) {
        boolean importingPhotos = submissionState != null
                && submissionState.photoImport != null
                && submissionState.request == null;
        CharSequence activeLabel = importingPhotos
                ? "Tải ảnh…"
                : (editingPost == null ? "Đang đăng…" : "Đang lưu…");
        if (submissionInFlight == inFlight) {
            if (inFlight) {
                binding.btnSubmitPost.setText(activeLabel);
                updateSubmitButtonVisualState();
            }
            return;
        }
        submissionInFlight = inFlight;
        if (inFlight) {
            submitButtonLabel = binding.btnSubmitPost.getText();
            disableForSubmission(binding.formPostContent);
            disableForSubmission(binding.layoutComposerBottomTray);
            disableForSubmission(binding.btnSubmitPost);
            binding.btnSubmitPost.setText(activeLabel);
        } else {
            for (View view : disabledDuringSubmit) view.setEnabled(true);
            disabledDuringSubmit.clear();
            if (submitButtonLabel != null) binding.btnSubmitPost.setText(submitButtonLabel);
        }
        updateSubmitButtonVisualState();
        renderPhotoProgress();
    }

    private void observeSubmission() {
        if (observingSubmission || submissionState.request == null) return;
        observingSubmission = true;
        Task<?> request = submissionState.request;
        request.addOnCompleteListener(this, task -> {
            observingSubmission = false;
            if (submissionState.request != request || isFinishing() || isDestroyed() || binding == null) return;
            if (!formUid.equals(currentUid())) { closeForSessionChange(); return; }
            PostItem post = submissionState.post;
            boolean wasEditing = submissionState.editing;
            submissionState.request = null;
            submissionState.post = null;
            setSubmissionInFlight(false);
            if (!task.isSuccessful()) {
                submissionState.lastFailure = task.getException();
                submissionState.photoProgress.setValue(getString(R.string.post_publish_failed,
                        CloudinaryPhotoRepository.errorMessage(task.getException())));
                renderPhotoProgress();
                Log.w("CreatePostActivity", "Could not save marketplace listing", task.getException());
                Toast.makeText(this, (wasEditing ? "Chưa thể cập nhật tin." : "Chưa thể đăng tin.")
                        + " Bản nháp đã được giữ; kiểm tra kết nối rồi thử lại.", Toast.LENGTH_LONG).show();
                return;
            }
            if (!wasEditing && !post.getId().equals(task.getResult())) {
                Toast.makeText(this, "Không khớp mã tin đăng; bản nháp vẫn được giữ.", Toast.LENGTH_LONG).show();
                return;
            }
            if (wasEditing) {
                PostItem local = MockDataRepository.findPostById(post.getId());
                if (local != null) {
                    if (post.hasCloudPhotos()) local.setCloudPhotos(post.getCloudPhotos());
                    if (post.hasCloudImagePaths()) local.setCloudImagePaths(post.getCloudImagePaths());
                }
                boolean updated = MockDataRepository.updateOwnedPost(post.getId(), post.getTitle(),
                        post.getDescription(), post.getPrice(), post.getLocation(), post.getPostType(),
                        post.getContactPhone(), post.getContactName(), post.getImageResId(), post.getImageUris());
                if (updated) {
                    MockDataRepository.updatePostStatus(post.getId(), post.getStatusTag(), post.getStatusColor());
                } else {
                    MockDataRepository.addPost(post);
                }
                cleanupRetiredPhotos(postFirebaseApp(), formUid);
                completeRemoteEdit(post.getId(), post.getTitle(), post.getLocation());
            } else {
                MockDataRepository.addPost(post);
                cleanupRetiredPhotos(postFirebaseApp(), formUid);
                completeSuccessfulPost(post);
            }
        });
    }

    private void cleanupRetiredPhotos(FirebaseApp app, String uid) {
        if (useFirebasePhotoEmulator()) return;
        new CloudinaryPhotoRepository(getApplicationContext(), app).cleanup(uid)
                .addOnFailureListener(error -> Log.i("CreatePostActivity",
                        "Photo cleanup will retry on a later account action", error));
    }

    private void disableForSubmission(View view) {
        if (view.isEnabled()) {
            disabledDuringSubmit.add(view);
            view.setEnabled(false);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                disableForSubmission(group.getChildAt(index));
            }
        }
    }

    private String getPendingListingId(String uid) {
        SharedPreferences draft = getSharedPreferences(createDraftPreferences, MODE_PRIVATE);
        String storedUid = draft.getString("cloud_listing_uid", "");
        String storedId = draft.getString("cloud_listing_id", "");
        if (storedId.isEmpty() || !uid.equals(storedUid)) {
            storedId = "listing_" + UUID.randomUUID().toString().replace("-", "");
            draft.edit().putString("cloud_listing_uid", uid)
                    .putString("cloud_listing_id", storedId).apply();
        }
        return storedId;
    }

    private void showLoginRequired() {
        if (isFinishing() || isDestroyed()) return;
        trackDialog(LoopiDialogs.builder(this)
                .setTitle("Đăng nhập để đăng tin")
                .setMessage("Bài đăng của bạn sẽ được chia sẻ với cộng đồng Loopi. Đăng nhập để đăng tin; bản nháp hiện tại vẫn được giữ trên thiết bị.")
                .setPositiveButton("Đăng nhập", (dialog, which) ->
                        startActivity(new Intent(this, LoginActivity.class)))
                .setNegativeButton("Để sau", null)
                .show());
    }

    private void syncSelectedGroupMetadataFromCache() {
        List<CommunityGroup> cached = new SocialCommunityRepository(
                FirebaseFirestore.getInstance(postFirebaseApp())).peekCachedGroups();
        if (cached == null) return;
        for (CommunityGroup g : cached) {
            if (g.getId().equals(selectedGroupId)) {
                selectedGroupRequirePostApproval = g.isRequirePostApproval();
                selectedGroupOwnerUid = g.getCreatorUid();
                break;
            }
        }
    }

    private void setSelectedGroupTarget(String groupId, String groupName) {
        selectedGroupId = groupId == null ? "" : groupId.trim();
        selectedGroupName = selectedGroupId.isEmpty() || groupName == null ? "" : groupName.trim();
        if (selectedGroupId.isEmpty()) {
            selectedGroupRequirePostApproval = false;
            selectedGroupOwnerUid = "";
        } else if (!selectedGroupRequirePostApproval && selectedGroupOwnerUid.isEmpty()) {
            syncSelectedGroupMetadataFromCache();
        }
        if (binding != null) {
            boolean inGroup = !selectedGroupId.isEmpty();
            boolean isEditing = editingPost != null;
            FirebaseUser current = new FirebaseAuthGateway(this, postFirebaseApp()).getCurrentUser();
            boolean isOwner = current != null && !selectedGroupOwnerUid.isEmpty()
                    && selectedGroupOwnerUid.equals(current.getUid());
            boolean needsApproval = inGroup && selectedGroupRequirePostApproval && !isOwner;

            binding.cardGroupPostBanner.setVisibility(inGroup ? View.VISIBLE : View.GONE);
            binding.btnChoosePostTarget.setVisibility(View.VISIBLE);
            binding.tvGroupAuthorSubtitle.setVisibility(inGroup ? View.VISIBLE : View.GONE);
            binding.tvGroupComposerPrompt.setVisibility(inGroup ? View.VISIBLE : View.GONE);

            if (inGroup) {
                String safeGroup = selectedGroupName.isEmpty() ? "Hội nhóm Loopi" : selectedGroupName;
                binding.tvGroupBannerName.setText(safeGroup);
                binding.tvGroupApprovalBadge.setText(needsApproval
                        ? "Bài viết cần QTV nhóm duyệt"
                        : "Đăng trực tiếp lên bảng tin nhóm");
                binding.tvGroupAuthorSubtitle.setText(isOwner
                        ? "Quản trị viên · " + safeGroup
                        : "Thành viên · " + safeGroup);
                binding.tvPostTitleLabel.setText("Chủ đề / Tiêu đề bài viết *");
                binding.tvDescSectionLabel.setText("Bạn muốn chia sẻ gì với nhóm? *");
                setChipStartIcon(binding.btnChoosePostTarget,
                        R.drawable.cs_ic_groups_filled, 15, R.color.loopi_primary);
                binding.btnChoosePostTarget.setText(safeGroup);
                binding.btnChoosePostTarget.setActivated(true);
                binding.btnChoosePostTarget.setTextColor(
                        ContextCompat.getColor(this, R.color.loopi_primary));
            } else {
                binding.tvPostTitleLabel.setText("Tiêu đề bài đăng *");
                binding.tvDescSectionLabel.setText(R.string.post_description_label);
                setChipStartIcon(binding.btnChoosePostTarget,
                        R.drawable.cs_ic_globe, 15, R.color.fb_text_primary);
                binding.btnChoosePostTarget.setText("Công khai");
                binding.btnChoosePostTarget.setActivated(false);
                binding.btnChoosePostTarget.setTextColor(
                        ContextCompat.getColor(this, R.color.fb_text_primary));
            }

            if (isEditing) {
                binding.tvCreatePostHeader.setText("Chỉnh sửa tin");
            } else {
                binding.tvCreatePostHeader.setText("Bài viết mới");
            }
            binding.btnSubmitPost.setText("Tiếp");
            updateSubmitButtonVisualState();
        }
    }

    private void updateDescCounter() {
        if (binding == null) return;
        int len = binding.etPostDesc.getText() == null ? 0 : binding.etPostDesc.getText().length();
        binding.tvDescCharCount.setText(len + " / 2000");
        binding.tvDescCharCount.setVisibility(len > 0 ? View.VISIBLE : View.GONE);
        int color = len >= 1950 ? COLOR_DESC_LIMIT_DANGER
                : ContextCompat.getColor(this, len >= 1800 ? R.color.stylish_orange : R.color.fb_text_secondary);
        binding.tvDescCharCount.setTextColor(color);
        binding.tvDescCharCount.setTypeface(brandFont, len >= 1800 ? Typeface.BOLD : Typeface.NORMAL);
        updateSubmitButtonVisualState();
    }


    private void renderComposerAuthor() {
        if (binding == null || isFinishing() || isDestroyed()) return;
        FirebaseUser current = new FirebaseAuthGateway(this, postFirebaseApp()).getCurrentUser();
        String profileName = submissionState != null && submissionState.contactProfile != null
                ? submissionState.contactProfile.getDisplayName() : "";
        String contactInputName = binding.etContactName.getText() == null
                ? "" : binding.etContactName.getText().toString().trim();
        if (current == null) {
            String name = !contactInputName.isEmpty() ? contactInputName : MockDataRepository.getUserName();
            if (name == null || name.trim().isEmpty()) name = "Khách trải nghiệm";
            binding.tvComposerAuthorName.setText(name);
            String init = ListingText.initials(name);
            binding.tvComposerAuthorInitials.setText(init.isEmpty() ? "L" : init);
            binding.tvComposerAuthorInitials.setVisibility(View.GONE);
            String localAvatar = MockDataRepository.getUserAvatarUri();
            if (localAvatar != null && !localAvatar.trim().isEmpty()) {
                binding.ivComposerAuthorAvatar.setVisibility(View.VISIBLE);
                Glide.with(this).load(localAvatar).centerCrop().into(binding.ivComposerAuthorAvatar);
            } else {
                binding.ivComposerAuthorAvatar.setVisibility(View.GONE);
            }
            return;
        }
        String fallbackName = current.getDisplayName();
        String authorName = !profileName.trim().isEmpty() ? profileName.trim()
                : (fallbackName != null && !fallbackName.trim().isEmpty() ? fallbackName.trim()
                : (!contactInputName.isEmpty() ? contactInputName : MockDataRepository.getUserName()));
        if (authorName == null || authorName.trim().isEmpty()) authorName = "Thành viên Loopi";
        binding.tvComposerAuthorName.setText(authorName);
        String init = ListingText.initials(authorName);
        binding.tvComposerAuthorInitials.setText(init.isEmpty() ? "L" : init);
        binding.tvComposerAuthorInitials.setVisibility(View.GONE);
        PublicProfileRepository.bindAvatar(
                this, current.getUid(), authorName,
                binding.ivComposerAuthorAvatar, null);
        PublicProfile cachedPub = PublicProfileRepository.peekCached(current.getUid());
        if (cachedPub == null || !cachedPub.hasAvatar()) {
            String deviceAvatar = ProfileAvatarStore.get(this, postFirebaseApp());
            if (deviceAvatar != null && !deviceAvatar.trim().isEmpty()) {
                binding.ivComposerAuthorAvatar.setVisibility(View.VISIBLE);
                Glide.with(this).load(deviceAvatar).centerCrop().into(binding.ivComposerAuthorAvatar);
            }
        }
    }

    private String resolveGroupApprovalForUser(String uid) {
        if (selectedGroupId.isEmpty()) return PostItem.GROUP_APPROVAL_APPROVED;
        syncSelectedGroupMetadataFromCache();
        if (selectedGroupRequirePostApproval && !selectedGroupOwnerUid.equals(uid)) {
            return PostItem.GROUP_APPROVAL_PENDING;
        }
        return PostItem.GROUP_APPROVAL_APPROVED;
    }

    private void trackDialog(@NonNull Dialog dialog) {
        if (activeDialog != null && activeDialog != dialog) {
            activeDialog.setOnDismissListener(null);
            activeDialog.dismiss();
        }
        activeDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (activeDialog == dialog) activeDialog = null;
        });
    }

    @Nullable
    @SuppressWarnings("deprecation")
    private static PostItem readPostExtra(@NonNull Intent intent, @NonNull String key) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getSerializableExtra(key, PostItem.class);
        }
        Object raw = intent.getSerializableExtra(key);
        return raw instanceof PostItem ? (PostItem) raw : null;
    }

    @Override
    protected void onDestroy() {
        if (formAuthListener != null) {
            FirebaseAuth.getInstance(postFirebaseApp()).removeAuthStateListener(formAuthListener);
            formAuthListener = null;
        }
        if (activeDialog != null) {
            activeDialog.setOnDismissListener(null);
            activeDialog.dismiss();
            activeDialog = null;
        }
        disabledDuringSubmit.clear();
        if (binding != null) {
            binding.etPostDesc.removeTextChangedListener(descCounterWatcher);
            binding = null;
        }
        super.onDestroy();
    }

    private static String formatSubmittedPrice(String rawPrice, PostItem.PostType type) {
        String price = rawPrice == null ? "" : rawPrice.trim();
        if (price.isEmpty()) {
            if (type == PostItem.PostType.TRAO_DOI) return "Nhận trao đổi";
            if (type == PostItem.PostType.THAT_LAC) return "Xin cảm ơn và hậu tạ";
            if (type == PostItem.PostType.TANG_DO || type == PostItem.PostType.NHAT_DUOC) {
                return "Miễn phí (0đ)";
            }
            return "Liên hệ";
        }
        if ((type == PostItem.PostType.DO_CU || type == PostItem.PostType.NHA_TRO)
                && !price.contains("đ") && !price.contains("Đ")) {
            return price + (type == PostItem.PostType.NHA_TRO ? " đ/tháng" : " đ");
        }
        return price;
    }

    private static String activeStatusForType(PostItem.PostType type, String roomStatus) {
        switch (type) {
            case TRAO_DOI: return "Nhận trao đổi";
            case THAT_LAC: return "Cần tìm đồ thất lạc";
            case NHAT_DUOC: return "Nhặt được của rơi";
            case NHA_TRO: return "Tìm ở ghép".equals(roomStatus) ? "Tìm ở ghép" : "Còn phòng";
            case TANG_DO: return "Miễn phí 0đ";
            case DO_CU:
            default: return "Còn hàng";
        }
    }

    private static int activeStatusColorForType(PostItem.PostType type, String statusTag) {
        switch (type) {
            case TRAO_DOI: return COLOR_STATUS_EXCHANGE;
            case THAT_LAC: return COLOR_STATUS_LOST;
            case NHAT_DUOC: return COLOR_STATUS_BLUE;
            case NHA_TRO:
                return "Tìm ở ghép".equals(statusTag) ? COLOR_STATUS_BLUE : COLOR_STATUS_GREEN;
            case TANG_DO: return COLOR_STATUS_ORANGE;
            case DO_CU:
            default: return COLOR_STATUS_GREEN;
        }
    }

    private static String completedStatusForType(PostItem.PostType type) {
        switch (type) {
            case TRAO_DOI: return "Đã trao đổi";
            case THAT_LAC:
            case NHAT_DUOC: return "Đã tìm thấy";
            case NHA_TRO: return "Đã cho thuê";
            case TANG_DO: return "Đã tặng xong";
            case DO_CU:
            default: return "Đã bán / Đã pass";
        }
    }

    private static int defaultImageResIdForType(PostItem.PostType type, String roomStatus) {
        switch (type) {
            case THAT_LAC: return R.drawable.ic_post_wallet_id;
            case NHAT_DUOC: return R.drawable.ic_post_wallet_found;
            case NHA_TRO:
                return "Tìm ở ghép".equals(roomStatus)
                        ? R.drawable.ic_post_room_shared : R.drawable.ic_post_room_rental;
            case TANG_DO: return R.drawable.ic_post_books;
            case DO_CU:
            default: return R.drawable.ic_cat_secondhand;
        }
    }

    private void completeRemoteEdit(String postId, String title, String location) {
        submitted = true;
        getSharedPreferences(editDraftPreferences, MODE_PRIVATE).edit().clear().apply();
        NotificationCenterStore.add(this, postId, "Bài đăng của bạn đã được cập nhật",
                title + " • Khu vực: " + location);
        Toast.makeText(this, "Đã cập nhật bài đăng", Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }

    private void completeSuccessfulPost(PostItem newPost) {
        submitted = true;
        getSharedPreferences(createDraftPreferences, MODE_PRIVATE).edit().clear().apply();
        boolean matchedAlert = MockDataRepository.matchesAlert(newPost);
        NotificationCenterStore.add(this, newPost.getId(),
                matchedAlert ? "Có tin mới phù hợp với cảnh báo của bạn" : "Tin đăng của bạn đã được tạo",
                newPost.getTitle() + " • Khu vực: " + newPost.getLocation());
        NotificationHelper.sendPostAlertNotification(this, newPost, matchedAlert);

        Toast.makeText(this,
                newPost.isGroupPendingApproval()
                        ? "Bài viết đã gửi tới Quản trị viên nhóm để chờ duyệt!"
                        : matchedAlert
                        ? "Đã đăng tin & gửi cảnh báo Đồ Thất Lạc trùng khớp!"
                        : "Đã đăng tin thành công!",
                Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }
}
