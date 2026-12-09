package com.campus.share.ui.setting;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.campus.share.R;
import com.campus.share.data.AdminModerationRepository;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.CloudinaryPhotoConfig;
import com.campus.share.data.CloudinaryPhotoRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.NotificationCenterStore;
import com.campus.share.data.P2pOrderStore;
import com.campus.share.data.PublicProfileRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.data.UserProfileRepository;
import com.campus.share.data.ProfileAvatarStore;
import com.campus.share.databinding.AccountAdminPanelBinding;
import com.campus.share.databinding.FragmentSettingBinding;
import com.campus.share.databinding.SheetAccountPostsBinding;
import com.campus.share.databinding.SheetManagePostBinding;
import com.campus.share.databinding.SheetMyOrdersBinding;
import com.campus.share.model.P2pOrderRecord;
import com.campus.share.model.PostItem;
import com.campus.share.model.UserProfile;
import com.campus.share.ui.admin.AdminModerationActivity;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.auth.AccountStatusActivity;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.auth.SavedAccountsStore;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.common.LoopiBottomSheets;
import com.campus.share.ui.notification.NotificationCenterActivity;
import com.campus.share.ui.onboarding.OnboardingActivity;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.ui.common.LoopiLegalDialogFragment;
import com.campus.share.ui.common.PostAdapter;
import com.campus.share.ui.post.CreatePostActivity;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.ui.profile.ProfileActivity;
import com.campus.share.ui.profile.UserProfileActivity;
import com.campus.share.ui.search.SavedPostsActivity;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.UiSupport;
import com.campus.share.utils.VietnamLocations;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.FirebaseApp;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class SettingFragment extends Fragment {

    private static final int COLOR_POST_CLOSED = 0xFF6A707C;

    private FragmentSettingBinding binding;
    private AccountAdminPanelBinding adminPanel;
    private SheetAccountPostsBinding postsBinding;
    private BottomSheetDialog postsDialog;
    private BottomSheetDialog managePostDialog;
    private SheetMyOrdersBinding ordersBinding;
    private BottomSheetDialog ordersDialog;
    private P2pOrderAdapter myOrdersAdapter;
    private int selectedOrderFilter = 0; // 0: Tất cả, 1: Đơn mua, 2: Đơn bán
    private Dialog accountDialog;
    private boolean restorePostsSheet;
    private AccountPostAdapter myPostsAdapter;
    private String selectedAvatarUri = "";
    private int selectedMyPostFilter = 0; // 0: Tất cả, 1: Đang hiển thị, 2: Tin nổi bật, 3: Đã đóng
    private ActivityResultLauncher<String> pickAvatarLauncher;
    private List<PostItem> remoteMyPosts = new ArrayList<>();
    private String remoteLoadedUid = "";
    private String remoteLoadingUid = "";
    private long remoteLoadedAt;
    private boolean remotePostsLoading;
    private boolean remoteLoadFailed;
    private boolean remoteMutationPending;
    private Snackbar marketplaceMessage;
    private UserProfile accountProfile;
    private String accountProfileUid = "";
    private String avatarPickerUid = "";
    private boolean profileLoading;
    private boolean profileLoaded;
    private String profileError;
    private long profileGeneration;
    private FirebaseAuth.AuthStateListener profileAuthListener;
    private boolean photoCleanupRunning;
    private long lastPhotoCleanupAt;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) avatarPickerUid = savedInstanceState.getString("avatar_picker_uid", "");
        pickAvatarLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                uri -> {
                    if (uri != null && binding != null) {
                        if (!avatarPickerUid.equals(currentFirebaseUid())) return;
                        String savedUri = copyAvatarToInternal(uri);
                        if (savedUri != null && !savedUri.isEmpty()) {
                            selectedAvatarUri = savedUri;
                            if (!avatarPickerUid.isEmpty()) {
                                ProfileAvatarStore.save(requireContext(), savedUri);
                                FirebaseUser user = new FirebaseAuthGateway(requireContext()).getCurrentUser();
                                String display = accountProfile != null && !accountProfile.getDisplayName().isEmpty()
                                        ? accountProfile.getDisplayName()
                                        : (user != null && user.getDisplayName() != null && !user.getDisplayName().isEmpty()
                                                ? user.getDisplayName() : MockDataRepository.getUserName());
                                PublicProfileRepository.syncMyPublicProfile(
                                        requireContext(), avatarPickerUid, display, savedUri);
                            } else MockDataRepository.saveUserProfile(
                                    MockDataRepository.getUserName(),
                                    MockDataRepository.getUserEmail(),
                                    MockDataRepository.getUserPhone(),
                                    MockDataRepository.getUserAddress(),
                                    MockDataRepository.getUserCity(),
                                    selectedAvatarUri
                            );
                            loadUserProfileHeader();
                            Toast.makeText(requireContext(), avatarPickerUid.isEmpty()
                                    ? "Đã cập nhật ảnh đại diện!" : "Đã đồng bộ ảnh đại diện lên tài khoản!", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(requireContext(), "Không thể lưu ảnh đại diện đã chọn", Toast.LENGTH_SHORT).show();
                        }
                    }
                }
        );
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentSettingBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ViewCompat.setAccessibilityHeading(binding.tvAccountTitle, true);
        ViewCompat.setAccessibilityHeading(binding.tvAccountPreferencesHeading, true);
        ViewCompat.setAccessibilityHeading(binding.tvAccountSupportHeading, true);
        UiSupport.clipToOutline(binding.layoutAccountPreferences, binding.layoutAccountSupport);
        MockDataRepository.init(requireContext());
        if (savedInstanceState != null) {
            selectedMyPostFilter = Math.max(0, Math.min(3, savedInstanceState.getInt("account_post_filter", 0)));
            restorePostsSheet = savedInstanceState.getBoolean("account_posts_open", false);
        }
        binding.shortcutMyPosts.setOnClickListener(v -> {
            if (!LoopiDialogs.requireSignIn(requireContext(),
                    "Đăng nhập để xem tin của bạn",
                    "Hãy đăng nhập tài khoản Loopi để quản lý và đăng bài viết mới.")) return;
            showMyPosts();
        });
        binding.btnAccountNotifications.setOnClickListener(v -> {
            if (!LoopiDialogs.requireSignIn(requireContext(),
                    "Đăng nhập để xem thông báo",
                    "Hãy đăng nhập tài khoản Loopi để nhận thông báo bình luận, tin nhắn và duyệt bài.")) return;
            startActivity(new Intent(requireContext(), NotificationCenterActivity.class));
        });

        View.OnClickListener openEditProfileListener = v -> {
            if (!LoopiDialogs.requireSignIn(requireContext(),
                    "Đăng nhập để xem & sửa hồ sơ",
                    "Hãy đăng nhập tài khoản Loopi để cập nhật thông tin cá nhân của bạn.")) return;
            startActivity(new Intent(requireContext(), ProfileActivity.class));
        };
        binding.btnEditProfileHeader.setOnClickListener(openEditProfileListener);
        binding.menuEditContactInfo.setOnClickListener(openEditProfileListener);
        binding.menuMyOrders.setOnClickListener(v -> {
            if (!LoopiDialogs.requireSignIn(requireContext(),
                    "Đăng nhập để xem đơn hàng",
                    "Hãy đăng nhập tài khoản Loopi để theo dõi đơn mua, đơn bán và mở lại cuộc trò chuyện chốt đơn.")) return;
            showMyOrdersSheet();
        });

        View.OnClickListener openSavedTabListener = v -> {
            if (!LoopiDialogs.requireSignIn(requireContext(),
                    "Đăng nhập để xem tin đã lưu",
                    "Hãy đăng nhập tài khoản Loopi để lưu và quản lý các bài viết yêu thích.")) return;
            startActivity(new Intent(requireContext(), SavedPostsActivity.class));
        };
        binding.statBoxSaved.setOnClickListener(openSavedTabListener);

        binding.menuPublicProfile.setOnClickListener(v -> {
            if (!LoopiDialogs.requireSignIn(requireContext(),
                    "Đăng nhập để xem hồ sơ công khai",
                    "Hãy đăng nhập tài khoản Loopi để thiết lập hồ sơ cá nhân và nhận đánh giá uy tín.")) return;
            String uid = currentFirebaseUid();
            Intent intent = new Intent(requireContext(), UserProfileActivity.class);
            FirebaseUser user = new FirebaseAuthGateway(requireContext()).getCurrentUser();
            String display = accountProfile != null && !accountProfile.getDisplayName().isEmpty()
                    ? accountProfile.getDisplayName()
                    : (user != null && user.getDisplayName() != null && !user.getDisplayName().trim().isEmpty()
                            ? user.getDisplayName() : "Tài khoản Loopi");
            intent.putExtra("SELLER_UID", uid);
            intent.putExtra("SELLER_NAME", display);
            startActivity(intent);
        });

        binding.btnPickAvatarSetting.setOnClickListener(v -> {
            if (!LoopiDialogs.requireSignIn(requireContext(),
                    "Đăng nhập để đổi ảnh đại diện",
                    "Hãy đăng nhập tài khoản Loopi để cập nhật ảnh đại diện cá nhân.")) return;
            avatarPickerUid = currentFirebaseUid();
            pickAvatarLauncher.launch("image/*");
        });
        binding.btnAccountIdentityState.setOnClickListener(v -> {
            if (currentFirebaseUid().isEmpty()) {
                startActivity(new Intent(requireContext(), LoginActivity.class));
                return;
            }
            if (profileLoaded && profileError == null && accountProfile == null) {
                startActivity(new Intent(requireContext(), ProfileActivity.class));
            } else if (!profileLoading) loadUserProfileHeader();
        });

        binding.tvChangePassword.setOnClickListener(v -> startActivity(new Intent(requireContext(),
                new FirebaseAuthGateway(requireContext()).getCurrentUser() == null
                        ? LoginActivity.class : AccountStatusActivity.class)));
        binding.menuNotificationSettings.setOnClickListener(v -> {
            if (!LoopiDialogs.requireSignIn(requireContext(),
                    "Đăng nhập để cài đặt thông báo",
                    "Hãy đăng nhập tài khoản Loopi để bật cảnh báo tìm kiếm và quản lý thông báo.")) return;
            showNotificationSettings();
        });
        binding.menuAccountLocation.setOnClickListener(v -> {
            if (!LoopiDialogs.requireSignIn(requireContext(),
                    "Đăng nhập để đặt khu vực cá nhân",
                    "Hãy đăng nhập tài khoản Loopi để lưu khu vực của bạn. Khi dùng Khách, bạn vẫn có thể lọc khu vực ở Trang chủ & Khám phá.")) return;
            showLocationEditor();
        });
        binding.menuHelpCenter.setOnClickListener(v -> showHelpCenter());
        binding.menuSafetyGuide.setOnClickListener(v -> showInformation("Giao dịch an toàn",
                "• Đồ cũ & Tặng 0đ: Kiểm tra kỹ tình trạng món đồ trực tiếp tại nơi công cộng.\n\n"
                        + "• Phòng trọ & Ở ghép: Tuyệt đối không chuyển khoản đặt cọc giữ phòng trước khi đến xem thực tế.\n\n"
                        + "• Đồ thất lạc & Của rơi: Hẹn gặp nơi đông người để đối chiếu đặc điểm giấy tờ, không chuyển tiền chuộc trước.\n\n"
                        + "• Không chia sẻ mật khẩu, mã OTP hoặc mở liên kết lạ."));
        binding.menuBlockedUsers.setOnClickListener(v -> showBlockedModerationDialog());
        binding.menuLegalPrivacy.setOnClickListener(v -> LoopiLegalDialogFragment.show(
                getParentFragmentManager(), LoopiLegalDialogFragment.TAB_TERMS));
        binding.menuAboutLoopi.setOnClickListener(v -> showInformation("Về Loopi",
                "Đồ cũ, giá trị mới.\n\nLoopi kết nối cộng đồng qua 3 chuyên mục chính: Mua bán đồ cũ & tặng đồ 0đ, Tìm đồ thất lạc & trao trả của rơi, và Tìm phòng trọ / người ở ghép.\n\n"
                        + "Hồ sơ của tài khoản đã đăng nhập được lưu riêng trên Loopi. Ảnh đại diện và hội thoại hiện lưu trên thiết bị. Bạn có thể quản lý email, xác minh hoặc xóa tài khoản trong mục Đăng nhập & bảo mật.\n\n"
                        + appVersion()));
        binding.tvAccountVersion.setText(appVersion());
        binding.btnLogoutAccount.setOnClickListener(v -> {
            FirebaseAuthGateway gateway = new FirebaseAuthGateway(requireContext());
            FirebaseUser currentUser = gateway.getCurrentUser();
            if (currentUser == null) {
                startActivity(new Intent(requireContext(), LoginActivity.class));
                return;
            }
            String displayName = accountProfile != null && !accountProfile.getDisplayName().isEmpty()
                    ? accountProfile.getDisplayName()
                    : (binding.tvHeaderUserName.getText() == null ? "" : binding.tvHeaderUserName.getText().toString());
            boolean alreadySaved = currentUser.getEmail() != null
                    && SavedAccountsStore.isSaved(requireContext(), currentUser.getEmail());
            if (alreadySaved) {
                SavedAccountsStore.syncProfileMetadataIfSaved(
                        requireContext(), currentUser.getUid(), currentUser.getEmail(), displayName, selectedAvatarUri);
                showAccountDialog(LoopiDialogs.builder(requireContext())
                        .setTitle("Đăng xuất tài khoản?")
                        .setMessage("Tài khoản của bạn đã được lưu trên thiết bị này để đăng nhập nhanh cho lần sau.")
                        .setPositiveButton("Đăng xuất", (d, w) -> performSignOut(gateway))
                        .setNegativeButton("Hủy", null).create());
            } else {
                showAccountDialog(LoopiDialogs.builder(requireContext())
                        .setTitle("Lưu thông tin trước khi đăng xuất?")
                        .setMessage("Lưu tài khoản này trên thiết bị để lần sau mở ứng dụng có thể chọn đăng nhập nhanh ngay.")
                        .setPositiveButton("Lưu & Đăng xuất", (d, w) -> {
                            SavedAccountsStore.saveEmailShortcut(
                                    requireContext(), currentUser, displayName, selectedAvatarUri);
                            performSignOut(gateway);
                        })
                        .setNeutralButton("Đăng xuất", (d, w) -> performSignOut(gateway))
                        .setNegativeButton("Hủy", null).create());
            }
        });

        loadUserProfileHeader();
        refreshMyPosts();
        refreshAdminPanel();
        cleanupRetiredPhotos(false);
    }

    private void performSignOut(FirebaseAuthGateway gateway) {
        gateway.signOut();
        Intent intent = new Intent(requireContext(), LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
    }

    private void showMyPosts() {
        if (binding == null || (postsDialog != null && postsDialog.isShowing())) return;
        postsBinding = SheetAccountPostsBinding.inflate(getLayoutInflater());
        postsDialog = new BottomSheetDialog(requireContext());
        postsBinding.getRoot().setClipToOutline(true);
        ViewCompat.setAccessibilityHeading(postsBinding.tvMyPostsHeader, true);
        postsDialog.setContentView(postsBinding.getRoot());
        LoopiBottomSheets.configureExpanded(postsDialog);
        postsBinding.rvMyPosts.setLayoutManager(
                new LinearLayoutManager(requireContext()));
        myPostsAdapter = new AccountPostAdapter(new ArrayList<>(), this::showManagePostDialog);
        postsBinding.rvMyPosts.setAdapter(myPostsAdapter);
        postsBinding.btnCreateNewFromProfile.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), CreatePostActivity.class)));
        postsBinding.btnCloseAccountPosts.setOnClickListener(v -> postsDialog.dismiss());
        postsBinding.btnRetryAccountPosts.setOnClickListener(v -> {
            remoteLoadedAt = 0;
            loadRemoteMyPosts();
        });
        setupMyPostsFilterChips();
        SheetAccountPostsBinding displayedSheet = postsBinding;
        postsDialog.setOnDismissListener(dialog -> {
            displayedSheet.rvMyPosts.setAdapter(null);
            if (postsBinding == displayedSheet) {
                postsBinding = null;
                myPostsAdapter = null;
                postsDialog = null;
            }
        });
        postsDialog.show();
        View sheetSurface = postsDialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheetSurface != null) sheetSurface.setBackgroundColor(Color.TRANSPARENT);
        postsDialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        refreshMyPosts();
    }

    private void setupMyPostsFilterChips() {
        TextView[] chips = myPostsFilterChips();
        for (int i = 0; i < chips.length; i++) {
            final int index = i;
            chips[i].setOnClickListener(v -> {
                selectedMyPostFilter = index;
                updateMyPostsFilterChipStyles();
                refreshMyPosts();
            });
        }
        updateMyPostsFilterChipStyles();
    }

    private void updateMyPostsFilterChipStyles() {
        if (postsBinding == null || !isAdded()) return;
        TextView[] chips = myPostsFilterChips();
        int selectedColor = ContextCompat.getColor(requireContext(), R.color.white);
        int idleColor = ContextCompat.getColor(requireContext(), R.color.text_secondary);
        for (int i = 0; i < chips.length; i++) {
            boolean active = i == selectedMyPostFilter;
            chips[i].setSelected(active);
            chips[i].setBackgroundResource(active ? R.drawable.bg_chip_selected_pill : R.drawable.bg_chip_unselected_pill);
            chips[i].setTextColor(active ? selectedColor : idleColor);
        }
    }

    private TextView[] myPostsFilterChips() {
        return new TextView[]{
                postsBinding.chipMyAll,
                postsBinding.chipMyActive,
                postsBinding.chipMyVip,
                postsBinding.chipMyCompleted
        };
    }

    private String initials(String name) {
        String text = ListingText.initials(name);
        return text.isEmpty() ? "L" : text;
    }

    private String appVersion() {
        try {
            return "Phiên bản " + requireContext().getPackageManager()
                    .getPackageInfo(requireContext().getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            return "Loopi";
        }
    }

    private void showAccountDialog(Dialog dialog) {
        if (accountDialog != null) {
            accountDialog.setOnDismissListener(null);
            accountDialog.dismiss();
        }
        accountDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (accountDialog == dialog) accountDialog = null;
        });
        dialog.show();
    }

    private void showInformation(String title, String message) {
        showAccountDialog(LoopiDialogs.builder(requireContext()).setTitle(title)
                .setMessage(message).setPositiveButton("Đã hiểu", null).create());
    }

    private void showNotificationSettings() {
        List<LoopiBottomSheets.ActionItem> items = new ArrayList<>();
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Thông báo của ứng dụng",
                "Mở cài đặt thông báo hệ thống trên thiết bị",
                R.drawable.cs_ic_bell,
                () -> {
                    Intent intent;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().getPackageName());
                    } else {
                        intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + requireContext().getPackageName()));
                    }
                    startActivity(intent);
                }));
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Cảnh báo tìm kiếm",
                "Nhận thông báo khi có tin khớp từ khóa và khu vực",
                R.drawable.cs_ic_search,
                () -> {
                    AlertDialog alertDialog = SearchAlertSettingsDialog.create(
                            this, this::renderModerationAndAlertSummaries);
                    if (alertDialog != null) {
                        showAccountDialog(alertDialog);
                        SearchAlertSettingsDialog.configureWindow(alertDialog);
                    }
                }));
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Xem thông báo",
                "Mở trung tâm thông báo và hoạt động gần đây",
                R.drawable.cs_ic_bell_filled,
                () -> startActivity(new Intent(requireContext(), NotificationCenterActivity.class))));
        showAccountDialog(LoopiBottomSheets.createActions(
                requireContext(), "Cài đặt thông báo", "Tùy chỉnh thông báo & cảnh báo tìm kiếm", items, null));
    }

    private void showLocationEditor() {
        String editorUid = currentFirebaseUid();
        if (!editorUid.isEmpty() && (!editorUid.equals(accountProfileUid) || !profileLoaded)) {
            loadUserProfileHeader();
            Toast.makeText(requireContext(), "Đang tải hồ sơ, vui lòng thử lại sau.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!editorUid.isEmpty() && accountProfile == null) {
            startActivity(new Intent(requireContext(), ProfileActivity.class));
            return;
        }
        final UserProfile[] originalProfile = {accountProfile};
        final boolean[] needsReload = {false};
        final FragmentSettingBinding editorBinding = binding;
        float density = getResources().getDisplayMetrics().density;
        int spacing = Math.round(24 * density);
        float cornerRadius = 12f * density;
        ContextThemeWrapper dialogContext = new ContextThemeWrapper(requireContext(), R.style.ThemeOverlay_Loopi_Dialog);

        LinearLayout content = new LinearLayout(dialogContext);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(spacing, spacing / 2, spacing, Math.round(8 * density));

        TextInputLayout field = new TextInputLayout(dialogContext);
        field.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        field.setBoxCornerRadii(cornerRadius, cornerRadius, cornerRadius, cornerRadius);
        field.setHint("Tỉnh / thành phố");
        field.setEndIconMode(TextInputLayout.END_ICON_CUSTOM);
        field.setEndIconDrawable(R.drawable.ic_location_pin);
        field.setEndIconTintList(ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(), R.color.loopi_primary)));
        field.setEndIconContentDescription("Chọn nhanh tỉnh / thành phố");

        EditText city = new TextInputEditText(field.getContext());
        city.setTextAppearance(R.style.TextAppearance_Loopi_Body);
        city.setMinHeight(Math.round(52 * density));
        city.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        city.setImeOptions(EditorInfo.IME_ACTION_DONE);
        city.setSingleLine(true);
        String initialCity = editorUid.isEmpty() ? MockDataRepository.getUserCity() : originalProfile[0].getCity();
        city.setText(initialCity);
        if (initialCity != null && !initialCity.isEmpty()) city.setSelection(initialCity.length());
        field.addView(city, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        field.setEndIconOnClickListener(v -> {
            if (!city.isEnabled()) return;
            hideSoftKeyboard(city);
            VietnamLocations.showSearchableLocationDialog(
                    requireContext(),
                    "Chọn tỉnh / thành phố",
                    false,
                    city.getText() == null ? "" : city.getText().toString(),
                    picked -> {
                        city.setText(picked);
                        city.setSelection(picked.length());
                        field.setError(null);
                    });
        });
        city.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                field.setError(null);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        city.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            hideSoftKeyboard(view);
            view.clearFocus();
            return true;
        });
        content.addView(field);

        TextView description = new TextView(dialogContext);
        description.setText(editorUid.isEmpty()
                ? "Chạm biểu tượng ghim để chọn nhanh. Khu vực hiển thị trên hồ sơ trên thiết bị này."
                : "Chạm biểu tượng ghim để chọn nhanh. Khu vực được lưu riêng trong tài khoản Loopi của bạn.");
        description.setTextAppearance(R.style.TextAppearance_Loopi_Caption);
        description.setTextColor(ContextCompat.getColor(requireContext(), R.color.fb_text_secondary));
        description.setLineSpacing(Math.round(3 * density), 1f);
        description.setPadding(Math.round(4 * density), Math.round(10 * density), Math.round(4 * density), 0);
        content.addView(description);

        NestedScrollView scroll = new NestedScrollView(dialogContext);
        scroll.addView(content);
        AlertDialog dialog = LoopiDialogs.builder(requireContext()).setTitle("Khu vực của tôi")
                .setView(scroll).setNegativeButton("Hủy", null).setPositiveButton("Lưu", null).create();
        showAccountDialog(dialog);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!editorUid.equals(currentFirebaseUid())) {
                dialog.dismiss();
                return;
            }
            if (needsReload[0]) {
                hideSoftKeyboard(city);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                field.setEnabled(false);
                city.setEnabled(false);
                new UserProfileRepository().load(editorUid).addOnCompleteListener(task -> {
                    if (!isAdded() || binding != editorBinding || !dialog.isShowing()
                            || !editorUid.equals(currentFirebaseUid())) return;
                    field.setEnabled(true);
                    city.setEnabled(true);
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    if (!task.isSuccessful()) {
                        field.setError(UserProfileRepository.errorMessage(task.getException()));
                        return;
                    }
                    if (task.getResult() == null) {
                        dialog.dismiss();
                        startActivity(new Intent(requireContext(), ProfileActivity.class));
                        return;
                    }
                    originalProfile[0] = task.getResult();
                    needsReload[0] = false;
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText("Lưu");
                    field.setError(null);
                    description.setText("Đã tải hồ sơ mới nhất và giữ khu vực bạn vừa nhập. Kiểm tra lại rồi chọn Lưu.");
                });
                return;
            }
            String value = city.getText() == null ? "" : city.getText().toString().trim();
            int cityLimit = editorUid.isEmpty() ? 80 : UserProfile.MAX_CITY_LENGTH;
            if (value.isEmpty() || value.length() > cityLimit) {
                field.setError("Nhập tỉnh / thành phố từ 1 đến " + cityLimit + " ký tự");
                city.requestFocus();
                return;
            }
            hideSoftKeyboard(city);
            if (!editorUid.isEmpty()) {
                UserProfile source = originalProfile[0];
                UserProfile updated = new UserProfile(source.getDisplayName(), source.getContactEmail(),
                        source.getPhone(), source.getAddress(), value, source.getRevision());
                field.setError(null);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                field.setEnabled(false);
                city.setEnabled(false);
                new UserProfileRepository().save(editorUid, updated).addOnCompleteListener(task -> {
                    if (!isAdded() || binding != editorBinding || !editorUid.equals(currentFirebaseUid())) return;
                    if (task.isSuccessful()) {
                        ++profileGeneration;
                        profileLoading = false;
                        accountProfile = task.getResult();
                        profileLoaded = true;
                        profileError = null;
                        renderProfileHeader();
                        dialog.dismiss();
                        Toast.makeText(requireContext(), "Đã lưu khu vực vào tài khoản", Toast.LENGTH_SHORT).show();
                    } else if (dialog.isShowing()) {
                        field.setEnabled(true);
                        city.setEnabled(true);
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                        field.setError(UserProfileRepository.errorMessage(task.getException()));
                        if (UserProfileRepository.isConflict(task.getException())) {
                            needsReload[0] = true;
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText("Tải lại hồ sơ");
                        }
                    }
                });
                return;
            }
            MockDataRepository.saveUserProfile(MockDataRepository.getUserName(), MockDataRepository.getUserEmail(),
                    MockDataRepository.getUserPhone(), MockDataRepository.getUserAddress(), value,
                    MockDataRepository.getUserAvatarUri());
            loadUserProfileHeader();
            dialog.dismiss();
            Toast.makeText(requireContext(), "Đã cập nhật khu vực", Toast.LENGTH_SHORT).show();
        });
    }

    private void hideSoftKeyboard(@Nullable View target) {
        if (!isAdded() || target == null) return;
        InputMethodManager keyboard = (InputMethodManager) requireContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(target.getWindowToken(), 0);
    }

    private void showHelpCenter() {
        String[] labels = {
                "Đăng và quản lý tin",
                "Tìm lại món đồ đã lưu",
                "Tìm đồ thất lạc & phòng trọ",
                "Đăng nhập và xác minh email",
                "Nhắn tin & liên hệ người đăng",
                "Xem lại giới thiệu ứng dụng (Chào mừng đầu phễu)"
        };
        int[] icons = {
                R.drawable.ic_account_box,
                R.drawable.cs_ic_heart,
                R.drawable.cs_ic_search,
                R.drawable.ic_loopi_lock,
                R.drawable.cs_ic_messenger,
                R.drawable.ic_account_help
        };
        String[] titles = {
                "Đăng và quản lý tin",
                "Món đồ đã lưu",
                "Tìm đồ thất lạc & phòng trọ",
                "Tài khoản Loopi",
                "Nhắn tin & liên hệ người đăng"
        };
        String[] bodies = {
                "Chọn Đăng tin ở thanh điều hướng để đăng bài theo đúng loại tin (Đồ cũ, Tặng 0đ, Đồ thất lạc / Của rơi, Phòng trọ). Trong Tin của tôi, chạm vào bài đăng để chỉnh sửa, đánh dấu hoàn tất hoặc xóa tin.",
                "Chạm biểu tượng trái tim trên bất kỳ tin đồ cũ, phòng trọ hoặc đồ thất lạc nào để lưu lại. Chọn Đã lưu ở trang Tài khoản để lọc xem nhanh theo chuyên mục.",
                "Ở màn Khám phá, chọn Thất lạc (lọc Cần tìm đồ / Nhặt được của rơi) hoặc Phòng trọ (lọc Còn phòng / Tìm ở ghép và khung Giá thuê). Tuyệt đối không chuyển khoản đặt cọc hoặc tiền chuộc trước khi gặp trực tiếp.",
                "Mở Đăng nhập & bảo mật để đăng nhập, tạo tài khoản, xác minh email hoặc xóa tài khoản vĩnh viễn khi không còn nhu cầu sử dụng.",
                "Chọn Nhắn tin hoặc Gọi điện trong chi tiết bài đăng để trao đổi trực tiếp. Bạn có thể báo cáo hoặc chặn người đăng vi phạm ngay trong bài đăng hoặc phòng chat."
        };
        List<LoopiBottomSheets.ActionItem> items = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            items.add(LoopiBottomSheets.ActionItem.nav(
                    labels[i],
                    null,
                    icons[i],
                    () -> {
                        if (index == 5) {
                            startActivity(new Intent(requireContext(), OnboardingActivity.class));
                        } else {
                            showInformation(titles[index], bodies[index]);
                        }
                    }));
        }
        showAccountDialog(LoopiBottomSheets.createActions(
                requireContext(), "Trung tâm trợ giúp", "Hướng dẫn sử dụng Loopi nhanh gọn", items, null));
    }

    private String copyAvatarToInternal(Uri sourceUri) {
        File outFile = new File(requireContext().getFilesDir(),
                "avatar_" + UUID.randomUUID() + ".jpg");
        try (InputStream in = requireContext().getContentResolver().openInputStream(sourceUri)) {
            if (in == null) return "";
            try (FileOutputStream out = new FileOutputStream(outFile)) {
                byte[] buf = new byte[8192];
                int r;
                long total = 0;
                while ((r = in.read(buf)) != -1) {
                    total += r;
                    if (total > 15L * 1024 * 1024) {
                        throw new IOException("Avatar exceeds size limit");
                    }
                    out.write(buf, 0, r);
                }
            }
            return Uri.fromFile(outFile).toString();
        } catch (Exception e) {
            if (outFile.exists()) outFile.delete();
            return "";
        }
    }

    private void loadUserProfileHeader() {
        if (binding == null) return;
        String uid = currentFirebaseUid();
        if (!uid.equals(accountProfileUid)) {
            if (accountDialog != null) accountDialog.dismiss();
            ++profileGeneration;
            accountProfileUid = uid;
            accountProfile = null;
            profileLoading = false;
            profileLoaded = false;
            profileError = null;
        }
        if (uid.isEmpty() || profileLoading) {
            renderProfileHeader();
            return;
        }
        profileLoading = true;
        profileError = null;
        long generation = ++profileGeneration;
        renderProfileHeader();
        new UserProfileRepository().load(uid).addOnCompleteListener(task -> {
            if (!isAdded() || binding == null || generation != profileGeneration || !uid.equals(currentFirebaseUid())) return;
            profileLoading = false;
            if (task.isSuccessful()) {
                accountProfile = task.getResult();
                profileLoaded = true;
                profileError = null;
            } else {
                profileError = UserProfileRepository.errorMessage(task.getException());
            }
            renderProfileHeader();
        });
    }

    private void renderProfileHeader() {
        if (binding == null) return;
        FirebaseUser user = new FirebaseAuthGateway(requireContext()).getCurrentUser();
        boolean local = user == null;
        UserProfile profile = !local && user.getUid().equals(accountProfileUid) ? accountProfile : null;
        String name = local ? "Khách truy cập"
                : profile != null ? profile.getDisplayName()
                : user.getDisplayName() != null && !user.getDisplayName().trim().isEmpty() ? user.getDisplayName()
                : user.getEmail() != null && !user.getEmail().isEmpty() ? user.getEmail() : "Tài khoản Loopi";
        String city = local ? "" : profile == null ? "" : profile.getCity();
        binding.tvHeaderUserName.setText(name);
        binding.tvHeaderUserLocation.setText(local
                ? "Chưa đăng nhập tài khoản Loopi"
                : (city == null || city.trim().isEmpty() ? "Chưa thêm khu vực" : city));
        binding.tvAccountLocation.setText(local
                ? "Cần đăng nhập"
                : binding.tvHeaderUserLocation.getText());
        binding.tvAccountIdentityState.setText(local ? "Chế độ Khách · Chạm để đăng nhập"
                : profileError != null ? "Chưa tải được hồ sơ · Chạm để thử lại"
                : profileLoading ? "Đang tải hồ sơ…"
                : profile == null ? "Chưa có hồ sơ · Chạm để bổ sung" : "Hồ sơ tài khoản · Riêng tư");
        binding.tvAccountIdentityState.setContentDescription(profileError == null
                ? binding.tvAccountIdentityState.getText() : profileError + ". Chạm để thử lại");
        binding.btnAccountIdentityState.setContentDescription(binding.tvAccountIdentityState.getContentDescription());
        binding.btnAccountIdentityState.setClickable(true);
        binding.btnAccountIdentityState.setFocusable(true);
        binding.btnAccountIdentityState.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        binding.badgeAvatarEdit.setVisibility(local ? View.GONE : View.VISIBLE);
        binding.btnEditProfileHeader.setVisibility(local ? View.GONE : View.VISIBLE);
        binding.btnLogoutAccount.setText(local ? "Đăng nhập / Tạo tài khoản" : "Đăng xuất");
        binding.btnLogoutAccount.setTextColor(ContextCompat.getColor(
                requireContext(), local ? R.color.loopi_primary : R.color.text_secondary));
        binding.btnLogoutAccount.setTypeface(binding.btnLogoutAccount.getTypeface(),
                local ? Typeface.BOLD : Typeface.NORMAL);
        binding.tvAccountInitials.setText(local ? "K" : initials(name));
        binding.btnPickAvatarSetting.setContentDescription(local
                ? "Đăng nhập để đổi ảnh đại diện" : "Đổi ảnh đại diện của " + name);
        binding.tvPublicProfileSub.setText(local ? "Cần đăng nhập" : "Tường & uy tín");
        binding.tvPublicProfileSub.setTextColor(ContextCompat.getColor(
                requireContext(), local ? R.color.loopi_primary : R.color.text_secondary));
        binding.tvPublicProfileSub.setTypeface(binding.tvPublicProfileSub.getTypeface(),
                local ? Typeface.BOLD : Typeface.NORMAL);
        if (!local && user != null) {
            final String uidForBadge = user.getUid();
            PublicProfileRepository.load(uidForBadge, false).addOnSuccessListener(pub -> {
                if (!isAdded() || binding == null || !uidForBadge.equals(currentFirebaseUid()) || pub == null) return;
                if (pub.getRatingCount() > 0) {
                    binding.tvPublicProfileSub.setText(String.format(Locale.getDefault(),
                            "%.1f ★ (%d)", pub.getAverageRating(), pub.getRatingCount()));
                }
                if ((selectedAvatarUri == null || selectedAvatarUri.isEmpty()) && pub.hasAvatar()) {
                    selectedAvatarUri = pub.getAvatarUrl();
                    applySettingAvatar(selectedAvatarUri);
                    SavedAccountsStore.syncProfileMetadataIfSaved(
                            requireContext(), uidForBadge, user.getEmail(), name, selectedAvatarUri);
                }
            });
        }
        renderModerationAndAlertSummaries();
        renderMyOrdersSummary(local, user == null ? "" : user.getUid());
        FirebaseAuthGateway gateway = new FirebaseAuthGateway(requireContext());
        binding.tvAccountSecuritySummary.setText(user == null ? "Đăng nhập hoặc tạo tài khoản"
                : (user.getEmail() == null ? "Tài khoản Loopi" : user.getEmail()) + " · "
                    + (!gateway.hasPasswordProvider() && gateway.isGoogleSignedIn()
                            ? "Liên kết Google"
                            : (user.isEmailVerified() ? "Email đã xác minh" : "Chưa xác minh email")));
        int unread = local ? 0 : NotificationCenterStore.getUnreadCount(requireContext());
        if (unread > 0) {
            binding.badgeAccountNotifications.setText(unread > 99 ? "99+" : String.valueOf(unread));
            binding.badgeAccountNotifications.setVisibility(View.VISIBLE);
        } else {
            binding.badgeAccountNotifications.setVisibility(View.GONE);
        }
        binding.btnAccountNotifications.setContentDescription(local
                ? "Đăng nhập để xem thông báo"
                : (unread == 0 ? "Thông báo" : "Thông báo, " + unread + " chưa đọc"));
        selectedAvatarUri = local ? "" : ProfileAvatarStore.get(requireContext());
        applySettingAvatar(selectedAvatarUri);
        if (!local && user != null) {
            SavedAccountsStore.syncProfileMetadataIfSaved(
                    requireContext(), user.getUid(), user.getEmail(), name, selectedAvatarUri);
        }
    }

    private void applySettingAvatar(@Nullable String avatarSource) {
        if (binding == null) return;
        boolean hasAvatar = avatarSource != null && !avatarSource.isEmpty();
        Glide.with(this).clear(binding.ivSettingAvatar);
        binding.ivSettingAvatar.setImageDrawable(null);
        binding.ivSettingAvatar.setVisibility(hasAvatar ? View.INVISIBLE : View.GONE);
        binding.tvAccountInitials.setVisibility(View.VISIBLE);
        if (hasAvatar) {
            final FragmentSettingBinding currentBinding = binding;
            final String expectedUri = avatarSource;
            Glide.with(this)
                    .load(avatarSource)
                    .centerCrop()
                    .listener(new RequestListener<Drawable>() {
                        @Override
                        public boolean onLoadFailed(@Nullable GlideException e,
                                                    Object model,
                                                    Target<Drawable> target,
                                                    boolean isFirstResource) {
                            if (binding == currentBinding && expectedUri.equals(selectedAvatarUri)) {
                                currentBinding.ivSettingAvatar.setVisibility(View.GONE);
                                currentBinding.tvAccountInitials.setVisibility(View.VISIBLE);
                            }
                            return true;
                        }

                        @Override
                        public boolean onResourceReady(Drawable resource,
                                                       Object model,
                                                       Target<Drawable> target,
                                                       DataSource dataSource,
                                                       boolean isFirstResource) {
                            if (binding == currentBinding && expectedUri.equals(selectedAvatarUri)) {
                                currentBinding.ivSettingAvatar.setVisibility(View.VISIBLE);
                                currentBinding.tvAccountInitials.setVisibility(View.GONE);
                            }
                            return false;
                        }
                    })
                    .into(binding.ivSettingAvatar);
        }
    }

    private void refreshMyPosts() {
        if (binding == null) return;
        String uid = currentFirebaseUid();
        if (!uid.equals(remoteLoadedUid)) {
            remoteMyPosts = new ArrayList<>();
            remoteLoadedUid = uid;
            remoteLoadedAt = 0L;
        }
        renderMyPosts();
        loadRemoteMyPosts();
    }

    private String currentFirebaseUid() {
        if (!isAdded()) return "";
        FirebaseUser user = new FirebaseAuthGateway(requireContext()).getCurrentUser();
        return user == null ? "" : user.getUid();
    }

    private void renderMyPosts() {
        if (binding == null) return;
        // The owned query returns only its first page. Keep older local copies here;
        // absence from that page is not evidence that a listing was removed.
        List<PostItem> allMyPosts = MarketplaceListingRepository.mergeWithLocal(
                MockDataRepository.getMyPosts(), remoteMyPosts);

        int totalViews = 0;
        int vipCount = 0;
        List<PostItem> filtered = new ArrayList<>();

        for (PostItem p : allMyPosts) {
            totalViews += p.getViewCount();
            if (p.isVipPost()) vipCount++;

            String normalizedStatus = ListingText.normalize(p.getStatusTag());
            boolean isCompleted = normalizedStatus.contains("da ") || normalizedStatus.contains("dong");
            if (selectedMyPostFilter == 1 && isCompleted) continue;
            if (selectedMyPostFilter == 2 && !p.isVipPost()) continue;
            if (selectedMyPostFilter == 3 && !isCompleted) continue;
            filtered.add(p);
        }

        boolean guest = currentFirebaseUid().isEmpty();
        if (guest) {
            binding.tvAccountPostCount.setText("Cần đăng nhập");
            binding.tvAccountPostCount.setVisibility(View.VISIBLE);
            binding.tvSavedCountBadgeMenu.setText("Cần đăng nhập");
            binding.tvSavedCountBadgeMenu.setVisibility(View.VISIBLE);
            binding.shortcutMyPosts.setContentDescription("Tin của tôi, cần đăng nhập");
            binding.statBoxSaved.setContentDescription("Đã lưu, cần đăng nhập");
            return;
        }
        int savedCount = MockDataRepository.getSavedPostIds().size();
        binding.tvAccountPostCount.setText(allMyPosts.size() + " tin đăng");
        binding.tvAccountPostCount.setVisibility(View.VISIBLE);
        binding.tvSavedCountBadgeMenu.setText(savedCount + " tin lưu");
        binding.tvSavedCountBadgeMenu.setVisibility(View.VISIBLE);
        binding.shortcutMyPosts.setContentDescription("Tin của tôi, " + allMyPosts.size() + " tin");
        binding.statBoxSaved.setContentDescription("Đã lưu, " + savedCount + " tin");
        if (postsBinding == null || myPostsAdapter == null) return;
        myPostsAdapter.updateList(filtered);
        postsBinding.tvMyPostsHeader.setText("Tin của tôi (" + allMyPosts.size() + ")");
        postsBinding.tvEmptyMyPosts.setText(remoteLoadFailed
                ? "Chưa tải được tin của bạn. Kiểm tra kết nối rồi thử lại."
                : "Chưa có tin trong mục này.");
        boolean showEmpty = filtered.isEmpty() && !remotePostsLoading;
        postsBinding.layoutEmptyMyPosts.setVisibility(showEmpty ? View.VISIBLE : View.GONE);
        postsBinding.tvEmptyMyPosts.setVisibility(showEmpty ? View.VISIBLE : View.GONE);
        postsBinding.rvMyPosts.setVisibility(filtered.isEmpty() ? View.GONE : View.VISIBLE);
        postsBinding.tvAccountPostsLoading.setVisibility(remotePostsLoading ? View.VISIBLE : View.GONE);
        postsBinding.btnRetryAccountPosts.setVisibility(remoteLoadFailed ? View.VISIBLE : View.GONE);
        postsBinding.tvMyPostsStatsSummary.setText(
                totalViews + " lượt xem • " + vipCount + " tin nổi bật • Chạm vào bài để quản lý");
    }

    private void loadRemoteMyPosts() {
        if (!isAdded() || binding == null) return;
        FirebaseUser user = new FirebaseAuthGateway(requireContext()).getCurrentUser();
        if (user == null) {
            remoteMyPosts = new ArrayList<>();
            remoteLoadedUid = "";
            remoteLoadedAt = 0;
            remoteLoadingUid = "";
            remotePostsLoading = false;
            remoteLoadFailed = false;
            renderMyPosts();
            return;
        }

        String uid = user.getUid();
        if (!uid.equals(remoteLoadedUid)) {
            remoteMyPosts = new ArrayList<>();
            remoteLoadedUid = uid;
            remoteLoadedAt = 0L;
        }
        if (uid.equals(remoteLoadingUid)) return;
        if (remoteLoadedAt > 0L && System.currentTimeMillis() - remoteLoadedAt < 30_000L) return;

        remotePostsLoading = true;
        remoteLoadingUid = uid;
        renderMyPosts();
        new MarketplaceListingRepository().loadOwnedListings(uid)
                .addOnSuccessListener(posts -> {
                    if (uid.equals(remoteLoadingUid)) {
                        remotePostsLoading = false;
                        remoteLoadingUid = "";
                    }
                    if (!uid.equals(currentFirebaseUid())) return;
                    remoteLoadedUid = uid;
                    remoteLoadedAt = System.currentTimeMillis();
                    remoteLoadFailed = false;
                    if (!remoteMutationPending && marketplaceMessage != null) marketplaceMessage.dismiss();
                    remoteMyPosts = new ArrayList<>(posts);
                    if (isAdded() && binding != null) renderMyPosts();
                })
                .addOnFailureListener(error -> {
                    if (uid.equals(remoteLoadingUid)) {
                        remotePostsLoading = false;
                        remoteLoadingUid = "";
                    }
                    if (!uid.equals(currentFirebaseUid())) return;
                    remoteLoadedAt = 0;
                    remoteLoadFailed = true;
                    Log.w("SettingFragment", "Could not refresh seller listings", error);
                    if (isAdded() && binding != null) {
                        renderMyPosts();
                        if (!remoteMutationPending && postsDialog != null && postsDialog.isShowing()) {
                            showMarketplaceRetry(
                                    "Chưa tải được tin mới. Nội dung đã có vẫn được giữ.", this::loadRemoteMyPosts);
                        }
                    }
                });
    }

    private void showManagePostDialog(PostItem post) {
        if (!isAdded() || binding == null) return;
        if (remoteMutationPending) {
            Toast.makeText(requireContext(), "Đang xử lý tin đăng. Vui lòng chờ.", Toast.LENGTH_SHORT).show();
            return;
        }
        String completedLabel;
        switch (post.getPostType()) {
            case THAT_LAC:
            case NHAT_DUOC:
                completedLabel = "Đã tìm thấy";
                break;
            case NHA_TRO:
                completedLabel = "Đã cho thuê";
                break;
            case TANG_DO:
                completedLabel = "Đã tặng xong";
                break;
            case DO_CU:
            default:
                completedLabel = "Đã bán / Đã pass";
                break;
        }

        if (managePostDialog != null) managePostDialog.dismiss();
        SheetManagePostBinding actions = SheetManagePostBinding.inflate(getLayoutInflater());
        BottomSheetDialog dialog = new BottomSheetDialog(requireContext());
        managePostDialog = dialog;
        actions.getRoot().setClipToOutline(true);
        ViewCompat.setAccessibilityHeading(actions.tvManagePostHeader, true);
        dialog.setContentView(actions.getRoot());
        LoopiBottomSheets.configureExpanded(dialog);
        actions.tvManagePostTitle.setText(post.getTitle());
        actions.tvManagePostMeta.setText(PostAdapter.formatCardPrice(post) + " · " + post.getViewCount() + " lượt xem");
        actions.tvManageCompleteHint.setText(completedLabel);
        Glide.with(this).load(post.getImageUris().isEmpty() ? post.getImageResId() : Uri.parse(post.getImageUris().get(0)))
                .placeholder(post.getImageResId()).error(post.getImageResId()).centerCrop().into(actions.ivManagePostPhoto);
        actions.btnCloseManagePost.setOnClickListener(v -> dialog.dismiss());
        actions.btnManageViewPost.setOnClickListener(v -> {
            dialog.dismiss();
            startActivity(new Intent(requireContext(), ProductDetailsActivity.class).putExtra("POST_ITEM", post));
        });
        actions.btnManageEditPost.setOnClickListener(v -> {
            dialog.dismiss();
            startActivity(new Intent(requireContext(), CreatePostActivity.class)
                    .putExtra("EDIT_POST_ID", post.getId()).putExtra("EDIT_POST_ITEM", post));
        });
        actions.btnManageBoostPost.setVisibility(post.isCloudBacked() ? View.GONE : View.VISIBLE);
        actions.btnManageBoostPost.setOnClickListener(v -> {
            dialog.dismiss();
            MockDataRepository.boostPostToTop(post.getId());
            refreshMyPosts();
            Toast.makeText(requireContext(), "Đã đưa tin lên đầu danh sách của bạn", Toast.LENGTH_SHORT).show();
        });
        String normalizedStatus = ListingText.normalize(post.getStatusTag());
        boolean removedByAdmin = MarketplaceListingRepository.TAG_REMOVED_VIOLATION.equals(post.getStatusTag());
        boolean rejectedByGroup = post.isGroupRejectedFromGroup();
        boolean alreadyClosed = removedByAdmin || rejectedByGroup || normalizedStatus.contains("da ") || normalizedStatus.contains("dong");
        actions.btnManageEditPost.setVisibility(removedByAdmin ? View.GONE : View.VISIBLE);
        actions.btnManageCompletePost.setVisibility(alreadyClosed ? View.GONE : View.VISIBLE);
        actions.btnManageCompletePost.setOnClickListener(v -> {
            dialog.dismiss();
            if (post.isCloudBacked()) markRemotePostCompleted(post, completedLabel);
            else {
                MockDataRepository.updatePostStatus(post.getId(), completedLabel, COLOR_POST_CLOSED);
                refreshMyPosts();
                Toast.makeText(requireContext(), "Đã cập nhật trạng thái: " + completedLabel, Toast.LENGTH_SHORT).show();
            }
        });
        actions.btnManageDeletePost.setOnClickListener(v -> {
            dialog.dismiss();
            confirmDeletePost(post);
        });
        dialog.setOnDismissListener(ignored -> {
            if (managePostDialog == dialog) managePostDialog = null;
        });
        dialog.show();
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    private void confirmDeletePost(PostItem post) {
        if (!isAdded()) return;
        showAccountDialog(LoopiDialogs.destructive(requireContext())
                .setTitle("Xác nhận xóa bài đăng")
                .setMessage("Bạn có chắc chắn muốn xóa bài đăng \"" + post.getTitle() + "\" không?")
                .setPositiveButton("Xóa", (d, w) -> {
                    if (!isAdded()) return;
                    if (post.isCloudBacked()) {
                        if (!beginRemoteMutation(post, "Đang xóa tin…")) return;
                        new MarketplaceListingRepository().deleteListing(post.getId())
                                .addOnSuccessListener(ignored -> {
                                    endRemoteMutation();
                                    MockDataRepository.deletePost(post.getId());
                                    remoteMyPosts.removeIf(item -> item.getId().equals(post.getId()));
                                    if (isAdded() && binding != null) renderMyPosts();
                                    Context context = getContext();
                                    if (context != null) {
                                        Toast.makeText(context, "Đã xóa bài đăng", Toast.LENGTH_SHORT).show();
                                    }
                                    cleanupRetiredPhotos(true);
                                })
                                .addOnFailureListener(error -> {
                                    endRemoteMutation();
                                    showMarketplaceRetry("Chưa thể xóa tin. Kiểm tra kết nối rồi thử lại.",
                                            () -> showManagePostDialog(post));
                                });
                        return;
                    }
                    MockDataRepository.deletePost(post.getId());
                    refreshMyPosts();
                    Toast.makeText(requireContext(), "Đã xóa bài đăng", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Hủy", null).create());
    }

    private void markRemotePostCompleted(PostItem post, String completedLabel) {
        if (!beginRemoteMutation(post, "Đang cập nhật trạng thái tin…")) return;
        new MarketplaceListingRepository().updateStatus(post.getId(), "SOLD")
                .addOnSuccessListener(ignored -> {
                    endRemoteMutation();
                    post.setStatus(completedLabel, COLOR_POST_CLOSED);
                    MockDataRepository.updatePostStatus(post.getId(), completedLabel, COLOR_POST_CLOSED);
                    if (isAdded() && binding != null) renderMyPosts();
                    Context context = getContext();
                    if (context != null) Toast.makeText(context,
                            "Đã cập nhật trạng thái: " + completedLabel, Toast.LENGTH_SHORT).show();
                })
                .addOnFailureListener(error -> {
                    endRemoteMutation();
                    showMarketplaceRetry("Chưa thể cập nhật tin. Kiểm tra kết nối rồi thử lại.",
                            () -> showManagePostDialog(post));
                });
    }

    private void cleanupRetiredPhotos(boolean force) {
        if (photoCleanupRunning || getContext() == null) return;
        FirebaseApp app = FirebaseApp.getInstance();
        FirebaseUser user = FirebaseAuth.getInstance(app).getCurrentUser();
        if (user == null) return;
        long now = System.currentTimeMillis();
        if (!force && now - lastPhotoCleanupAt < 5 * 60_000L) return;
        CloudinaryPhotoConfig config = CloudinaryPhotoConfig.from(requireContext());
        if (!config.isReady() || !config.matchesFirebaseProject(app.getOptions().getProjectId())) return;
        photoCleanupRunning = true;
        lastPhotoCleanupAt = now;
        new CloudinaryPhotoRepository(requireContext(), app, config).cleanup(user.getUid())
                .addOnCompleteListener(task -> photoCleanupRunning = false)
                .addOnFailureListener(error -> Log.i("SettingFragment",
                        "Photo cleanup will retry on the next account visit", error));
    }

    private boolean beginRemoteMutation(PostItem post, String message) {
        if (remoteMutationPending || binding == null || !isAdded()) return false;
        if (!currentFirebaseUid().equals(post.getSellerUid())) {
            Toast.makeText(requireContext(), "Vui lòng đăng nhập đúng tài khoản người đăng tin.", Toast.LENGTH_LONG).show();
            return false;
        }
        remoteMutationPending = true;
        if (marketplaceMessage != null) marketplaceMessage.dismiss();
        marketplaceMessage = Snackbar.make(messageHost(), message, Snackbar.LENGTH_INDEFINITE);
        anchorMarketplaceMessage();
        marketplaceMessage.show();
        return true;
    }

    private void endRemoteMutation() {
        remoteMutationPending = false;
        if (marketplaceMessage != null) marketplaceMessage.dismiss();
    }

    private void showMarketplaceRetry(String message, Runnable retry) {
        if (binding == null || !isAdded() || !isResumed() || isHidden()) return;
        if (marketplaceMessage != null) marketplaceMessage.dismiss();
        marketplaceMessage = Snackbar.make(messageHost(), message, Snackbar.LENGTH_INDEFINITE)
                .setAction("Thử lại", view -> retry.run());
        anchorMarketplaceMessage();
        marketplaceMessage.show();
    }

    private View messageHost() {
        return postsBinding != null && postsDialog != null && postsDialog.isShowing()
                ? postsBinding.getRoot() : binding.getRoot();
    }

    private void anchorMarketplaceMessage() {
        if (postsDialog != null && postsDialog.isShowing()) return;
        View navigation = requireActivity().findViewById(R.id.bottomBarContainer);
        if (navigation != null) marketplaceMessage.setAnchorView(navigation);
    }

    @Override
    public void onStart() {
        super.onStart();
        profileAuthListener = auth -> {
            if (binding != null) {
                loadUserProfileHeader();
                refreshAdminPanel();
            }
        };
        FirebaseAuth.getInstance().addAuthStateListener(profileAuthListener);
    }

    @Override
    public void onStop() {
        if (profileAuthListener != null) FirebaseAuth.getInstance().removeAuthStateListener(profileAuthListener);
        profileAuthListener = null;
        ++profileGeneration;
        profileLoading = false;
        super.onStop();
    }

    @Override
    public void onResume() {
        super.onResume();
        loadUserProfileHeader();
        refreshMyPosts();
        refreshAdminPanel();
        if (restorePostsSheet) {
            restorePostsSheet = false;
            showMyPosts();
        }
    }

    private void refreshAdminPanel() {
        if (binding == null || !isAdded()) return;
        String uid = currentFirebaseUid();
        if (uid.isEmpty()) {
            setAdminPanelVisible(false);
            return;
        }
        AdminModerationRepository repo = new AdminModerationRepository();
        repo.isCurrentUserAdmin(false).addOnCompleteListener(task -> {
            if (binding == null || !isAdded() || !uid.equals(currentFirebaseUid())) return;
            boolean isAdmin = task.isSuccessful() && Boolean.TRUE.equals(task.getResult());
            setAdminPanelVisible(isAdmin);
            if (!isAdmin) return;
            AccountAdminPanelBinding panel = adminPanel;
            repo.loadDashboard().addOnSuccessListener(snapshot -> {
                if (adminPanel != panel || !isAdded() || !uid.equals(currentFirebaseUid())) return;
                String activeListings = getResources().getQuantityString(R.plurals.account_admin_active_listing_count,
                        snapshot.activeListingCount, snapshot.activeListingCount);
                panel.tvAdminModerationSummary.setText(snapshot.openReportCount > 0
                        ? getResources().getQuantityString(R.plurals.account_admin_pending_summary,
                                snapshot.openReportCount, snapshot.openReportCount, activeListings)
                        : getString(R.string.account_admin_clear_summary, activeListings));
            });
        });
    }

    private void setAdminPanelVisible(boolean visible) {
        if (adminPanel == null) {
            if (!visible) return;
            adminPanel = AccountAdminPanelBinding.bind(binding.accountAdminPanelStub.inflate());
            ViewCompat.setAccessibilityHeading(adminPanel.tvAccountAdminHeading, true);
            adminPanel.layoutAdminActions.setClipToOutline(true);
            adminPanel.menuAdminModeration.setOnClickListener(v ->
                    startActivity(new Intent(requireContext(), AdminModerationActivity.class)));
        }
        adminPanel.getRoot().setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onPause() {
        if (marketplaceMessage != null) {
            marketplaceMessage.dismiss();
            marketplaceMessage = null;
        }
        super.onPause();
    }

    private void renderModerationAndAlertSummaries() {
        if (binding == null || !isAdded()) return;
        if (currentFirebaseUid().isEmpty()) {
            binding.tvAccountNotificationSummary.setText("Cần đăng nhập để nhận thông báo");
        } else {
            String alertKw = MockDataRepository.getAlertKeyword();
            String alertArea = MockDataRepository.getAlertArea();
            if (alertKw != null && !alertKw.trim().isEmpty()) {
                binding.tvAccountNotificationSummary.setText(
                        "Đang bật cảnh báo: \"" + alertKw.trim() + "\" · " + alertArea);
            } else {
                binding.tvAccountNotificationSummary.setText("Nhận thông báo & cảnh báo tìm kiếm");
            }
        }

        int blockedCount = UgcModerationStore.blockedUsers(requireContext()).size();
        int reportedCount = UgcModerationStore.reportedCount(requireContext());
        int kwCount = UgcModerationStore.blockedKeywords(requireContext()).size();
        if (blockedCount == 0 && reportedCount == 0 && kwCount == 0) {
            binding.tvBlockedModerationSummary.setText("Chưa chặn tài khoản, từ khóa hay ẩn bài nào");
        } else {
            List<String> parts = new ArrayList<>();
            if (blockedCount > 0) parts.add("Chặn " + blockedCount + " người");
            if (kwCount > 0) parts.add("Lọc " + kwCount + " từ khóa");
            if (reportedCount > 0) parts.add("Ẩn " + reportedCount + " tin");
            binding.tvBlockedModerationSummary.setText(TextUtils.join(" · ", parts));
        }
    }

    private void showBlockedModerationDialog() {
        List<UgcModerationStore.BlockedEntry> blocked = UgcModerationStore.blockedUsers(requireContext());
        List<String> keywords = UgcModerationStore.blockedKeywords(requireContext());
        int reported = UgcModerationStore.reportedCount(requireContext());

        List<LoopiBottomSheets.ActionItem> items = new ArrayList<>();
        items.add(LoopiBottomSheets.ActionItem.standard(
                "Thêm từ khóa muốn ẩn khỏi bảng tin",
                "Tự động lọc bài đăng có chứa từ khóa này",
                R.drawable.cs_ic_plus_box,
                this::promptAddBlockedKeyword));
        for (String kw : keywords) {
            items.add(LoopiBottomSheets.ActionItem.danger(
                    "Xóa từ khóa lọc: \"" + kw + "\"",
                    "Hiển thị lại các bài có chứa từ khóa này",
                    R.drawable.ic_form_delete,
                    () -> {
                        UgcModerationStore.removeBlockedKeyword(requireContext(), kw);
                        Toast.makeText(requireContext(), "Đã xóa từ khóa \"" + kw + "\"", Toast.LENGTH_SHORT).show();
                        renderModerationAndAlertSummaries();
                    }));
        }
        for (UgcModerationStore.BlockedEntry entry : blocked) {
            items.add(LoopiBottomSheets.ActionItem.standard(
                    "Bỏ chặn: " + entry.displayName,
                    "Cho phép hiển thị lại bài đăng và tin nhắn",
                    R.drawable.cs_ic_user,
                    () -> {
                        UgcModerationStore.unblockUser(requireContext(), entry.key);
                        Toast.makeText(requireContext(), "Đã bỏ chặn " + entry.displayName, Toast.LENGTH_SHORT).show();
                        renderModerationAndAlertSummaries();
                    }));
        }
        if (reported > 0) {
            items.add(LoopiBottomSheets.ActionItem.standard(
                    "Khôi phục " + reported + " bài đăng đã báo cáo",
                    "Hiển thị lại các tin đã tạm ẩn sau khi báo cáo",
                    R.drawable.ic_form_check,
                    () -> {
                        UgcModerationStore.restoreReportedPosts(requireContext());
                        Toast.makeText(requireContext(), "Đã khôi phục các bài đăng đã ẩn", Toast.LENGTH_SHORT).show();
                        renderModerationAndAlertSummaries();
                    }));
        }
        showAccountDialog(LoopiBottomSheets.createActions(
                requireContext(), "Bộ lọc từ khóa & Tài khoản đã ẩn",
                "Quản lý nội dung và tài khoản bạn đã ẩn", items, null));
    }

    private void promptAddBlockedKeyword() {
        float density = getResources().getDisplayMetrics().density;
        int pad = Math.round(20 * density);
        float cornerRadius = 12f * density;
        ContextThemeWrapper dialogContext = new ContextThemeWrapper(requireContext(), R.style.ThemeOverlay_Loopi_Dialog);
        LinearLayout box = new LinearLayout(dialogContext);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        TextInputLayout field = new TextInputLayout(dialogContext);
        field.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        field.setBoxCornerRadii(cornerRadius, cornerRadius, cornerRadius, cornerRadius);
        field.setHint("Từ khóa cần ẩn (VD: sim số đẹp, vay vốn…)");
        EditText input = new TextInputEditText(field.getContext());
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setTextSize(14.5f);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                field.setError(null);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        input.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            hideSoftKeyboard(view);
            view.clearFocus();
            return true;
        });
        field.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(field);
        AlertDialog dialog = LoopiDialogs.builder(requireContext())
                .setTitle("Ẩn bài chứa từ khóa")
                .setMessage("Những bài có tiêu đề hoặc mô tả chứa từ khóa này sẽ tự động ẩn khỏi Bảng tin và Khám phá của bạn.")
                .setView(box)
                .setPositiveButton("Lưu từ khóa", null)
                .setNegativeButton("Hủy", null)
                .create();
        showAccountDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String kw = input.getText() == null ? "" : input.getText().toString().trim();
            if (kw.length() < 2) {
                field.setError("Nhập từ khóa ít nhất 2 ký tự");
                input.requestFocus();
                return;
            }
            hideSoftKeyboard(input);
            UgcModerationStore.addBlockedKeyword(requireContext(), kw);
            renderModerationAndAlertSummaries();
            dialog.dismiss();
            Toast.makeText(requireContext(), "Đã thêm từ khóa lọc: \"" + kw + "\"", Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        state.putString("avatar_picker_uid", avatarPickerUid);
        state.putInt("account_post_filter", selectedMyPostFilter);
        state.putBoolean("account_posts_open", postsDialog != null && postsDialog.isShowing());
        super.onSaveInstanceState(state);
    }

    @Override
    public void onDestroyView() {
        if (profileAuthListener != null) {
            FirebaseAuth.getInstance().removeAuthStateListener(profileAuthListener);
            profileAuthListener = null;
        }
        ++profileGeneration;
        profileLoading = false;
        if (marketplaceMessage != null) {
            marketplaceMessage.dismiss();
            marketplaceMessage = null;
        }
        if (managePostDialog != null) {
            managePostDialog.setOnDismissListener(null);
            managePostDialog.dismiss();
            managePostDialog = null;
        }
        if (postsDialog != null) {
            postsDialog.setOnDismissListener(null);
            if (postsBinding != null) postsBinding.rvMyPosts.setAdapter(null);
            postsDialog.dismiss();
            postsDialog = null;
            postsBinding = null;
        }
        if (ordersDialog != null) {
            ordersDialog.setOnDismissListener(null);
            if (ordersBinding != null) ordersBinding.rvMyOrders.setAdapter(null);
            ordersDialog.dismiss();
            ordersDialog = null;
            ordersBinding = null;
        }
        myOrdersAdapter = null;
        if (accountDialog != null) {
            accountDialog.setOnDismissListener(null);
            accountDialog.dismiss();
            accountDialog = null;
        }
        myPostsAdapter = null;
        super.onDestroyView();
        adminPanel = null;
        binding = null;
    }

    private void renderMyOrdersSummary(boolean isGuest, @NonNull String uid) {
        if (binding == null) return;
        if (isGuest || uid.trim().isEmpty()) {
            binding.tvMyOrdersSummary.setText("Cần đăng nhập");
            binding.tvMyOrdersSummary.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.loopi_primary));
            return;
        }
        int active = P2pOrderStore.countActive(requireContext(), uid);
        int total = P2pOrderStore.countAll(requireContext(), uid);
        if (total == 0) {
            binding.tvMyOrdersSummary.setText("Chưa có đơn hàng nào");
            binding.tvMyOrdersSummary.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.fb_text_secondary));
        } else if (active > 0) {
            binding.tvMyOrdersSummary.setText(active + " đơn đang giao dịch · " + total + " tổng");
            binding.tvMyOrdersSummary.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.loopi_primary));
        } else {
            binding.tvMyOrdersSummary.setText(total + " đơn hàng đã lưu");
            binding.tvMyOrdersSummary.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.fb_text_secondary));
        }
    }

    private void showMyOrdersSheet() {
        if (binding == null || (ordersDialog != null && ordersDialog.isShowing())) return;
        ordersBinding = SheetMyOrdersBinding.inflate(getLayoutInflater());
        ordersDialog = new BottomSheetDialog(requireContext());
        ordersBinding.getRoot().setClipToOutline(true);
        ViewCompat.setAccessibilityHeading(ordersBinding.tvMyOrdersHeader, true);
        ordersDialog.setContentView(ordersBinding.getRoot());
        LoopiBottomSheets.configureExpanded(ordersDialog);

        ordersBinding.rvMyOrders.setLayoutManager(new LinearLayoutManager(requireContext()));
        myOrdersAdapter = new P2pOrderAdapter(new ArrayList<>(), record -> {
            if (ordersDialog != null) ordersDialog.dismiss();
            openOrderChat(record);
        });
        ordersBinding.rvMyOrders.setAdapter(myOrdersAdapter);
        ordersBinding.btnCloseMyOrders.setOnClickListener(v -> ordersDialog.dismiss());

        setupMyOrdersFilterChips();
        SheetMyOrdersBinding displayed = ordersBinding;
        ordersDialog.setOnDismissListener(d -> {
            displayed.rvMyOrders.setAdapter(null);
            if (ordersBinding == displayed) {
                ordersBinding = null;
                myOrdersAdapter = null;
                ordersDialog = null;
            }
        });
        ordersDialog.show();
        View sheetSurface = ordersDialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheetSurface != null) sheetSurface.setBackgroundColor(Color.TRANSPARENT);
        ordersDialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        refreshMyOrdersList();
    }

    private void setupMyOrdersFilterChips() {
        if (ordersBinding == null) return;
        TextView[] chips = myOrdersFilterChips();
        for (int i = 0; i < chips.length; i++) {
            final int idx = i;
            chips[i].setOnClickListener(v -> {
                selectedOrderFilter = idx;
                updateMyOrdersFilterChipStyles();
                refreshMyOrdersList();
            });
        }
        updateMyOrdersFilterChipStyles();
    }

    private void updateMyOrdersFilterChipStyles() {
        if (ordersBinding == null || !isAdded()) return;
        TextView[] chips = myOrdersFilterChips();
        int activeColor = ContextCompat.getColor(requireContext(), R.color.loopi_primary);
        int idleColor = ContextCompat.getColor(requireContext(), R.color.fb_text_primary);
        for (int i = 0; i < chips.length; i++) {
            boolean active = i == selectedOrderFilter;
            chips[i].setSelected(active);
            chips[i].setTextColor(active ? activeColor : idleColor);
        }
    }

    private TextView[] myOrdersFilterChips() {
        return new TextView[]{
                ordersBinding.chipOrdersAll,
                ordersBinding.chipOrdersBuying,
                ordersBinding.chipOrdersSelling
        };
    }

    private void refreshMyOrdersList() {
        if (ordersBinding == null || myOrdersAdapter == null) return;
        String uid = currentFirebaseUid();
        List<P2pOrderRecord> all = P2pOrderStore.loadAll(requireContext(), uid);
        List<P2pOrderRecord> filtered = new ArrayList<>();
        for (P2pOrderRecord record : all) {
            if (selectedOrderFilter == 1 && record.role != P2pOrderRecord.Role.BUYER) continue;
            if (selectedOrderFilter == 2 && record.role != P2pOrderRecord.Role.SELLER) continue;
            filtered.add(record);
        }
        myOrdersAdapter.updateItems(filtered);
        boolean empty = filtered.isEmpty();
        ordersBinding.rvMyOrders.setVisibility(empty ? View.GONE : View.VISIBLE);
        ordersBinding.layoutEmptyMyOrders.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) {
            if (selectedOrderFilter == 1) {
                ordersBinding.tvEmptyOrdersTitle.setText("Chưa có đơn mua nào");
                ordersBinding.tvEmptyOrdersBody.setText("Bấm \"Đặt mua\" hoặc \"Xin nhận\" trên bài đăng để gửi đề nghị cho người bán.");
            } else if (selectedOrderFilter == 2) {
                ordersBinding.tvEmptyOrdersTitle.setText("Chưa có đơn bán nào");
                ordersBinding.tvEmptyOrdersBody.setText("Khi người mua gửi đề nghị đặt mua món đồ bạn đăng, đơn sẽ hiện tại đây.");
            } else {
                ordersBinding.tvEmptyOrdersTitle.setText("Chưa có đơn hàng nào");
                ordersBinding.tvEmptyOrdersBody.setText("Khi bạn gửi đề nghị đặt mua hoặc người mua đặt món đồ của bạn, đơn sẽ hiển thị tại đây.");
            }
        }
    }

    private void openOrderChat(@NonNull P2pOrderRecord record) {
        PostItem post = null;
        if (!record.cloudBacked) {
            for (PostItem candidate : MockDataRepository.getAllPosts()) {
                if (candidate != null && record.postId.equals(candidate.getId())) {
                    post = candidate;
                    break;
                }
            }
        }
        if (post == null) {
            List<String> photos = new ArrayList<>();
            if (!record.listingPhotoUrl.isEmpty()) photos.add(record.listingPhotoUrl);
            boolean owned = record.role == P2pOrderRecord.Role.SELLER;
            post = new PostItem(
                    record.postId,
                    record.listingTitle.isEmpty() ? "Tin đăng Loopi" : record.listingTitle,
                    "",
                    record.priceText,
                    "",
                    record.address,
                    "",
                    record.status.getLabel(),
                    ContextCompat.getColor(requireContext(), R.color.loopi_primary),
                    record.listingPhotoResId,
                    record.postType,
                    record.peerPhone,
                    record.peerName,
                    owned,
                    photos,
                    1.0f
            );
            if (record.cloudBacked) {
                String sellerUid = owned ? currentFirebaseUid() : record.peerUid;
                if (sellerUid != null && !sellerUid.isEmpty()) {
                    post.markCloudBacked(sellerUid);
                }
            }
        }
        Intent intent = new Intent(requireContext(), ChatDetailActivity.class);
        intent.putExtra("POST_ITEM", post);
        if (!record.roomId.isEmpty()) {
            intent.putExtra(ChatDetailActivity.EXTRA_ROOM_ID, record.roomId);
        }
        startActivity(intent);
    }
}
