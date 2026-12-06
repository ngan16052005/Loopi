package com.campus.share.ui.profile;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.campus.share.R;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.AdminModerationRepository;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.PublicProfileRepository;
import com.campus.share.data.SocialCommunityRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.data.UserProfileRepository;
import com.campus.share.databinding.ActivityUserProfileBinding;
import com.campus.share.model.PostItem;
import com.campus.share.model.PublicProfile;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.common.LoopiBottomSheets;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.ui.common.PostAdapter;
import com.campus.share.ui.common.SkeletonHelper;
import com.campus.share.ui.common.SocialFeedAdapter;
import com.campus.share.ui.groups.GroupDetailActivity;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.UiSupport;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Public Facebook-style Personal Wall showing a member's Cloud timeline posts
 * (or local fallback in Guest offline preview).
 */
public class UserProfileActivity extends AppCompatActivity implements SocialFeedAdapter.Listener {

    private ActivityUserProfileBinding binding;
    private String sellerName = "Thành viên Loopi";
    private String sellerPhone = "";
    private String sellerUid = "";
    private boolean cloudWallMode;

    private PostAdapter localGridAdapter;
    private SocialFeedAdapter cloudWallAdapter;
    private SocialCommunityRepository socialRepository;
    private List<PostItem> wallPosts = new ArrayList<>();
    private PublicProfile cloudPublicProfile;
    private boolean wallLoading;
    private boolean wallLoaded;
    private boolean wallLoadFailed;
    private boolean loadingMorePosts;
    private boolean hasMorePosts;
    private boolean wallFilterOnlyActive;
    private String wallSearchQuery = "";
    private DocumentSnapshot wallCursor;
    private int wallGeneration;
    private Dialog activeDialog;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MockDataRepository.init(this);
        binding = ActivityUserProfileBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        socialRepository = new SocialCommunityRepository();

        if (savedInstanceState != null) {
            wallFilterOnlyActive = savedInstanceState.getBoolean("wall_filter_only_active", false);
            wallSearchQuery = savedInstanceState.getString("wall_search_query", "");
        }

        String extraName = getIntent().getStringExtra("SELLER_NAME");
        String extraPhone = getIntent().getStringExtra("SELLER_PHONE");
        String extraUid = getIntent().getStringExtra("SELLER_UID");
        if (extraName != null && !extraName.trim().isEmpty()) sellerName = extraName.trim();
        if (extraPhone != null && !extraPhone.trim().isEmpty()) sellerPhone = extraPhone.trim();
        if (extraUid != null && !extraUid.trim().isEmpty()) sellerUid = extraUid.trim();
        cloudWallMode = !sellerUid.isEmpty();

        binding.btnBackUserProfile.setOnClickListener(v -> finish());
        View.OnClickListener shareProfileClick = v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            shareUserProfile();
        };
        binding.btnShareUserProfile.setOnClickListener(shareProfileClick);
        binding.btnShareOwnProfile.setOnClickListener(shareProfileClick);
        binding.btnMoreUserProfile.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            showProfileMoreOptions();
        });
        setupProfileSearchControls();

        binding.tvSellerProfileName.setText(sellerName);
        renderSellerAvatar(sellerName);

        if (cloudWallMode) {
            binding.btnCallSellerProfile.setText(R.string.public_profile_message);
            binding.btnCallSellerProfile.setIconResource(R.drawable.cs_ic_messenger_filled);
            if (sellerUid.equals(currentUid())) {
                binding.tvSellerVerifiedBadge.setVisibility(View.VISIBLE);
                binding.sellerProfileActions.setVisibility(View.GONE);
                binding.btnShareOwnProfile.setVisibility(View.VISIBLE);
            } else {
                binding.btnShareOwnProfile.setVisibility(View.GONE);
            }
        } else {
            binding.btnCallSellerProfile.setIconResource(R.drawable.ic_phone_white);
            binding.tvSellerPhoneBadge.setVisibility(View.VISIBLE);
            binding.tvSellerPhoneBadge.setText(sellerPhone.isEmpty()
                    ? getString(R.string.public_profile_no_phone)
                    : getString(R.string.public_profile_phone, sellerPhone));
            binding.btnCallSellerProfile.setEnabled(!sellerPhone.isEmpty());
            binding.btnShareOwnProfile.setVisibility(View.GONE);
        }

        if (getResources().getConfiguration().screenWidthDp < 360
                || getResources().getConfiguration().fontScale >= 1.3f) {
            binding.sellerProfileActions.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams callParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            binding.btnCallSellerProfile.setLayoutParams(callParams);
            LinearLayout.LayoutParams rateParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rateParams.topMargin = Math.round(8 * getResources().getDisplayMetrics().density);
            binding.btnRateSeller.setLayoutParams(rateParams);
        }

        binding.chipWallAllPosts.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            wallFilterOnlyActive = false;
            updateWallFilterStyle();
            if (cloudWallMode) renderCloudWall();
            else refreshLocalWall();
        });
        binding.chipWallActivePosts.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            wallFilterOnlyActive = true;
            updateWallFilterStyle();
            if (cloudWallMode) renderCloudWall();
            else refreshLocalWall();
        });
        updateWallFilterStyle();
        updateRatingDisplay();

        binding.btnCallSellerProfile.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (cloudWallMode) {
                if (wallPosts.isEmpty()) {
                    Toast.makeText(this, wallLoading
                            ? "Đang tải bài viết, vui lòng chờ giây lát…"
                            : "Người dùng hiện chưa có bài viết đang mở để nhắn tin.", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (currentUid().isEmpty()) {
                    promptSignIn("Đăng nhập để nhắn tin",
                            "Hãy đăng nhập tài khoản Loopi để nhắn tin trực tiếp với " + sellerName + ".");
                    return;
                }
                PostItem targetPost = wallPosts.get(0);
                for (PostItem candidate : wallPosts) {
                    if (isActiveWallPost(candidate)) {
                        targetPost = candidate;
                        break;
                    }
                }
                startActivity(new Intent(this, ChatDetailActivity.class)
                        .putExtra("POST_ITEM", targetPost));
                return;
            }
            Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + sellerPhone));
            try { startActivity(dial); } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "Số liên hệ: " + sellerPhone, Toast.LENGTH_LONG).show();
            }
        });

        binding.btnRateSeller.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (cloudWallMode) {
                String viewerUid = currentUid();
                if (viewerUid.isEmpty()) {
                    promptSignIn("Đăng nhập để đánh giá",
                            "Hãy đăng nhập tài khoản Loopi để gửi đánh giá uy tín cho " + sellerName + ".");
                    return;
                }
                if (viewerUid.equals(sellerUid)) {
                    Toast.makeText(this, "Bạn không thể tự đánh giá tài khoản của mình.", Toast.LENGTH_SHORT).show();
                    return;
                }
                String[] ratings = new String[]{
                        "★★★★★ (5 sao - Rất uy tín, nhiệt tình)",
                        "★★★★☆ (4 sao - Giao dịch tốt, đúng mô tả)",
                        "★★★☆☆ (3 sao - Bình thường)",
                        "★★☆☆☆ (2 sao - Cần cải thiện)",
                        "★☆☆☆☆ (1 sao - Không hài lòng)"
                };
                int[] stars = new int[]{5, 4, 3, 2, 1};
                trackDialog(LoopiBottomSheets.showReasons(
                        this,
                        "Đánh giá uy tín " + sellerName,
                        "Chọn mức độ hài lòng sau khi trao đổi",
                        ratings,
                        R.drawable.ic_star_gold,
                        false,
                        null,
                        which -> submitCloudRating(viewerUid, stars[which])));
                return;
            }
            String[] ratings = new String[]{
                    "★★★★★ (5.0 - Rất uy tín, nhiệt tình)",
                    "★★★★☆ (4.5 - Giao dịch tốt, đúng hẹn)",
                    "★★★★☆ (4.0 - Đúng mô tả)",
                    "★★★☆☆ (3.0 - Bình thường)"
            };
            float[] values = new float[]{5.0f, 4.5f, 4.0f, 3.0f};
            trackDialog(LoopiBottomSheets.showReasons(
                    this,
                    "Đánh giá " + sellerName,
                    "Chọn mức độ hài lòng sau khi trao đổi",
                    ratings,
                    R.drawable.ic_star_gold,
                    false,
                    null,
                    which -> {
                        MockDataRepository.saveSellerRating(sellerName, values[which]);
                        updateRatingDisplay();
                        Toast.makeText(this, "Đã lưu đánh giá của bạn", Toast.LENGTH_SHORT).show();
                    }));
        });

        binding.swipeRefreshUserProfile.setColorSchemeResources(R.color.loopi_primary);
        binding.swipeRefreshUserProfile.setOnRefreshListener(() -> {
            if (cloudWallMode) {
                loadCloudPublicProfile(true);
                loadCloudWall(true);
            } else {
                refreshLocalWall();
            }
        });

        float density = getResources().getDisplayMetrics().density;
        final int titleSwitchScrollPx = Math.round(180 * density);
        final int loadMoreThresholdPx = Math.round(160 * density);
        binding.scrollUserProfile.setOnScrollChangeListener(
                (NestedScrollView.OnScrollChangeListener)
                        (v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
                            binding.tvUserProfileToolbarTitle.setText(scrollY > titleSwitchScrollPx
                                    ? sellerName : "");
                            if (!cloudWallMode || !hasMorePosts || wallLoading || loadingMorePosts) return;
                            View child = v.getChildAt(v.getChildCount() - 1);
                            if (child == null) return;
                            int diff = child.getBottom() - (v.getHeight() + scrollY);
                            if (diff <= loadMoreThresholdPx) {
                                loadNextCloudWallPage();
                            }
                        });

        if (cloudWallMode) {
            binding.rvSellerPosts.setPadding(0, 0, 0, 0);
            binding.rvSellerPosts.setLayoutManager(new LinearLayoutManager(this));
            cloudWallAdapter = new SocialFeedAdapter(this);
            binding.rvSellerPosts.setAdapter(cloudWallAdapter);
            binding.footerLoadMore.tvLoadMoreLabel.setText("Đang tải thêm bài viết…");
            loadCloudPublicProfile(false);
            loadCloudWall(false);
        } else {
            wallPosts = UgcModerationStore.filterVisiblePosts(
                    this, MockDataRepository.getPostsBySeller(sellerName, sellerPhone));
            binding.rvSellerPosts.setLayoutManager(
                    new GridLayoutManager(this, UiSupport.listingColumns(this)));
            localGridAdapter = new PostAdapter(new ArrayList<>(), item -> {
                Intent intent = new Intent(this, ProductDetailsActivity.class);
                intent.putExtra("POST_ITEM", item);
                startActivity(intent);
            });
            binding.rvSellerPosts.setAdapter(localGridAdapter);
            refreshLocalWall();
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean("wall_filter_only_active", wallFilterOnlyActive);
        outState.putString("wall_search_query", wallSearchQuery);
        super.onSaveInstanceState(outState);
    }

    private void setupProfileSearchControls() {
        binding.etSearchProfilePosts.setHint("Tìm bài viết của " + sellerName + "...");
        if (!wallSearchQuery.isEmpty()) {
            binding.layoutProfileSearchBar.setVisibility(View.VISIBLE);
            binding.etSearchProfilePosts.setText(wallSearchQuery);
            binding.etSearchProfilePosts.setSelection(wallSearchQuery.length());
            binding.btnClearProfileSearch.setVisibility(View.VISIBLE);
        }

        binding.btnSearchUserProfile.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (binding.layoutProfileSearchBar.getVisibility() == View.VISIBLE) {
                closeProfileSearchBar();
            } else {
                openProfileSearchBar();
            }
        });

        binding.btnCloseProfileSearch.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            closeProfileSearchBar();
        });

        binding.btnClearProfileSearch.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            binding.etSearchProfilePosts.setText("");
        });

        binding.etSearchProfilePosts.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (binding == null) return;
                String next = s == null ? "" : s.toString().trim();
                binding.btnClearProfileSearch.setVisibility(next.isEmpty() ? View.GONE : View.VISIBLE);
                if (!next.equals(wallSearchQuery)) {
                    wallSearchQuery = next;
                    if (cloudWallMode) renderCloudWall();
                    else refreshLocalWall();
                }
            }
        });

        binding.etSearchProfilePosts.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideProfileKeyboard();
                return true;
            }
            return false;
        });
    }

    private void openProfileSearchBar() {
        if (binding == null) return;
        binding.etSearchProfilePosts.setHint("Tìm bài viết của " + sellerName + "...");
        binding.layoutProfileSearchBar.setVisibility(View.VISIBLE);
        binding.etSearchProfilePosts.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(binding.etSearchProfilePosts, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void closeProfileSearchBar() {
        if (binding == null) return;
        binding.etSearchProfilePosts.setText("");
        wallSearchQuery = "";
        binding.layoutProfileSearchBar.setVisibility(View.GONE);
        hideProfileKeyboard();
        if (cloudWallMode) renderCloudWall();
        else refreshLocalWall();
    }

    private void hideProfileKeyboard() {
        if (binding == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(binding.etSearchProfilePosts.getWindowToken(), 0);
        }
    }

    private void showProfileMoreOptions() {
        List<LoopiBottomSheets.ActionItem> items = new ArrayList<>();
        items.add(LoopiBottomSheets.ActionItem.standard(
                "Tìm kiếm trên trang cá nhân",
                "Tìm nhanh bài đăng của " + sellerName,
                R.drawable.cs_ic_search,
                this::openProfileSearchBar));
        items.add(LoopiBottomSheets.ActionItem.standard(
                "Chia sẻ hồ sơ",
                "Gửi thông tin hồ sơ và uy tín của " + sellerName,
                R.drawable.cs_ic_share,
                this::shareUserProfile));
        items.add(LoopiBottomSheets.ActionItem.standard(
                "Sao chép tên hồ sơ",
                sellerName,
                R.drawable.cs_ic_user,
                () -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("Loopi Profile", sellerName));
                        Toast.makeText(this, "Đã sao chép tên hồ sơ.", Toast.LENGTH_SHORT).show();
                    }
                }));
        items.add(LoopiBottomSheets.ActionItem.standard(
                "Làm mới trang cá nhân",
                "Cập nhật bài viết và điểm uy tín mới nhất",
                R.drawable.cs_ic_groups,
                () -> {
                    if (cloudWallMode) {
                        loadCloudPublicProfile(true);
                        loadCloudWall(true);
                    } else {
                        refreshLocalWall();
                    }
                }));

        boolean isOwnProfile = cloudWallMode && sellerUid.equals(currentUid());
        if (!isOwnProfile) {
            items.add(LoopiBottomSheets.ActionItem.standard(
                    "Đánh giá uy tín",
                    "Gửi đánh giá giao dịch với " + sellerName,
                    R.drawable.ic_star_gold,
                    () -> binding.btnRateSeller.performClick()));
            if (cloudWallMode && !sellerUid.isEmpty()) {
                boolean blocked = UgcModerationStore.isUserUidBlocked(this, sellerUid);
                if (blocked) {
                    items.add(LoopiBottomSheets.ActionItem.standard(
                            "Bỏ chặn " + sellerName,
                            "Hiển thị lại các bài đăng của người dùng này",
                            R.drawable.ic_form_check,
                            () -> {
                                UgcModerationStore.unblockUser(this, "uid:" + sellerUid);
                                loadCloudWall(true);
                                Toast.makeText(this, "Đã bỏ chặn " + sellerName + ".", Toast.LENGTH_SHORT).show();
                            }));
                } else {
                    items.add(LoopiBottomSheets.ActionItem.danger(
                            "Chặn " + sellerName,
                            "Ẩn toàn bộ bài viết và cuộc trò chuyện từ người này",
                            R.drawable.ic_form_delete,
                            () -> trackDialog(LoopiDialogs.destructive(this)
                                    .setTitle("Chặn " + sellerName + "?")
                                    .setMessage("Các bài viết của " + sellerName
                                            + " sẽ được ẩn khỏi bảng tin của bạn. Bạn có thể bỏ chặn bất cứ lúc nào trong phần Cài đặt.")
                                    .setNegativeButton("Hủy", null)
                                    .setPositiveButton("Chặn", (d, w) -> {
                                        UgcModerationStore.blockUserUid(this, sellerUid, sellerName);
                                        Toast.makeText(this, "Đã chặn " + sellerName + ".", Toast.LENGTH_SHORT).show();
                                        finish();
                                    })
                                    .show())));
                }
            }
        }

        trackDialog(LoopiBottomSheets.showActions(
                this, sellerName, "Tùy chọn trang cá nhân", items, null));
    }

    private void shareUserProfile() {
        int activeCount = countActivePosts(wallPosts);
        String ratingPart = "";
        if (cloudWallMode && cloudPublicProfile != null && cloudPublicProfile.getRatingCount() > 0) {
            ratingPart = String.format(Locale.getDefault(), " · ★ %.1f (%d đánh giá)",
                    cloudPublicProfile.getAverageRating(), cloudPublicProfile.getRatingCount());
        } else if (!cloudWallMode && MockDataRepository.hasSellerRating(sellerName)) {
            ratingPart = String.format(Locale.getDefault(), " · ★ %.1f/5",
                    MockDataRepository.getSellerRating(sellerName));
        }
        String text = "Xem hồ sơ cộng đồng của " + sellerName + " trên Loopi" + ratingPart
                + " (" + activeCount + " tin đang đăng).";
        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.setType("text/plain");
        shareIntent.putExtra(Intent.EXTRA_SUBJECT, "Hồ sơ Loopi của " + sellerName);
        shareIntent.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(shareIntent, "Chia sẻ hồ sơ"));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Không tìm thấy ứng dụng để chia sẻ.", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateWallFilterStyle() {
        if (binding == null) return;
        binding.chipWallAllPosts.setSelected(!wallFilterOnlyActive);
        binding.chipWallActivePosts.setSelected(wallFilterOnlyActive);
        binding.chipWallAllPosts.setTextColor(ContextCompat.getColor(this,
                wallFilterOnlyActive ? R.color.fb_text_primary : R.color.loopi_primary));
        binding.chipWallActivePosts.setTextColor(ContextCompat.getColor(this,
                wallFilterOnlyActive ? R.color.loopi_primary : R.color.fb_text_primary));
        binding.chipWallAllPosts.setTypeface(binding.chipWallAllPosts.getTypeface(),
                wallFilterOnlyActive ? Typeface.NORMAL : Typeface.BOLD);
        binding.chipWallActivePosts.setTypeface(binding.chipWallActivePosts.getTypeface(),
                wallFilterOnlyActive ? Typeface.BOLD : Typeface.NORMAL);
    }

    private static boolean isActiveWallPost(@NonNull PostItem post) {
        String normalized = ListingText.normalize(post.getStatusTag());
        return !normalized.startsWith("da ")
                && !normalized.contains("vi pham")
                && !normalized.contains("da go");
    }

    private static int countActivePosts(@NonNull List<PostItem> posts) {
        int active = 0;
        for (PostItem p : posts) {
            if (p != null && isActiveWallPost(p)) active++;
        }
        return active;
    }

    @NonNull
    private List<PostItem> filterWallPosts(@NonNull List<PostItem> source) {
        String normQuery = ListingText.normalize(wallSearchQuery);
        if (!wallFilterOnlyActive && normQuery.isEmpty()) {
            return new ArrayList<>(source);
        }
        List<PostItem> filtered = new ArrayList<>();
        for (PostItem p : source) {
            if (p == null) continue;
            if (wallFilterOnlyActive && !isActiveWallPost(p)) continue;
            if (!normQuery.isEmpty() && !matchesWallSearch(p, normQuery)) continue;
            filtered.add(p);
        }
        return filtered;
    }

    private static boolean matchesWallSearch(@NonNull PostItem post, @NonNull String normQuery) {
        String haystack = ListingText.normalize(
                (post.getTitle() == null ? "" : post.getTitle()) + " "
                        + (post.getDescription() == null ? "" : post.getDescription()) + " "
                        + (post.getLocation() == null ? "" : post.getLocation()) + " "
                        + (post.getPrice() == null ? "" : post.getPrice()) + " "
                        + (post.getStatusTag() == null ? "" : post.getStatusTag()) + " "
                        + post.getGroupName());
        return haystack.contains(normQuery);
    }

    private void loadCloudPublicProfile(boolean forceRefresh) {
        if (!cloudWallMode || binding == null) return;
        PublicProfileRepository.load(sellerUid, forceRefresh).addOnSuccessListener(this, pub -> {
            if (binding == null || isFinishing() || isDestroyed() || pub == null) return;
            cloudPublicProfile = pub;
            if (!pub.getDisplayName().isEmpty() && "Thành viên Loopi".equals(sellerName)) {
                sellerName = pub.getDisplayName();
                binding.tvSellerProfileName.setText(sellerName);
                binding.etSearchProfilePosts.setHint("Tìm bài viết của " + sellerName + "...");
            }
            renderSellerAvatar(sellerName);
            updateRatingDisplay();
        });
    }

    private void submitCloudRating(@NonNull String viewerUid, int stars) {
        FirebaseUser viewer = new FirebaseAuthGateway(this).getCurrentUser();
        String viewerName = viewer != null && viewer.getDisplayName() != null
                && !viewer.getDisplayName().trim().isEmpty()
                ? viewer.getDisplayName().trim() : "Thành viên Loopi";
        new UserProfileRepository().load(viewerUid).addOnCompleteListener(this, profileTask -> {
            if (binding == null || isFinishing() || isDestroyed()) return;
            String effectiveName = viewerName;
            if (profileTask.isSuccessful() && profileTask.getResult() != null
                    && !profileTask.getResult().getDisplayName().isEmpty()) {
                effectiveName = profileTask.getResult().getDisplayName();
            }
            PublicProfileRepository.submitRating(sellerUid, sellerName, viewerUid, effectiveName, stars)
                    .addOnSuccessListener(this, updated -> {
                        if (binding == null || isFinishing() || isDestroyed()) return;
                        cloudPublicProfile = updated;
                        updateRatingDisplay();
                        Toast.makeText(this, "Đã gửi đánh giá " + stars + "★ lên cộng đồng!", Toast.LENGTH_SHORT).show();
                    })
                    .addOnFailureListener(this, err -> {
                        if (!isFinishing() && !isDestroyed()) {
                            Toast.makeText(this, "Chưa thể gửi đánh giá lúc này. Vui lòng thử lại.",
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
        });
    }

    private void loadCloudWall(boolean forceRefresh) {
        if (binding == null || (wallLoading && !forceRefresh)) return;
        wallLoading = !wallLoaded || forceRefresh;
        wallLoadFailed = false;
        final int requestGen = ++wallGeneration;
        if (forceRefresh || !wallLoaded) {
            loadingMorePosts = false;
            hasMorePosts = false;
            wallCursor = null;
            binding.footerLoadMore.getRoot().setVisibility(View.GONE);
        }
        renderCloudWall();

        final List<PostItem> previousPosts = new ArrayList<>(wallPosts);
        socialRepository.loadPublicWallListingsPage(
                sellerUid, null, MarketplaceListingRepository.STREAM_PAGE_SIZE, forceRefresh)
                .addOnSuccessListener(this, page -> {
                    if (requestGen != wallGeneration) return;
                    wallLoading = false;
                    loadingMorePosts = false;
                    wallLoaded = true;
                    wallLoadFailed = false;
                    if (binding == null || isFinishing() || isDestroyed()) return;
                    binding.swipeRefreshUserProfile.setRefreshing(false);
                    binding.footerLoadMore.getRoot().setVisibility(View.GONE);
                    List<PostItem> nextPosts = UgcModerationStore.filterVisiblePosts(this, page.posts);
                    boolean topChanged = MarketplaceListingRepository.didTopListingChange(previousPosts, nextPosts);
                    wallPosts = nextPosts;
                    wallCursor = page.lastCursor;
                    hasMorePosts = page.hasMore;
                    socialRepository.loadLikedPostIds(wallPosts).addOnSuccessListener(this, liked -> {
                        if (binding == null || isFinishing() || isDestroyed() || requestGen != wallGeneration) return;
                        for (PostItem p : wallPosts) p.setLikedByMe(liked.contains(p.getId()));
                        renderCloudWall();
                    });
                    renderCloudWall();
                    if (forceRefresh && topChanged) {
                        binding.scrollUserProfile.post(() -> {
                            if (binding != null) binding.scrollUserProfile.scrollTo(0, 0);
                        });
                    }
                })
                .addOnFailureListener(this, err -> {
                    if (requestGen != wallGeneration) return;
                    wallLoading = false;
                    wallLoaded = true;
                    wallLoadFailed = true;
                    if (binding == null || isFinishing() || isDestroyed()) return;
                    binding.swipeRefreshUserProfile.setRefreshing(false);
                    renderCloudWall();
                    if (!wallPosts.isEmpty() && forceRefresh) {
                        Toast.makeText(this, "Chưa thể làm mới bài viết. Kiểm tra kết nối rồi thử lại.",
                                Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void loadNextCloudWallPage() {
        if (binding == null || isFinishing() || isDestroyed()
                || wallLoading || loadingMorePosts || !hasMorePosts || wallCursor == null) {
            return;
        }
        final int requestGen = wallGeneration;
        loadingMorePosts = true;
        binding.footerLoadMore.getRoot().setVisibility(View.VISIBLE);

        socialRepository.loadPublicWallListingsPage(
                sellerUid, wallCursor, MarketplaceListingRepository.STREAM_PAGE_SIZE)
                .addOnSuccessListener(this, page -> {
                    if (requestGen != wallGeneration) return;
                    loadingMorePosts = false;
                    if (binding == null || isFinishing() || isDestroyed()) return;
                    binding.footerLoadMore.getRoot().setVisibility(View.GONE);
                    List<PostItem> nextVisible = UgcModerationStore.filterVisiblePosts(this, page.posts);
                    wallPosts = MarketplaceListingRepository.mergePagePosts(wallPosts, nextVisible);
                    wallCursor = page.lastCursor;
                    hasMorePosts = page.hasMore;
                    renderCloudWall();
                    if (!nextVisible.isEmpty()) {
                        socialRepository.loadLikedPostIds(nextVisible).addOnSuccessListener(this, liked -> {
                            if (binding == null || isFinishing() || isDestroyed() || requestGen != wallGeneration) return;
                            for (PostItem p : wallPosts) {
                                if (liked.contains(p.getId())) p.setLikedByMe(true);
                            }
                            renderCloudWall();
                        });
                    }
                })
                .addOnFailureListener(this, err -> {
                    if (requestGen != wallGeneration) return;
                    loadingMorePosts = false;
                    if (binding != null && !isFinishing() && !isDestroyed()) {
                        binding.footerLoadMore.getRoot().setVisibility(View.GONE);
                        Toast.makeText(this, "Chưa tải thêm được bài viết.", Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void renderCloudWall() {
        if (binding == null || cloudWallAdapter == null) return;
        List<PostItem> displayed = filterWallPosts(wallPosts);
        cloudWallAdapter.submitList(displayed);
        updateRatingDisplay();

        boolean showSkeleton = wallPosts.isEmpty() && wallLoading;
        SkeletonHelper.setVisible(binding.skeletonUserProfile.getRoot(), showSkeleton);
        binding.layoutWallFilterRow.setVisibility(!wallPosts.isEmpty() ? View.VISIBLE : View.GONE);

        int count = displayed.size();
        binding.tvSellerPostsHeader.setText(wallPosts.isEmpty()
                ? getString(R.string.public_profile_posts)
                : getString(R.string.public_profile_posts) + " (" + count
                        + (!wallFilterOnlyActive && hasMorePosts ? "+" : "") + ")");
        binding.tvSellerPostsSummary.setVisibility(showSkeleton ? View.VISIBLE : View.GONE);

        boolean showEmpty = displayed.isEmpty() && !showSkeleton;
        binding.layoutSellerPostsEmpty.setVisibility(showEmpty ? View.VISIBLE : View.GONE);
        if (showEmpty) {
            if (!wallPosts.isEmpty() && !wallSearchQuery.isEmpty()) {
                binding.tvSellerPostsEmptyTitle.setText("Không tìm thấy bài viết phù hợp");
                binding.tvSellerPostsEmptyDesc.setText("Không có bài đăng nào của " + sellerName
                        + " khớp với từ khóa \"" + wallSearchQuery + "\".");
                binding.btnSellerPostsEmptyAction.setText("Xóa tìm kiếm");
                binding.btnSellerPostsEmptyAction.setVisibility(View.VISIBLE);
                binding.btnSellerPostsEmptyAction.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    binding.etSearchProfilePosts.setText("");
                });
            } else if (wallPosts.isEmpty() && wallLoadFailed) {
                binding.tvSellerPostsEmptyTitle.setText("Chưa tải được bài viết");
                binding.tvSellerPostsEmptyDesc.setText("Kiểm tra kết nối mạng rồi chạm thử lại để xem bảng tin.");
                binding.btnSellerPostsEmptyAction.setText("Thử tải lại");
                binding.btnSellerPostsEmptyAction.setVisibility(View.VISIBLE);
                binding.btnSellerPostsEmptyAction.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    loadCloudWall(true);
                });
            } else if (!wallPosts.isEmpty() && wallFilterOnlyActive) {
                binding.tvSellerPostsEmptyTitle.setText("Không có bài viết đang hiển thị");
                binding.tvSellerPostsEmptyDesc.setText("Các bài đăng của " + sellerName + " hiện đã hoàn tất.");
                binding.btnSellerPostsEmptyAction.setText("Xem tất cả bài đăng");
                binding.btnSellerPostsEmptyAction.setVisibility(View.VISIBLE);
                binding.btnSellerPostsEmptyAction.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    wallFilterOnlyActive = false;
                    updateWallFilterStyle();
                    renderCloudWall();
                });
            } else {
                binding.tvSellerPostsEmptyTitle.setText(R.string.public_profile_posts_empty);
                binding.tvSellerPostsEmptyDesc.setText("Các bài chia sẻ và tin đăng mới của "
                        + sellerName + " sẽ xuất hiện tại đây.");
                binding.btnSellerPostsEmptyAction.setVisibility(View.GONE);
                binding.btnSellerPostsEmptyAction.setOnClickListener(null);
            }
        }
        binding.rvSellerPosts.setVisibility(displayed.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void refreshLocalWall() {
        if (binding == null || localGridAdapter == null) return;
        binding.swipeRefreshUserProfile.setRefreshing(false);
        SkeletonHelper.setVisible(binding.skeletonUserProfile.getRoot(), false);
        binding.footerLoadMore.getRoot().setVisibility(View.GONE);
        List<PostItem> posts = UgcModerationStore.filterVisiblePosts(
                this, MockDataRepository.getPostsBySeller(sellerName, sellerPhone));
        wallPosts = posts;
        List<PostItem> displayed = filterWallPosts(posts);
        localGridAdapter.updateList(displayed);
        binding.layoutWallFilterRow.setVisibility(!posts.isEmpty() ? View.VISIBLE : View.GONE);
        binding.tvSellerPostsHeader.setText(posts.isEmpty()
                ? getString(R.string.public_profile_listings)
                : getString(R.string.public_profile_listings) + " (" + displayed.size() + ")");

        boolean showEmpty = displayed.isEmpty();
        binding.layoutSellerPostsEmpty.setVisibility(showEmpty ? View.VISIBLE : View.GONE);
        if (showEmpty) {
            if (!posts.isEmpty() && !wallSearchQuery.isEmpty()) {
                binding.tvSellerPostsEmptyTitle.setText("Không tìm thấy tin phù hợp");
                binding.tvSellerPostsEmptyDesc.setText("Không có tin đăng nào của " + sellerName
                        + " khớp với từ khóa \"" + wallSearchQuery + "\".");
                binding.btnSellerPostsEmptyAction.setText("Xóa tìm kiếm");
                binding.btnSellerPostsEmptyAction.setVisibility(View.VISIBLE);
                binding.btnSellerPostsEmptyAction.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    binding.etSearchProfilePosts.setText("");
                });
            } else if (!posts.isEmpty() && wallFilterOnlyActive) {
                binding.tvSellerPostsEmptyTitle.setText("Không có tin đang hiển thị");
                binding.tvSellerPostsEmptyDesc.setText("Các tin đăng của " + sellerName + " hiện đã hoàn tất.");
                binding.btnSellerPostsEmptyAction.setText("Xem tất cả bài đăng");
                binding.btnSellerPostsEmptyAction.setVisibility(View.VISIBLE);
                binding.btnSellerPostsEmptyAction.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    wallFilterOnlyActive = false;
                    updateWallFilterStyle();
                    refreshLocalWall();
                });
            } else {
                binding.tvSellerPostsEmptyTitle.setText(R.string.public_profile_posts_empty);
                binding.tvSellerPostsEmptyDesc.setText("Các bài chia sẻ và tin đăng mới của "
                        + sellerName + " sẽ xuất hiện tại đây.");
                binding.btnSellerPostsEmptyAction.setVisibility(View.GONE);
                binding.btnSellerPostsEmptyAction.setOnClickListener(null);
            }
        }
        binding.rvSellerPosts.setVisibility(displayed.isEmpty() ? View.GONE : View.VISIBLE);
        updateRatingDisplay();
    }

    private String currentUid() {
        FirebaseUser u = new FirebaseAuthGateway(this).getCurrentUser();
        return u == null ? "" : u.getUid();
    }

    private void renderSellerAvatar(String rawName) {
        String text = ListingText.initials(rawName);
        if (text.isEmpty()) {
            binding.tvSellerProfileInitials.setVisibility(View.GONE);
            binding.ivSellerProfileAvatarFallback.setVisibility(View.VISIBLE);
        } else {
            binding.tvSellerProfileInitials.setText(text);
            binding.tvSellerProfileInitials.setVisibility(View.VISIBLE);
            binding.ivSellerProfileAvatarFallback.setVisibility(View.GONE);
        }
        if (cloudWallMode) {
            binding.ivSellerProfileAvatarFallback.setVisibility(View.GONE);
            PublicProfileRepository.bindAvatar(
                    this, sellerUid, rawName,
                    binding.ivSellerProfileAvatarPhoto, binding.tvSellerProfileInitials);
        } else {
            String myLocalName = MockDataRepository.getUserName();
            String myLocalAvatar = MockDataRepository.getUserAvatarUri();
            if (myLocalName.equals(rawName) && myLocalAvatar != null && !myLocalAvatar.isEmpty()) {
                binding.ivSellerProfileAvatarPhoto.setVisibility(View.VISIBLE);
                binding.tvSellerProfileInitials.setVisibility(View.GONE);
                binding.ivSellerProfileAvatarFallback.setVisibility(View.GONE);
                Glide.with(this).load(myLocalAvatar)
                        .centerCrop().into(binding.ivSellerProfileAvatarPhoto);
            } else {
                binding.ivSellerProfileAvatarPhoto.setVisibility(View.GONE);
            }
        }
    }

    private void updateRatingDisplay() {
        if (binding == null) return;
        int activeCount = countActivePosts(wallPosts);
        String activeSuffix = " · " + activeCount + (hasMorePosts ? "+" : "") + " tin đang đăng";
        if (cloudWallMode) {
            if (cloudPublicProfile != null && cloudPublicProfile.getRatingCount() > 0) {
                binding.tvSellerRatingScore.setText(String.format(Locale.getDefault(),
                        "★ %.1f (%d đánh giá)%s",
                        cloudPublicProfile.getAverageRating(),
                        cloudPublicProfile.getRatingCount(),
                        activeSuffix));
                binding.tvSellerRatingScore.setTextColor(ContextCompat.getColor(this, R.color.fb_text_primary));
            } else {
                binding.tvSellerRatingScore.setText("★ Chưa có đánh giá" + activeSuffix);
                binding.tvSellerRatingScore.setTextColor(ContextCompat.getColor(this, R.color.fb_text_secondary));
            }
            return;
        }
        boolean hasRating = MockDataRepository.hasSellerRating(sellerName);
        if (hasRating) {
            binding.tvSellerRatingScore.setText(String.format(Locale.getDefault(),
                    "★ %.1f (Đánh giá của bạn)%s",
                    MockDataRepository.getSellerRating(sellerName),
                    activeSuffix));
            binding.tvSellerRatingScore.setTextColor(ContextCompat.getColor(this, R.color.fb_text_primary));
        } else {
            binding.tvSellerRatingScore.setText("★ Chưa có đánh giá" + activeSuffix);
            binding.tvSellerRatingScore.setTextColor(ContextCompat.getColor(this, R.color.fb_text_secondary));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (cloudWallMode) {
            loadCloudPublicProfile(false);
            loadCloudWall(false);
            updateRatingDisplay();
            return;
        }
        refreshLocalWall();
    }

    @Override
    protected void onDestroy() {
        if (activeDialog != null) {
            activeDialog.setOnDismissListener(null);
            activeDialog.dismiss();
            activeDialog = null;
        }
        if (binding != null) {
            SkeletonHelper.stop(binding.skeletonUserProfile.getRoot());
            binding.rvSellerPosts.setAdapter(null);
            binding = null;
        }
        super.onDestroy();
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

    @Override
    public void onOpenPost(@NonNull PostItem post, boolean focusComments) {
        Intent intent = new Intent(this, ProductDetailsActivity.class);
        intent.putExtra("POST_ITEM", post);
        intent.putExtra(ProductDetailsActivity.EXTRA_FOCUS_COMMENTS, focusComments);
        startActivity(intent);
    }

    @Override
    public void onOpenAuthorWall(@NonNull PostItem post) {}

    @Override
    public void onOpenGroup(@NonNull String groupId, @NonNull String groupName) {
        Intent intent = new Intent(this, GroupDetailActivity.class);
        intent.putExtra(GroupDetailActivity.EXTRA_GROUP_ID, groupId);
        intent.putExtra(GroupDetailActivity.EXTRA_GROUP_NAME, groupName);
        startActivity(intent);
    }

    @Override
    public void onToggleLike(@NonNull PostItem post, int position) {
        if (currentUid().isEmpty()) {
            promptSignIn("Đăng nhập để thả tim",
                    "Hãy đăng nhập tài khoản Loopi để thả tim bài viết.");
            return;
        }
        socialRepository.toggleLike(post)
                .addOnSuccessListener(this, updated -> {
                    if (binding == null || isFinishing() || isDestroyed()) return;
                    if (cloudWallAdapter != null) cloudWallAdapter.notifyItemChanged(position);
                })
                .addOnFailureListener(this, err -> {
                    if (!isFinishing() && !isDestroyed()) {
                        Toast.makeText(this, "Chưa thể cập nhật lượt thích.", Toast.LENGTH_SHORT).show();
                    }
                });
    }

    @Override
    public void onMessageSeller(@NonNull PostItem post) {
        if (currentUid().isEmpty()) {
            promptSignIn("Đăng nhập để nhắn tin",
                    "Vui lòng đăng nhập tài khoản Loopi để nhắn tin trực tiếp với " + sellerName + ".");
            return;
        }
        startActivity(new Intent(this, ChatDetailActivity.class).putExtra("POST_ITEM", post));
    }

    @Override
    public void onAdminRemovePost(@NonNull PostItem post, int position) {
        trackDialog(LoopiDialogs.destructive(this)
                .setTitle("Gỡ bài đăng vi phạm?")
                .setMessage("Gỡ bài \"" + post.getTitle() + "\" khỏi toàn hệ thống Loopi?")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Gỡ bài", (d, w) ->
                        new AdminModerationRepository()
                                .removeListing(post.getId(), null)
                                .addOnSuccessListener(this, ignored -> {
                                    if (binding == null || isFinishing() || isDestroyed()) return;
                                    wallPosts.removeIf(item -> item.getId().equals(post.getId()));
                                    renderCloudWall();
                                    Toast.makeText(this, "Đã gỡ bài đăng vi phạm.", Toast.LENGTH_SHORT).show();
                                })
                                .addOnFailureListener(this, err -> {
                                    if (!isFinishing() && !isDestroyed()) {
                                        Toast.makeText(this, "Không thể gỡ bài đăng.", Toast.LENGTH_SHORT).show();
                                    }
                                }))
                .show());
    }

    private void promptSignIn(String title, String message) {
        trackDialog(LoopiDialogs.builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Đăng nhập", (d, w) ->
                        startActivity(new Intent(this, LoginActivity.class)))
                .setNegativeButton("Để sau", null)
                .show());
    }
}
