package com.campus.share.ui.groups;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.campus.share.R;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.AdminModerationRepository;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.SocialCommunityRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.data.UserProfileRepository;
import com.campus.share.databinding.ActivityGroupDetailBinding;
import com.campus.share.databinding.PopupFbGroupJoinedMenuBinding;
import com.campus.share.databinding.PopupFbGroupMoreMenuBinding;
import com.campus.share.databinding.SheetFbGroupFormBinding;
import com.campus.share.model.CommunityGroup;
import com.campus.share.model.GroupMember;
import com.campus.share.model.PostItem;
import com.campus.share.model.UserProfile;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.common.LoopiBottomSheets;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.ui.common.PaginationScrollListener;
import com.campus.share.ui.common.PostAdapter;
import com.campus.share.ui.common.SkeletonHelper;
import com.campus.share.ui.common.SocialFeedAdapter;
import com.campus.share.ui.post.CreatePostActivity;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.ui.profile.UserProfileActivity;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.VietnamLocations;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public class GroupDetailActivity extends AppCompatActivity implements SocialFeedAdapter.Listener {

    public static final String EXTRA_GROUP = "COMMUNITY_GROUP";
    public static final String EXTRA_GROUP_ID = "COMMUNITY_GROUP_ID";
    public static final String EXTRA_GROUP_NAME = "COMMUNITY_GROUP_NAME";

    private static final int SECTION_TAB_ABOUT = 0;
    private static final int SECTION_TAB_DISCUSSION = 1;

    private static final Pattern WHITESPACE_PATTERN = Pattern.compile("\\s+");

    private ActivityGroupDetailBinding binding;
    private SocialCommunityRepository repository;
    private SocialFeedAdapter feedAdapter;
    private CommunityGroup currentGroup;
    private List<PostItem> groupPosts = new ArrayList<>();
    private Typeface baseFontNormal;
    private Typeface baseFontBold;
    private boolean feedLoading;
    private boolean feedLoaded;
    private boolean loadingMorePosts;
    private boolean hasMorePosts;
    private DocumentSnapshot feedCursor;
    private int feedGeneration;
    private int autoFillBudget = 5;
    private int pendingMemberCount = 0;
    private int pendingPostCount = 0;
    private int groupAppBarOffset = 0;
    private int activeSectionTab = SECTION_TAB_DISCUSSION;
    private String boundCoverUrl;
    private BottomSheetDialog activeSheetDialog;
    private AlertDialog activeAlertDialog;
    private PopupWindow activeDropdownPopup;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityGroupDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        repository = new SocialCommunityRepository();
        Typeface font = ResourcesCompat.getFont(this, R.font.be_vietnam_pro);
        if (font != null) {
            baseFontNormal = Typeface.create(font, Typeface.NORMAL);
            baseFontBold = Typeface.create(font, Typeface.BOLD);
        }

        currentGroup = getSerializableExtraCompat(getIntent(), EXTRA_GROUP, CommunityGroup.class);
        String fallbackId = getIntent().getStringExtra(EXTRA_GROUP_ID);
        String fallbackName = getIntent().getStringExtra(EXTRA_GROUP_NAME);
        if (currentGroup == null && fallbackId != null && !fallbackId.trim().isEmpty()) {
            currentGroup = new CommunityGroup(
                    fallbackId.trim(),
                    fallbackName != null && !fallbackName.trim().isEmpty() ? fallbackName.trim() : "Hội nhóm cộng đồng",
                    "Nhóm giao lưu, trao đổi và mua bán đồ dùng cộng đồng trên Loopi.",
                    "Cộng đồng", "Toàn quốc", "", "", 1, CommunityGroup.STATUS_ACTIVE, false
            );
        }
        if (currentGroup == null) {
            finish();
            return;
        }

        if (savedInstanceState != null) {
            activeSectionTab = savedInstanceState.getInt("active_section_tab", SECTION_TAB_DISCUSSION);
        }

        binding.btnBackGroupDetail.setOnClickListener(v -> finish());
        feedAdapter = new SocialFeedAdapter(this);
        feedAdapter.setHideGroupBadge(true);
        binding.rvGroupFeed.setLayoutManager(new LinearLayoutManager(this));
        binding.rvGroupFeed.setAdapter(feedAdapter);
        binding.footerLoadMore.tvLoadMoreLabel.setText("Đang tải thêm bài trong nhóm…");
        binding.rvGroupFeed.addOnScrollListener(new PaginationScrollListener(
                new PaginationScrollListener.Callback() {
                    @Override
                    public boolean canLoadMore() {
                        return binding != null && !isFinishing() && !isDestroyed()
                                && hasMorePosts && !feedLoading && !loadingMorePosts;
                    }

                    @Override
                    public void onLoadMore() {
                        loadNextGroupPage();
                    }
                }));

        renderGroupHeader();

        binding.btnGroupJoinToggle.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (isCurrentUserGroupAdmin()) {
                showAdminQuickMenu();
            } else if (currentGroup != null && currentGroup.isJoinedByMe()) {
                showJoinedMemberDropdown(binding.btnGroupJoinToggle);
            } else {
                handleJoinToggle();
            }
        });
        binding.btnShareGroup.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            shareCurrentGroup();
        });
        binding.pillGroupMembers.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            showMembersDialog();
        });
        binding.btnAboutSeeAllMembers.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            showMembersDialog();
        });
        binding.tabGroupAbout.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            selectGroupSectionTab(SECTION_TAB_ABOUT);
        });
        binding.tabGroupDiscussion.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            selectGroupSectionTab(SECTION_TAB_DISCUSSION);
        });
        binding.tabGroupMore.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            showGroupMoreDropdown(binding.tabGroupMore);
        });
        updateSectionTabStyles();
        binding.btnGroupAdminMembers.setOnClickListener(v -> showMembersDialog());
        binding.btnGroupAdminPosts.setOnClickListener(v -> showPendingPostsDialog());
        binding.btnGroupAdminSettings.setOnClickListener(v -> showGroupSettingsDialog());
        binding.layoutGroupPendingBanner.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            showPendingPostsDialog();
        });

        View.OnClickListener openGroupCompose = v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            openGroupComposer();
        };
        binding.cardGroupInlineCompose.setOnClickListener(openGroupCompose);

        binding.appBarGroupDetail.addOnOffsetChangedListener((appBar, verticalOffset) -> {
            groupAppBarOffset = verticalOffset;
            updateToolbarTitle();
        });
        binding.swipeRefreshGroupDetail.setColorSchemeResources(R.color.loopi_primary);
        binding.swipeRefreshGroupDetail.setOnChildScrollUpCallback((parent, child) ->
                binding != null && (groupAppBarOffset < 0
                        || (binding.rvGroupFeed.getVisibility() == View.VISIBLE
                        && binding.rvGroupFeed.canScrollVertically(-1))
                        || (binding.scrollGroupAbout.getVisibility() == View.VISIBLE
                        && binding.scrollGroupAbout.canScrollVertically(-1))));
        binding.swipeRefreshGroupDetail.setOnRefreshListener(() -> refreshGroupAndFeed(true));

        refreshGroupAndFeed(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (feedLoaded) {
            refreshGroupAndFeed(false);
        }
    }

    @Override
    protected void onPause() {
        dismissActiveDropdown();
        super.onPause();
    }

    @NonNull
    private String currentUid() {
        FirebaseUser user = new FirebaseAuthGateway(this).getCurrentUser();
        return user == null ? "" : user.getUid();
    }

    private boolean isCurrentUserGroupAdmin() {
        return currentGroup != null && currentGroup.isOwnedBy(currentUid());
    }

    private void openGroupComposer() {
        if (currentGroup == null) return;
        FirebaseUser user = new FirebaseAuthGateway(this).getCurrentUser();
        if (user == null) {
            promptSignIn("Đăng nhập để đăng bài vào nhóm",
                    "Hãy đăng nhập tài khoản Loopi để chia sẻ bài viết vào nhóm \"" + currentGroup.getName() + "\".");
            return;
        }
        if (currentGroup.isRequireMemberApproval()
                && !currentGroup.isJoinedByMe()
                && !isCurrentUserGroupAdmin()) {
            Toast.makeText(this,
                    currentGroup.isPendingJoinByMe()
                            ? "Yêu cầu tham gia của bạn đang chờ Quản trị viên nhóm duyệt."
                            : "Nhóm yêu cầu được duyệt thành viên trước khi đăng bài.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        Intent postIntent = new Intent(this, CreatePostActivity.class);
        postIntent.putExtra(CreatePostActivity.EXTRA_TARGET_GROUP_ID, currentGroup.getId());
        postIntent.putExtra(CreatePostActivity.EXTRA_TARGET_GROUP_NAME, currentGroup.getName());
        postIntent.putExtra(CreatePostActivity.EXTRA_TARGET_GROUP_REQUIRE_POST_APPROVAL,
                currentGroup.isRequirePostApproval());
        postIntent.putExtra(CreatePostActivity.EXTRA_TARGET_GROUP_OWNER_UID,
                currentGroup.getCreatorUid());
        startActivity(postIntent);
    }

    private void renderGroupHeader() {
        if (binding == null || currentGroup == null) return;
        boolean isAdmin = isCurrentUserGroupAdmin();
        updateToolbarTitle();
        binding.tvGroupDetailName.setText(currentGroup.getName());
        binding.tvGroupAdminBadge.setVisibility(isAdmin ? View.VISIBLE : View.GONE);

        String topic = currentGroup.getTopicTag().trim();
        binding.tvGroupCoverTopic.setText(topic.isEmpty() ? "Cộng đồng Loopi" : topic);

        binding.ivGroupDetailPrivacyIcon.setImageResource(currentGroup.isRequireMemberApproval()
                ? R.drawable.cs_ic_fb_lock_filled
                : R.drawable.cs_ic_fb_globe_filled);
        binding.tvGroupDetailMeta.setText(currentGroup.formatPrivacyAndMembers());

        if (isAdmin) {
            binding.btnGroupJoinToggle.setBackgroundResource(R.drawable.bg_fb_social_tint_btn_10);
            int adminColor = ContextCompat.getColor(this, R.color.loopi_action_text);
            ColorStateList adminTint = ColorStateList.valueOf(adminColor);
            binding.tvGroupJoinLabel.setText("Quản lý nhóm");
            binding.tvGroupJoinLabel.setTextColor(adminColor);
            binding.ivGroupJoinLeadIcon.setImageResource(R.drawable.cs_ic_groups);
            ImageViewCompat.setImageTintList(binding.ivGroupJoinLeadIcon, adminTint);
            binding.ivGroupJoinTrailChevron.setVisibility(View.VISIBLE);
            ImageViewCompat.setImageTintList(binding.ivGroupJoinTrailChevron, adminTint);
        } else if (currentGroup.isPendingJoinByMe()) {
            binding.btnGroupJoinToggle.setBackgroundResource(R.drawable.bg_fb_group_join_joined);
            int pendingColor = ContextCompat.getColor(this, R.color.fb_text_secondary);
            ColorStateList pendingTint = ColorStateList.valueOf(pendingColor);
            binding.tvGroupJoinLabel.setText("Hủy yêu cầu");
            binding.tvGroupJoinLabel.setTextColor(pendingColor);
            binding.ivGroupJoinLeadIcon.setImageResource(R.drawable.cs_ic_close);
            ImageViewCompat.setImageTintList(binding.ivGroupJoinLeadIcon, pendingTint);
            binding.ivGroupJoinTrailChevron.setVisibility(View.GONE);
        } else if (currentGroup.isJoinedByMe()) {
            binding.btnGroupJoinToggle.setBackgroundResource(R.drawable.bg_fb_group_join_joined);
            int joinedTextColor = ContextCompat.getColor(this, R.color.fb_text_primary);
            ColorStateList joinedTint = ColorStateList.valueOf(joinedTextColor);
            binding.tvGroupJoinLabel.setText("Đã tham gia");
            binding.tvGroupJoinLabel.setTextColor(joinedTextColor);
            binding.ivGroupJoinLeadIcon.setImageResource(R.drawable.cs_ic_group_joined);
            ImageViewCompat.setImageTintList(binding.ivGroupJoinLeadIcon, joinedTint);
            binding.ivGroupJoinTrailChevron.setVisibility(View.VISIBLE);
            ImageViewCompat.setImageTintList(binding.ivGroupJoinTrailChevron, joinedTint);
        } else {
            binding.btnGroupJoinToggle.setBackgroundResource(R.drawable.bg_fb_group_join_primary);
            int whiteColor = ContextCompat.getColor(this, R.color.white);
            ColorStateList whiteTint = ColorStateList.valueOf(whiteColor);
            binding.tvGroupJoinLabel.setText(currentGroup.isRequireMemberApproval()
                    ? "Xin tham gia" : "Tham gia");
            binding.tvGroupJoinLabel.setTextColor(whiteColor);
            binding.ivGroupJoinLeadIcon.setImageResource(R.drawable.cs_ic_groups);
            ImageViewCompat.setImageTintList(binding.ivGroupJoinLeadIcon, whiteTint);
            binding.ivGroupJoinTrailChevron.setVisibility(View.GONE);
        }

        binding.layoutGroupAdminBar.setVisibility(isAdmin ? View.VISIBLE : View.GONE);
        renderAdminBarCounts();
        renderAboutSection();

        if (feedAdapter != null) {
            feedAdapter.setGroupOwnerUid(currentGroup.getCreatorUid());
            feedAdapter.setViewerIsGroupAdmin(isAdmin);
        }
    }

    private void shareCurrentGroup() {
        if (currentGroup == null) return;
        String area = currentGroup.getLocationScope().trim().isEmpty()
                ? "Toàn quốc" : currentGroup.getLocationScope().trim();
        String desc = currentGroup.getDescription().trim();
        String body = "Mời bạn tham gia hội nhóm \"" + currentGroup.getName() + "\" ("
                + currentGroup.getMemberCount() + " thành viên · " + area
                + ") trên Loopi để giao lưu và trao đổi đồ dùng cùng cộng đồng!"
                + (desc.isEmpty() ? "" : "\n\n" + desc);
        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.setType("text/plain");
        shareIntent.putExtra(Intent.EXTRA_SUBJECT, "Mời tham gia nhóm " + currentGroup.getName() + " trên Loopi");
        shareIntent.putExtra(Intent.EXTRA_TEXT, body);
        try {
            startActivity(Intent.createChooser(shareIntent, "Mời / Chia sẻ nhóm"));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Không tìm thấy ứng dụng để chia sẻ.", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateToolbarTitle() {
        if (binding == null || currentGroup == null) return;
        boolean collapsed = groupAppBarOffset < 0
                && -groupAppBarOffset >= binding.appBarGroupDetail.getTotalScrollRange();
        binding.tvGroupToolbarTitle.setText(collapsed ? currentGroup.getName() : getString(R.string.groups_title));
    }

    private void renderAdminBarCounts() {
        if (binding == null) return;
        styleAdminPill(binding.btnGroupAdminMembers,
                pendingMemberCount > 0 ? "Duyệt TV (" + pendingMemberCount + ")" : "Thành viên",
                pendingMemberCount > 0);
        styleAdminPill(binding.btnGroupAdminPosts,
                pendingPostCount > 0 ? "Duyệt bài (" + pendingPostCount + ")" : "Duyệt bài",
                pendingPostCount > 0);

        boolean showPendingBanner = isCurrentUserGroupAdmin() && pendingPostCount > 0;
        binding.layoutGroupPendingBanner.setVisibility(showPendingBanner ? View.VISIBLE : View.GONE);
        if (showPendingBanner) {
            binding.tvGroupPendingBannerTitle.setText(
                    "Có " + pendingPostCount + " bài viết đang chờ duyệt");
            binding.tvGroupPendingBannerSubtitle.setText(pendingMemberCount > 0
                    ? "Và " + pendingMemberCount + " yêu cầu tham gia · Chạm để duyệt ngay"
                    : "Chạm để xem và phê duyệt hiển thị lên bảng tin nhóm");
        }
    }

    private void styleAdminPill(@NonNull TextView button, @NonNull String label, boolean highlighted) {
        button.setText(label);
        button.setBackgroundResource(highlighted
                ? R.drawable.bg_fb_social_tint_btn_10
                : R.drawable.bg_fb_social_secondary_btn_10);
        button.setTextColor(ContextCompat.getColor(this,
                highlighted ? R.color.loopi_action_text : R.color.fb_text_primary));
    }

    private void refreshGroupAndFeed(boolean forceRefresh) {
        if (currentGroup == null || binding == null) return;
        repository.loadActiveGroups(forceRefresh).addOnSuccessListener(this, groups -> {
            if (binding == null || isFinishing() || isDestroyed()) return;
            for (CommunityGroup g : groups) {
                if (currentGroup.getId().equals(g.getId())) {
                    currentGroup = g;
                    renderGroupHeader();
                    break;
                }
            }
            refreshAdminQueues(forceRefresh);
        });

        feedLoading = !feedLoaded;
        final int requestGen = ++feedGeneration;
        if (!forceRefresh) {
            loadingMorePosts = false;
            hasMorePosts = false;
            feedCursor = null;
            autoFillBudget = 5;
            binding.footerLoadMore.getRoot().setVisibility(View.GONE);
        }
        renderFeed();

        final List<PostItem> previousPosts = new ArrayList<>(groupPosts);
        repository.loadGroupListingsPage(
                currentGroup.getId(), null, MarketplaceListingRepository.STREAM_PAGE_SIZE, forceRefresh)
                .addOnSuccessListener(this, page -> {
                    if (requestGen != feedGeneration) return;
                    feedLoading = false;
                    loadingMorePosts = false;
                    feedLoaded = true;
                    if (binding == null || isFinishing() || isDestroyed()) return;
                    binding.swipeRefreshGroupDetail.setRefreshing(false);
                    binding.footerLoadMore.getRoot().setVisibility(View.GONE);
                    List<PostItem> nextPosts = UgcModerationStore.filterVisiblePosts(this, page.posts);
                    boolean topChanged = MarketplaceListingRepository.didTopListingChange(previousPosts, nextPosts);
                    groupPosts = nextPosts;
                    feedCursor = page.lastCursor;
                    hasMorePosts = page.hasMore;
                    autoFillBudget = 5;
                    repository.loadLikedPostIds(groupPosts).addOnSuccessListener(this, likedIds -> {
                        if (binding == null || isFinishing() || isDestroyed() || requestGen != feedGeneration) return;
                        applyLikedIds(groupPosts, likedIds);
                        renderFeed();
                    });
                    renderFeed();
                    if (forceRefresh && (topChanged || !binding.rvGroupFeed.canScrollVertically(-1))) {
                        binding.rvGroupFeed.post(() -> {
                            if (binding != null && !isFinishing() && !isDestroyed()) {
                                binding.rvGroupFeed.scrollToPosition(0);
                            }
                        });
                    }
                })
                .addOnFailureListener(this, err -> {
                    if (requestGen != feedGeneration) return;
                    feedLoading = false;
                    feedLoaded = true;
                    if (binding != null && !isFinishing() && !isDestroyed()) {
                        binding.swipeRefreshGroupDetail.setRefreshing(false);
                        renderFeed();
                    }
                });

        refreshAdminQueues(forceRefresh);
    }

    private void loadNextGroupPage() {
        if (currentGroup == null || binding == null || isFinishing() || isDestroyed()
                || feedLoading || loadingMorePosts || !hasMorePosts || feedCursor == null) {
            return;
        }
        final int requestGen = feedGeneration;
        loadingMorePosts = true;
        binding.footerLoadMore.getRoot().setVisibility(View.VISIBLE);

        repository.loadGroupListingsPage(
                currentGroup.getId(), feedCursor, MarketplaceListingRepository.STREAM_PAGE_SIZE)
                .addOnSuccessListener(this, page -> {
                    if (requestGen != feedGeneration) return;
                    loadingMorePosts = false;
                    if (binding == null || isFinishing() || isDestroyed()) return;
                    binding.footerLoadMore.getRoot().setVisibility(View.GONE);

                    List<PostItem> nextVisible = UgcModerationStore.filterVisiblePosts(this, page.posts);
                    groupPosts = MarketplaceListingRepository.mergePagePosts(groupPosts, nextVisible);
                    feedCursor = page.lastCursor;
                    hasMorePosts = page.hasMore;
                    renderFeed();

                    if (!nextVisible.isEmpty()) {
                        repository.loadLikedPostIds(nextVisible).addOnSuccessListener(this, likedIds -> {
                            if (binding == null || isFinishing() || isDestroyed() || requestGen != feedGeneration) return;
                            applyLikedIds(nextVisible, likedIds);
                            renderFeed();
                        });
                    }
                })
                .addOnFailureListener(this, err -> {
                    if (requestGen != feedGeneration) return;
                    loadingMorePosts = false;
                    if (binding != null && !isFinishing() && !isDestroyed()) {
                        binding.footerLoadMore.getRoot().setVisibility(View.GONE);
                    }
                });
    }

    private void refreshAdminQueues(boolean forceRefresh) {
        if (currentGroup == null || !isCurrentUserGroupAdmin()) {
            pendingMemberCount = 0;
            pendingPostCount = 0;
            renderAdminBarCounts();
            return;
        }
        repository.loadGroupMembers(currentGroup.getId()).addOnSuccessListener(this, members -> {
            if (binding == null || isFinishing() || isDestroyed()) return;
            int pending = 0;
            for (GroupMember m : members) {
                if (m.isPending()) pending++;
            }
            pendingMemberCount = pending;
            renderAdminBarCounts();
        });
        repository.loadPendingGroupListings(currentGroup.getId(), forceRefresh)
                .addOnSuccessListener(this, pendingPosts -> {
                    if (binding == null || isFinishing() || isDestroyed()) return;
                    pendingPostCount = pendingPosts.size();
                    renderAdminBarCounts();
                });
    }

    private static void applyLikedIds(List<PostItem> posts, Set<String> likedIds) {
        for (PostItem p : posts) {
            if (likedIds.contains(p.getId())) {
                p.setLikedByMe(true);
            }
        }
    }

    private void renderFeed() {
        if (binding == null || feedAdapter == null) return;
        feedAdapter.submitList(groupPosts);
        String coverUrl = (!groupPosts.isEmpty() && !groupPosts.get(0).getImageUris().isEmpty())
                ? groupPosts.get(0).getImageUris().get(0) : null;
        boolean hasCover = coverUrl != null && !coverUrl.trim().isEmpty();
        binding.layoutGroupCover.setVisibility(View.VISIBLE);
        binding.ivGroupCoverPhoto.setVisibility(hasCover ? View.VISIBLE : View.GONE);
        if (hasCover) {
            String trimmedCover = coverUrl.trim();
            if (!trimmedCover.equals(boundCoverUrl)) {
                boundCoverUrl = trimmedCover;
                Glide.with(this)
                        .load(Uri.parse(trimmedCover))
                        .centerCrop()
                        .into(binding.ivGroupCoverPhoto);
            }
        } else if (boundCoverUrl != null) {
            boundCoverUrl = null;
            Glide.with(this).clear(binding.ivGroupCoverPhoto);
        }
        boolean isDiscussion = activeSectionTab == SECTION_TAB_DISCUSSION;
        boolean showSkeleton = isDiscussion && groupPosts.isEmpty() && feedLoading;
        SkeletonHelper.setVisible(binding.skeletonGroupFeed.getRoot(), showSkeleton);
        binding.tvGroupFeedHeading.setText((groupPosts.isEmpty() && feedLoading)
                ? "Đang tải bài viết trong nhóm…"
                : "Bài viết trong nhóm (" + groupPosts.size() + ")");
        binding.layoutGroupFeedEmpty.setVisibility(
                isDiscussion && groupPosts.isEmpty() && !showSkeleton ? View.VISIBLE : View.GONE);
        binding.rvGroupFeed.setVisibility(
                isDiscussion && !groupPosts.isEmpty() ? View.VISIBLE : View.GONE);
        binding.scrollGroupAbout.setVisibility(isDiscussion ? View.GONE : View.VISIBLE);
        if (!isDiscussion) {
            binding.footerLoadMore.getRoot().setVisibility(View.GONE);
            return;
        }

        if (hasMorePosts && !feedLoading && !loadingMorePosts && autoFillBudget > 0) {
            PaginationScrollListener.requestNextIfUnderfilled(binding.rvGroupFeed,
                    new PaginationScrollListener.Callback() {
                        @Override
                        public boolean canLoadMore() {
                            return binding != null && !isFinishing() && !isDestroyed()
                                    && hasMorePosts && !feedLoading && !loadingMorePosts
                                    && autoFillBudget > 0;
                        }

                        @Override
                        public void onLoadMore() {
                            autoFillBudget--;
                            loadNextGroupPage();
                        }
                    });
        }
    }

    private void handleJoinToggle() {
        FirebaseUser user = new FirebaseAuthGateway(this).getCurrentUser();
        if (user == null) {
            promptSignIn("Đăng nhập để tham gia nhóm",
                    "Hãy đăng nhập tài khoản Loopi để tham gia nhóm \"" + currentGroup.getName() + "\".");
            return;
        }
        new UserProfileRepository().load(user.getUid()).addOnCompleteListener(this, t -> {
            if (isFinishing() || isDestroyed()) return;
            UserProfile p = t.isSuccessful() ? t.getResult() : null;
            String name = p != null && !p.getDisplayName().trim().isEmpty()
                    ? p.getDisplayName().trim() : "Thành viên Loopi";
                repository.toggleMembership(currentGroup, name)
                    .addOnSuccessListener(this, updated -> {
                        if (isFinishing() || isDestroyed()) return;
                        currentGroup = updated;
                        if (!updated.isJoinedByMe() && !updated.isPendingJoinByMe()) {
                            GroupMemberPreferences.clearGroupState(this, updated.getId());
                        }
                        renderGroupHeader();
                        String msg = updated.isPendingJoinByMe()
                                ? "Đã gửi yêu cầu tham gia nhóm!"
                                : updated.isJoinedByMe()
                                ? "Đã tham gia nhóm!"
                                : "Đã rời nhóm";
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                    })
                    .addOnFailureListener(this, err -> {
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(this,
                                err.getMessage() != null ? err.getMessage() : "Không thể cập nhật trạng thái nhóm.",
                                Toast.LENGTH_SHORT).show();
                    });
        });
    }

    private void showJoinedMemberDropdown(@NonNull View anchor) {
        if (currentGroup == null || isFinishing() || isDestroyed()) return;
        if (activeDropdownPopup != null && activeDropdownPopup.isShowing()) {
            dismissActiveDropdown();
            return;
        }
        dismissActiveDropdown();
        dismissActiveSheet();
        dismissActiveAlert();

        PopupFbGroupJoinedMenuBinding menuBinding =
                PopupFbGroupJoinedMenuBinding.inflate(getLayoutInflater());
        final String groupId = currentGroup.getId();
        final boolean currentlyFollowing = GroupMemberPreferences.isFollowing(this, groupId);
        final GroupMemberPreferences.NotificationLevel currentNotif =
                GroupMemberPreferences.getNotificationLevel(this, groupId);

        if (currentlyFollowing) {
            menuBinding.ivGroupMenuFollowIcon.setImageResource(R.drawable.cs_ic_eye_off);
            menuBinding.tvGroupMenuFollowTitle.setText("Bỏ theo dõi nhóm");
            menuBinding.tvGroupMenuFollowSub.setText("Ẩn bài viết khỏi Bảng tin");
        } else {
            menuBinding.ivGroupMenuFollowIcon.setImageResource(R.drawable.cs_ic_eye);
            menuBinding.tvGroupMenuFollowTitle.setText("Theo dõi nhóm");
            menuBinding.tvGroupMenuFollowSub.setText("Hiện lại bài viết trên Bảng tin");
        }

        menuBinding.ivGroupMenuNotifIcon.setImageResource(
                currentNotif == GroupMemberPreferences.NotificationLevel.ALL_POSTS
                        ? R.drawable.cs_ic_bell_filled
                        : R.drawable.cs_ic_bell);
        String notifSub = currentNotif == GroupMemberPreferences.NotificationLevel.OFF
                ? "Đang tắt thông báo nhóm"
                : "Đang bật: " + currentNotif.shortLabel;
        menuBinding.tvGroupMenuNotifSub.setText(notifSub);

        final PopupWindow popup = new PopupWindow(
                menuBinding.getRoot(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setOnDismissListener(() -> {
            if (activeDropdownPopup == popup) {
                activeDropdownPopup = null;
            }
        });

        menuBinding.rowGroupMenuFollow.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            popup.dismiss();
            boolean nextFollowing = !currentlyFollowing;
            GroupMemberPreferences.setFollowing(this, groupId, nextFollowing);
            Toast.makeText(this,
                    nextFollowing
                            ? "Đã bật theo dõi nhóm trên Bảng tin."
                            : "Đã bỏ theo dõi nhóm (bạn vẫn là thành viên).",
                    Toast.LENGTH_SHORT).show();
        });

        menuBinding.rowGroupMenuNotifications.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            popup.dismiss();
            showGroupNotificationSettingsSheet();
        });

        menuBinding.rowGroupMenuLeave.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            popup.dismiss();
            confirmLeaveGroup();
        });

        activeDropdownPopup = popup;
        float d = getResources().getDisplayMetrics().density;
        popup.showAsDropDown(anchor, -Math.round(6 * d), 0);
    }

    private void showGroupNotificationSettingsSheet() {
        if (currentGroup == null || isFinishing() || isDestroyed()) return;
        final String groupId = currentGroup.getId();
        final GroupMemberPreferences.NotificationLevel[] levels =
                GroupMemberPreferences.NotificationLevel.values();
        final String[] labels = new String[]{
                "Tất cả bài viết — Nhận mọi bài đăng mới trong nhóm",
                "Tin nổi bật (Mặc định) — Bài viết đáng chú ý",
                "Tắt thông báo — Chỉ khi được nhắc đến"
        };
        GroupMemberPreferences.NotificationLevel active =
                GroupMemberPreferences.getNotificationLevel(this, groupId);
        int checkedIndex = active.ordinal();

        trackSheet(LoopiBottomSheets.showSingleChoice(
                this,
                "Quản lý thông báo",
                currentGroup.getName(),
                labels,
                checkedIndex,
                index -> {
                    if (index < 0 || index >= levels.length) return;
                    GroupMemberPreferences.NotificationLevel picked = levels[index];
                    GroupMemberPreferences.setNotificationLevel(this, groupId, picked);
                    Toast.makeText(this,
                            "Thông báo nhóm: " + picked.shortLabel,
                            Toast.LENGTH_SHORT).show();
                }));
    }

    private void confirmLeaveGroup() {
        if (currentGroup == null || isFinishing() || isDestroyed()) return;
        showTrackedAlert(LoopiDialogs.destructive(this)
                .setTitle("Rời khỏi nhóm?")
                .setMessage("Bạn sẽ ngừng làm thành viên của \"" + currentGroup.getName()
                        + "\". Bạn vẫn có thể tham gia lại sau này.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Rời nhóm", (d, w) -> handleJoinToggle())
                .show());
    }

    private void selectGroupSectionTab(int nextTab) {
        if (binding == null) return;
        dismissActiveDropdown();
        if (this.activeSectionTab == nextTab) return;
        this.activeSectionTab = nextTab;
        updateSectionTabStyles();
        renderFeed();
    }

    private void updateSectionTabStyles() {
        if (binding == null) return;
        boolean isAbout = activeSectionTab == SECTION_TAB_ABOUT;
        boolean isDiscussion = activeSectionTab == SECTION_TAB_DISCUSSION;
        int activeColor = ContextCompat.getColor(this, R.color.loopi_primary);
        int inactiveColor = ContextCompat.getColor(this, R.color.fb_text_secondary);

        binding.tvTabGroupAbout.setTextColor(isAbout ? activeColor : inactiveColor);
        binding.indicatorTabGroupAbout.setVisibility(isAbout ? View.VISIBLE : View.INVISIBLE);

        binding.tvTabGroupDiscussion.setTextColor(isDiscussion ? activeColor : inactiveColor);
        binding.indicatorTabGroupDiscussion.setVisibility(isDiscussion ? View.VISIBLE : View.INVISIBLE);

        binding.layoutDiscussionHeaderBlock.setVisibility(isDiscussion ? View.VISIBLE : View.GONE);
        binding.scrollGroupAbout.setVisibility(isAbout ? View.VISIBLE : View.GONE);
    }

    private void renderAboutSection() {
        if (binding == null || currentGroup == null) return;
        String desc = currentGroup.getDescription().trim();
        binding.tvAboutGroupDescription.setText(desc.isEmpty()
                ? "Cộng đồng giao lưu, chia sẻ kinh nghiệm và trao đổi đồ dùng uy tín trên Loopi."
                : desc);

        boolean privateGroup = currentGroup.isRequireMemberApproval();
        binding.ivAboutPrivacyIcon.setImageResource(
                privateGroup ? R.drawable.cs_ic_fb_lock_filled : R.drawable.cs_ic_fb_globe_filled);
        binding.tvAboutPrivacyTitle.setText(privateGroup ? "Riêng tư · Cần duyệt" : "Công khai");
        binding.tvAboutPrivacyDesc.setText(privateGroup
                ? "Người mới cần được Quản trị viên phê duyệt để tham gia vào hội nhóm."
                : "Bất kỳ ai cũng có thể nhìn thấy mọi người trong nhóm và những gì họ đăng.");

        String area = currentGroup.getLocationScope().trim().isEmpty()
                ? "Toàn quốc" : currentGroup.getLocationScope().trim();
        String topic = currentGroup.getTopicTag().trim();
        binding.tvAboutLocationTitle.setText(topic.isEmpty() ? area : area + " · " + topic);

        String creator = currentGroup.getCreatorName().trim();
        binding.tvAboutMembersSummary.setText(creator.isEmpty()
                ? currentGroup.formatMemberCountCompact()
                : currentGroup.formatMemberCountCompact() + " · Quản trị viên: " + creator);
    }

    private void showGroupMoreDropdown(@NonNull View anchor) {
        if (currentGroup == null || isFinishing() || isDestroyed()) return;
        if (activeDropdownPopup != null && activeDropdownPopup.isShowing()) {
            dismissActiveDropdown();
            return;
        }
        dismissActiveDropdown();
        dismissActiveSheet();
        dismissActiveAlert();

        PopupFbGroupMoreMenuBinding moreBinding =
                PopupFbGroupMoreMenuBinding.inflate(getLayoutInflater());
        moreBinding.tvGroupMoreMembersSub.setText(currentGroup.formatMemberCountCompact());

        int mediaCount = 0;
        for (PostItem p : groupPosts) {
            if (p != null && p.getImageUris() != null) {
                mediaCount += p.getImageUris().size();
            }
        }
        moreBinding.tvGroupMoreMediaSub.setText(mediaCount > 0
                ? mediaCount + " hình ảnh trong nhóm"
                : "Ảnh bài đăng trong nhóm");

        final PopupWindow popup = new PopupWindow(
                moreBinding.getRoot(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);

        int activeColor = ContextCompat.getColor(this, R.color.loopi_primary);
        int inactiveColor = ContextCompat.getColor(this, R.color.fb_text_secondary);
        binding.tvTabGroupMore.setTextColor(activeColor);
        ImageViewCompat.setImageTintList(
                binding.ivTabGroupMoreCaret, ColorStateList.valueOf(activeColor));

        popup.setOnDismissListener(() -> {
            if (activeDropdownPopup == popup) {
                activeDropdownPopup = null;
            }
            if (binding != null && !isFinishing() && !isDestroyed()) {
                binding.tvTabGroupMore.setTextColor(inactiveColor);
                ImageViewCompat.setImageTintList(
                        binding.ivTabGroupMoreCaret, ColorStateList.valueOf(inactiveColor));
            }
        });

        moreBinding.rowGroupMoreMembers.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            popup.dismiss();
            showMembersDialog();
        });
        moreBinding.rowGroupMoreMedia.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            popup.dismiss();
            showGroupMediaSheet();
        });
        moreBinding.rowGroupMoreSearch.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            popup.dismiss();
            showSearchInGroupSheet();
        });

        activeDropdownPopup = popup;
        float d = getResources().getDisplayMetrics().density;
        popup.showAsDropDown(anchor, -Math.round(80 * d), 0);
    }

    private void showSearchInGroupSheet() {
        if (currentGroup == null || isFinishing() || isDestroyed()) return;
        float d = getResources().getDisplayMetrics().density;
        View[] rootHolder = new View[1];
        BottomSheetDialog dialog = createFacebookSheet(
                "Tìm trong nhóm", currentGroup.getName(), rootHolder);
        LinearLayout container = rootHolder[0].findViewById(R.id.layoutSheetContainer);

        LinearLayout searchBox = new LinearLayout(this);
        searchBox.setOrientation(LinearLayout.HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setBackgroundResource(R.drawable.bg_fb_search_pill);
        int padH = Math.round(14 * d);
        searchBox.setPadding(padH, 0, padH, 0);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(46 * d));
        sbLp.bottomMargin = Math.round(12 * d);
        searchBox.setLayoutParams(sbLp);

        ImageView ivSearch = new ImageView(this);
        int iconSz = Math.round(18 * d);
        ivSearch.setLayoutParams(new LinearLayout.LayoutParams(iconSz, iconSz));
        ivSearch.setImageResource(R.drawable.cs_ic_search);
        ImageViewCompat.setImageTintList(ivSearch,
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.fb_text_secondary)));
        searchBox.addView(ivSearch);

        EditText etQuery = new EditText(this);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        etLp.setMarginStart(Math.round(10 * d));
        etQuery.setLayoutParams(etLp);
        etQuery.setBackground(null);
        etQuery.setHint("Tìm bài đăng, sản phẩm trong nhóm…");
        etQuery.setSingleLine(true);
        etQuery.setInputType(InputType.TYPE_CLASS_TEXT);
        etQuery.setTextSize(14f);
        etQuery.setTextColor(ContextCompat.getColor(this, R.color.fb_text_primary));
        etQuery.setHintTextColor(ContextCompat.getColor(this, R.color.fb_text_secondary));
        applyFont(etQuery, false);
        searchBox.addView(etQuery);
        container.addView(searchBox);

        LinearLayout resultsList = new LinearLayout(this);
        resultsList.setOrientation(LinearLayout.VERTICAL);
        resultsList.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        container.addView(resultsList);

        Runnable renderResults = () -> {
            resultsList.removeAllViews();
            String q = ListingText.normalize(
                    etQuery.getText() == null ? "" : etQuery.getText().toString());
            List<PostItem> matched = new ArrayList<>();
            for (PostItem p : groupPosts) {
                if (p == null) continue;
                if (q.isEmpty()
                        || ListingText.normalize(p.getTitle()).contains(q)
                        || ListingText.normalize(p.getDescription()).contains(q)
                        || ListingText.normalize(p.getContactName()).contains(q)) {
                    matched.add(p);
                }
            }
            if (matched.isEmpty()) {
                resultsList.addView(buildSheetEmptyCard(
                        R.drawable.cs_ic_search,
                        "Không tìm thấy bài viết phù hợp",
                        "Hãy thử từ khóa khác trong nhóm \"" + currentGroup.getName() + "\".",
                        d));
                return;
            }
            for (PostItem post : matched) {
                LinearLayout card = buildSheetCard(d, 12, 8);
                card.setClickable(true);
                card.setFocusable(true);
                TextView tvTitle = createSheetTextView(
                        post.getTitle(), R.color.fb_text_primary, 14.5f, true, 0, d);
                tvTitle.setMaxLines(2);
                tvTitle.setEllipsize(TextUtils.TruncateAt.END);
                card.addView(tvTitle);

                String pricePart = post.getPrice() == null || post.getPrice().trim().isEmpty()
                        ? "" : post.getPrice().trim() + " · ";
                TextView tvMeta = createSheetTextView(
                        pricePart + post.getContactName(),
                        R.color.fb_text_secondary, 12.5f, false, 3, d);
                card.addView(tvMeta);

                card.setOnClickListener(v -> {
                    dialog.dismiss();
                    onOpenPost(post, false);
                });
                resultsList.addView(card);
            }
        };

        renderResults.run();
        etQuery.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                renderResults.run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        dialog.show();
    }

    private void showGroupMediaSheet() {
        if (currentGroup == null || isFinishing() || isDestroyed()) return;
        float d = getResources().getDisplayMetrics().density;
        List<PostItem> photoPosts = new ArrayList<>();
        for (PostItem p : groupPosts) {
            if (p != null && p.getImageUris() != null && !p.getImageUris().isEmpty()) {
                photoPosts.add(p);
            }
        }
        String subtitle = currentGroup.getName() + " · " + photoPosts.size() + " bài viết có ảnh";
        View[] rootHolder = new View[1];
        BottomSheetDialog dialog = createFacebookSheet("File phương tiện", subtitle, rootHolder);
        LinearLayout container = rootHolder[0].findViewById(R.id.layoutSheetContainer);

        if (photoPosts.isEmpty()) {
            container.addView(buildSheetEmptyCard(
                    R.drawable.cs_ic_image_gallery,
                    "Chưa có hình ảnh nào",
                    "Hình ảnh từ các bài chia sẻ trong nhóm sẽ hiển thị tại đây.",
                    d));
        } else {
            for (PostItem post : photoPosts) {
                LinearLayout card = buildSheetCard(d, 10, 10);
                card.setClickable(true);
                card.setFocusable(true);

                ImageView iv = new ImageView(this);
                LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.round(168 * d));
                iv.setLayoutParams(imgLp);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackgroundResource(R.drawable.bg_fb_nav_skeleton_10);
                iv.setClipToOutline(true);
                String firstUri = post.getImageUris().get(0);
                Glide.with(iv).load(Uri.parse(firstUri)).centerCrop().into(iv);
                card.addView(iv);

                TextView tvCaption = createSheetTextView(
                        post.getTitle(), R.color.fb_text_primary, 14f, true, 8, d);
                tvCaption.setMaxLines(2);
                tvCaption.setEllipsize(TextUtils.TruncateAt.END);
                card.addView(tvCaption);

                TextView tvAuthor = createSheetTextView(
                        "Đăng bởi " + post.getContactName(), R.color.fb_text_secondary, 12f, false, 2, d);
                card.addView(tvAuthor);

                card.setOnClickListener(v -> {
                    dialog.dismiss();
                    onOpenPost(post, false);
                });
                container.addView(card);
            }
        }
        dialog.show();
    }

    private void dismissActiveDropdown() {
        if (activeDropdownPopup != null) {
            if (activeDropdownPopup.isShowing()) {
                activeDropdownPopup.dismiss();
            }
            activeDropdownPopup = null;
        }
    }

    private void showAdminQuickMenu() {
        if (currentGroup == null || !isCurrentUserGroupAdmin()) return;
        List<LoopiBottomSheets.ActionItem> items = new ArrayList<>();
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Thành viên & Yêu cầu tham gia" + (pendingMemberCount > 0 ? " (" + pendingMemberCount + ")" : ""),
                "Phê duyệt yêu cầu mới và quản lý danh sách thành viên",
                R.drawable.cs_ic_groups,
                this::showMembersDialog));
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Duyệt bài viết chờ đăng" + (pendingPostCount > 0 ? " (" + pendingPostCount + ")" : ""),
                "Xem và duyệt bài viết trước khi hiển thị lên bảng tin",
                R.drawable.ic_form_check,
                this::showPendingPostsDialog));
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Cài đặt nhóm & Quyền duyệt",
                "Đổi tên, mô tả, khu vực và chế độ kiểm duyệt",
                R.drawable.ic_account_edit,
                this::showGroupSettingsDialog));
        items.add(LoopiBottomSheets.ActionItem.danger(
                "Đóng / Giải tán nhóm",
                "Ngừng hoạt động nhóm vĩnh viễn",
                R.drawable.ic_form_delete,
                this::confirmCloseGroup));
        trackSheet(LoopiBottomSheets.showActions(
                this, "Quản lý nhóm", currentGroup.getName(), items, null));
    }

    private void showMembersDialog() {
        if (currentGroup == null) return;
        repository.loadGroupMembers(currentGroup.getId())
                .addOnSuccessListener(this, members -> {
                    if (isFinishing() || isDestroyed()) return;
                    renderMembersDialog(members);
                })
                .addOnFailureListener(this, err -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, "Không thể tải danh sách thành viên.", Toast.LENGTH_SHORT).show();
                });
    }

    private void trackSheet(@NonNull BottomSheetDialog dialog) {
        dismissActiveSheet();
        dialog.setOnDismissListener(d -> {
            if (activeSheetDialog == dialog) activeSheetDialog = null;
        });
        activeSheetDialog = dialog;
    }

    private void showTrackedAlert(@NonNull AlertDialog dialog) {
        dismissActiveAlert();
        dialog.setOnDismissListener(d -> {
            if (activeAlertDialog == dialog) activeAlertDialog = null;
        });
        activeAlertDialog = dialog;
    }

    private void dismissActiveSheet() {
        if (activeSheetDialog != null) {
            if (activeSheetDialog.isShowing()) {
                activeSheetDialog.dismiss();
            }
            activeSheetDialog = null;
        }
    }

    private void dismissActiveAlert() {
        if (activeAlertDialog != null) {
            if (activeAlertDialog.isShowing()) {
                activeAlertDialog.dismiss();
            }
            activeAlertDialog = null;
        }
    }

    private void applyFont(@NonNull TextView view, boolean bold) {
        if (bold && baseFontBold != null) {
            view.setTypeface(baseFontBold);
        } else if (!bold && baseFontNormal != null) {
            view.setTypeface(baseFontNormal);
        } else {
            view.setTypeface(view.getTypeface(), bold ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private LinearLayout buildSheetCard(float d, int padDp, int bottomMarginDp) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_fb_sheet_card);
        card.setClipToOutline(true);
        int p = Math.round(padDp * d);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = Math.round(bottomMarginDp * d);
        card.setLayoutParams(cardLp);
        return card;
    }

    private TextView createSheetTextView(@NonNull CharSequence text,
                                         int colorRes,
                                         float sizeSp,
                                         boolean bold,
                                         int topMarginDp,
                                         float d) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(ContextCompat.getColor(this, colorRes));
        tv.setTextSize(sizeSp);
        applyFont(tv, bold);
        if (topMarginDp > 0) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Math.round(topMarginDp * d);
            tv.setLayoutParams(lp);
        }
        return tv;
    }

    private BottomSheetDialog createFacebookSheet(@NonNull CharSequence title,
                                                  @Nullable CharSequence subtitle,
                                                  @NonNull View[] outRootHolder) {
        dismissActiveSheet();
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View root = getLayoutInflater().inflate(R.layout.sheet_fb_picker, null);
        root.setBackgroundResource(R.drawable.bg_fb_sheet_surface);

        TextView tvTitle = root.findViewById(R.id.tvSheetTitle);
        TextView tvSub = root.findViewById(R.id.tvSheetSubtitle);
        View btnClose = root.findViewById(R.id.btnSheetClose);
        View btnCancel = root.findViewById(android.R.id.button2);

        tvTitle.setText(title);
        if (subtitle != null && subtitle.length() > 0) {
            tvSub.setText(subtitle);
            tvSub.setVisibility(View.VISIBLE);
        } else {
            tvSub.setVisibility(View.GONE);
        }
        btnClose.setOnClickListener(v -> dialog.dismiss());
        btnCancel.setVisibility(View.GONE);

        dialog.setContentView(root);
        LoopiBottomSheets.configureExpanded(dialog);
        trackSheet(dialog);
        outRootHolder[0] = root;
        return dialog;
    }

    private void renderMembersDialog(@NonNull List<GroupMember> members) {
        boolean isAdmin = isCurrentUserGroupAdmin();
        float d = getResources().getDisplayMetrics().density;

        List<GroupMember> pending = new ArrayList<>();
        List<GroupMember> active = new ArrayList<>();
        for (GroupMember m : members) {
            if (m.isPending()) pending.add(m);
            else active.add(m);
        }

        String subtitle = currentGroup.getName() + " · " + active.size() + " thành viên"
                + (isAdmin && !pending.isEmpty() ? " · " + pending.size() + " chờ duyệt" : "");
        View[] rootHolder = new View[1];
        BottomSheetDialog dialog = createFacebookSheet("Thành viên nhóm", subtitle, rootHolder);
        LinearLayout list = rootHolder[0].findViewById(R.id.layoutSheetContainer);

        if (isAdmin && !pending.isEmpty()) {
            addSectionLabel(list, "Yêu cầu chờ duyệt (" + pending.size() + ")", d, true);
            for (GroupMember m : pending) {
                list.addView(buildMemberRow(m, true, isAdmin, d, dialog));
            }
        }

        addSectionLabel(list, "Thành viên đang hoạt động (" + active.size() + ")", d, false);
        if (active.isEmpty()) {
            list.addView(buildSheetEmptyCard(
                    R.drawable.cs_ic_groups,
                    "Chưa có thành viên nào",
                    "Các thành viên tham gia nhóm sẽ hiển thị tại đây.",
                    d));
        } else {
            for (GroupMember m : active) {
                list.addView(buildMemberRow(m, false, isAdmin, d, dialog));
            }
        }

        dialog.show();
    }

    private void addSectionLabel(@NonNull LinearLayout container, @NonNull String title,
                                 float d, boolean highlight) {
        TextView tv = createSheetTextView(title,
                highlight ? R.color.loopi_primary : R.color.fb_text_secondary, 13f, true, 0, d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(6 * d);
        lp.bottomMargin = Math.round(8 * d);
        lp.setMarginStart(Math.round(4 * d));
        container.addView(tv, lp);
    }

    private View buildMemberRow(@NonNull GroupMember member, boolean isPending,
                                boolean viewerIsAdmin, float d,
                                @NonNull BottomSheetDialog sheet) {
        boolean isGroupAdminRow = member.isOwner() || currentGroup.isOwnedBy(member.getUid());

        LinearLayout card = buildSheetCard(d, 12, 8);

        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(headerRow);

        TextView tvAvatar = new TextView(this);
        int avatarSize = Math.round(40 * d);
        tvAvatar.setLayoutParams(new LinearLayout.LayoutParams(avatarSize, avatarSize));
        tvAvatar.setGravity(Gravity.CENTER);
        tvAvatar.setIncludeFontPadding(false);
        tvAvatar.setText(memberInitials(member.getDisplayName()));
        tvAvatar.setTextSize(13.5f);
        applyFont(tvAvatar, true);
        boolean accentAvatar = isGroupAdminRow || isPending;
        tvAvatar.setBackgroundResource(accentAvatar
                ? R.drawable.bg_fb_icon_circle_blue : R.drawable.bg_fb_icon_circle);
        tvAvatar.setTextColor(ContextCompat.getColor(this,
                accentAvatar ? R.color.loopi_primary : R.color.fb_text_primary));
        headerRow.addView(tvAvatar);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        infoLp.setMarginStart(Math.round(12 * d));
        headerRow.addView(info, infoLp);

        TextView tvName = createSheetTextView(member.getDisplayName(), R.color.fb_text_primary, 14.5f, true, 0, d);
        tvName.setMaxLines(1);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(tvName);

        TextView tvRole = createSheetTextView(
                isPending ? "Đang chờ duyệt tham gia"
                        : isGroupAdminRow ? "Quản trị viên nhóm" : "Thành viên",
                (isGroupAdminRow || isPending) ? R.color.loopi_primary : R.color.fb_text_secondary,
                12f, isGroupAdminRow, 0, d);
        LinearLayout.LayoutParams roleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        roleLp.topMargin = Math.round(2 * d);
        info.addView(tvRole, roleLp);

        if (viewerIsAdmin && isPending) {
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            actLp.topMargin = Math.round(10 * d);
            card.addView(actions, actLp);

            TextView btnApprove = buildSheetActionButton("Duyệt", SheetButtonStyle.PRIMARY, d, true, false);
            TextView btnReject = buildSheetActionButton("Từ chối", SheetButtonStyle.DANGER_SOFT, d, true, true);
            btnApprove.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                btnApprove.setEnabled(false);
                btnReject.setEnabled(false);
                repository.approveMemberRequest(currentGroup, member.getUid())
                        .addOnSuccessListener(this, updated -> {
                            if (isFinishing() || isDestroyed()) return;
                            currentGroup = updated;
                            if (sheet.isShowing()) sheet.dismiss();
                            Toast.makeText(this, "Đã duyệt " + member.getDisplayName() + " vào nhóm", Toast.LENGTH_SHORT).show();
                            refreshGroupAndFeed(true);
                            showMembersDialog();
                        })
                        .addOnFailureListener(this, e -> {
                            if (isFinishing() || isDestroyed()) return;
                            btnApprove.setEnabled(true);
                            btnReject.setEnabled(true);
                            Toast.makeText(this, "Chưa thể duyệt yêu cầu.", Toast.LENGTH_SHORT).show();
                        });
            });
            btnReject.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                btnApprove.setEnabled(false);
                btnReject.setEnabled(false);
                repository.removeOrRejectMember(currentGroup, member)
                        .addOnSuccessListener(this, updated -> {
                            if (isFinishing() || isDestroyed()) return;
                            if (sheet.isShowing()) sheet.dismiss();
                            Toast.makeText(this, "Đã từ chối yêu cầu của " + member.getDisplayName(), Toast.LENGTH_SHORT).show();
                            refreshGroupAndFeed(true);
                            showMembersDialog();
                        })
                        .addOnFailureListener(this, e -> {
                            if (isFinishing() || isDestroyed()) return;
                            btnApprove.setEnabled(true);
                            btnReject.setEnabled(true);
                            Toast.makeText(this, "Chưa thể từ chối yêu cầu.", Toast.LENGTH_SHORT).show();
                        });
            });
            actions.addView(btnApprove);
            actions.addView(btnReject);
        } else if (viewerIsAdmin && !isGroupAdminRow) {
            TextView btnManage = buildSheetActionButton("Quản lý", SheetButtonStyle.SECONDARY, d, false, true);
            btnManage.setOnClickListener(v -> {
                sheet.dismiss();
                showMemberAdminActions(member);
            });
            headerRow.addView(btnManage);
        }
        return card;
    }

    private enum SheetButtonStyle { PRIMARY, SECONDARY, DANGER_SOFT }

    private TextView buildSheetActionButton(@NonNull String text,
                                            @NonNull SheetButtonStyle style,
                                            float d,
                                            boolean fillWeight,
                                            boolean addStartMargin) {
        TextView btn = new TextView(this);
        btn.setText(text);
        btn.setTextSize(13f);
        applyFont(btn, true);
        btn.setGravity(Gravity.CENTER);
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setMinHeight(Math.round(40 * d));
        int h = Math.round(14 * d);
        int v = Math.round(8 * d);
        btn.setPadding(h, v, h, v);

        if (style == SheetButtonStyle.PRIMARY) {
            btn.setBackgroundResource(R.drawable.bg_fb_primary_btn);
            btn.setTextColor(Color.WHITE);
        } else if (style == SheetButtonStyle.DANGER_SOFT) {
            btn.setBackgroundResource(R.drawable.bg_fb_nav_danger_soft_btn);
            btn.setTextColor(ContextCompat.getColor(this, R.color.loopi_form_error));
        } else {
            btn.setBackgroundResource(R.drawable.bg_fb_secondary_btn);
            btn.setTextColor(ContextCompat.getColor(this, R.color.fb_text_primary));
        }

        LinearLayout.LayoutParams lp = fillWeight
                ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (addStartMargin) {
            lp.setMarginStart(Math.round(8 * d));
        }
        btn.setLayoutParams(lp);
        return btn;
    }

    private View buildSheetEmptyCard(int iconRes, @NonNull String title, @NonNull String body, float d) {
        LinearLayout card = buildSheetCard(d, 20, 8);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(Math.round(20 * d), Math.round(26 * d), Math.round(20 * d), Math.round(24 * d));

        FrameLayout iconWell = new FrameLayout(this);
        int wellSize = Math.round(56 * d);
        iconWell.setLayoutParams(new LinearLayout.LayoutParams(wellSize, wellSize));
        iconWell.setBackgroundResource(R.drawable.bg_fb_icon_circle_blue);
        ImageView iv = new ImageView(this);
        int iconSize = Math.round(26 * d);
        iv.setLayoutParams(new FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER));
        iv.setImageResource(iconRes);
        ImageViewCompat.setImageTintList(iv, ColorStateList.valueOf(ContextCompat.getColor(this, R.color.loopi_primary)));
        iconWell.addView(iv);
        card.addView(iconWell);

        TextView tvTitle = createSheetTextView(title, R.color.fb_text_primary, 15.5f, true, 14, d);
        tvTitle.setGravity(Gravity.CENTER);
        card.addView(tvTitle);

        TextView tvBody = createSheetTextView(body, R.color.fb_text_secondary, 13.5f, false, 6, d);
        tvBody.setGravity(Gravity.CENTER);
        tvBody.setLineSpacing(Math.round(3 * d), 1f);
        card.addView(tvBody);

        return card;
    }

    private static String memberInitials(@Nullable String name) {
        if (name == null || name.trim().isEmpty()) return "TV";
        String[] parts = WHITESPACE_PATTERN.split(name.trim());
        if (parts.length == 1) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(Locale.ROOT);
        }
        String first = parts[0].substring(0, 1);
        String last = parts[parts.length - 1].substring(0, 1);
        return (first + last).toUpperCase(Locale.ROOT);
    }

    private void showMemberAdminActions(@NonNull GroupMember member) {
        List<LoopiBottomSheets.ActionItem> items = new ArrayList<>();
        items.add(LoopiBottomSheets.ActionItem.standard(
                "Chuyển quyền Quản trị viên cho " + member.getDisplayName(),
                "Người này sẽ trở thành Quản trị viên của nhóm",
                R.drawable.cs_ic_user,
                () -> showTrackedAlert(LoopiDialogs.builder(this)
                        .setTitle("Chuyển quyền Quản trị viên?")
                        .setMessage("Sau khi chuyển, \"" + member.getDisplayName()
                                + "\" sẽ là Quản trị viên duy nhất của nhóm và bạn trở thành thành viên thường.")
                        .setNegativeButton("Hủy", null)
                        .setPositiveButton("Chuyển quyền", (dlg, w) ->
                                repository.transferOwnership(currentGroup, member)
                                        .addOnSuccessListener(this, updated -> {
                                            if (isFinishing() || isDestroyed()) return;
                                            currentGroup = updated;
                                            renderGroupHeader();
                                            refreshGroupAndFeed(true);
                                            Toast.makeText(this, "Đã chuyển quyền Quản trị viên!", Toast.LENGTH_SHORT).show();
                                        })
                                        .addOnFailureListener(this, err -> {
                                            if (isFinishing() || isDestroyed()) return;
                                            Toast.makeText(this, "Chưa thể chuyển quyền Quản trị viên.", Toast.LENGTH_SHORT).show();
                                        }))
                        .show())));
        items.add(LoopiBottomSheets.ActionItem.danger(
                "Mời " + member.getDisplayName() + " rời khỏi nhóm",
                "Gỡ khỏi danh sách thành viên hiện tại",
                R.drawable.ic_form_delete,
                () -> showTrackedAlert(LoopiDialogs.destructive(this)
                        .setTitle("Mời thành viên rời nhóm?")
                        .setMessage("Xóa \"" + member.getDisplayName() + "\" khỏi danh sách thành viên của nhóm.")
                        .setNegativeButton("Hủy", null)
                        .setPositiveButton("Xóa khỏi nhóm", (dlg, w) ->
                                repository.removeOrRejectMember(currentGroup, member)
                                        .addOnSuccessListener(this, updated -> {
                                            if (isFinishing() || isDestroyed()) return;
                                            currentGroup = updated;
                                            renderGroupHeader();
                                            refreshGroupAndFeed(true);
                                            Toast.makeText(this, "Đã mời thành viên rời nhóm.", Toast.LENGTH_SHORT).show();
                                        })
                                        .addOnFailureListener(this, err -> {
                                            if (isFinishing() || isDestroyed()) return;
                                            Toast.makeText(this, "Không thể xóa thành viên.", Toast.LENGTH_SHORT).show();
                                        }))
                        .show())));
        trackSheet(LoopiBottomSheets.showActions(
                this, member.getDisplayName(), "Quản lý thành viên nhóm", items, null));
    }

    private void showPendingPostsDialog() {
        if (currentGroup == null || !isCurrentUserGroupAdmin()) return;
        repository.loadPendingGroupListings(currentGroup.getId(), true)
                .addOnSuccessListener(this, pendingPosts -> {
                    if (isFinishing() || isDestroyed()) return;
                    renderPendingPostsDialog(pendingPosts);
                })
                .addOnFailureListener(this, err -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, "Không thể tải danh sách bài chờ duyệt.", Toast.LENGTH_SHORT).show();
                });
    }

    private void renderPendingPostsDialog(@NonNull List<PostItem> pendingPosts) {
        float d = getResources().getDisplayMetrics().density;
        String sheetTitle = pendingPosts.isEmpty()
                ? "Duyệt bài viết"
                : "Bài viết chờ duyệt (" + pendingPosts.size() + ")";
        View[] rootHolder = new View[1];
        BottomSheetDialog dialog = createFacebookSheet(sheetTitle, currentGroup.getName(), rootHolder);
        LinearLayout list = rootHolder[0].findViewById(R.id.layoutSheetContainer);

        if (pendingPosts.isEmpty()) {
            View emptyCard = buildSheetEmptyCard(
                    R.drawable.ic_form_check,
                    "Không có bài viết chờ duyệt",
                    currentGroup.isRequirePostApproval()
                            ? "Hiện không có bài viết nào đang chờ duyệt trong nhóm."
                            : "Nhóm đang tắt chế độ duyệt bài. Bạn có thể bật trong Cài đặt nhóm.",
                    d);
            list.addView(emptyCard);
            if (!currentGroup.isRequirePostApproval() && emptyCard instanceof LinearLayout) {
                TextView btnSettings = buildSheetActionButton(
                        "Mở cài đặt nhóm", SheetButtonStyle.SECONDARY, d, false, false);
                LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                btnLp.topMargin = Math.round(16 * d);
                btnSettings.setLayoutParams(btnLp);
                btnSettings.setOnClickListener(v -> {
                    dialog.dismiss();
                    showGroupSettingsDialog();
                });
                ((LinearLayout) emptyCard).addView(btnSettings);
            }
            dialog.show();
            return;
        }

        TypedValue rippleAttr = new TypedValue();
        boolean hasRipple = getTheme().resolveAttribute(
                android.R.attr.selectableItemBackground, rippleAttr, true);
        int rippleResId = hasRipple ? rippleAttr.resourceId : 0;

        for (PostItem post : pendingPosts) {
            list.addView(buildPendingPostCard(post, d, rippleResId, dialog));
        }
        dialog.show();
    }

    private LinearLayout buildPendingPostCard(@NonNull PostItem post,
                                              float d,
                                              int rippleResId,
                                              @NonNull BottomSheetDialog dialog) {
        LinearLayout card = buildSheetCard(d, 14, 10);

        LinearLayout bodyArea = new LinearLayout(this);
        bodyArea.setOrientation(LinearLayout.VERTICAL);
        bodyArea.setClickable(true);
        bodyArea.setFocusable(true);
        if (rippleResId != 0) {
            bodyArea.setBackgroundResource(rippleResId);
        }
        bodyArea.setOnClickListener(v -> startActivity(
                new Intent(this, ProductDetailsActivity.class).putExtra("POST_ITEM", post)));
        card.addView(bodyArea);

        TextView tvTitle = createSheetTextView(post.getTitle(), R.color.fb_text_primary, 15f, true, 0, d);
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        bodyArea.addView(tvTitle);

        TextView tvMeta = createSheetTextView(
                post.getContactName() + " · " + post.getLocation(), R.color.fb_text_secondary, 12.5f, false, 4, d);
        tvMeta.setMaxLines(1);
        tvMeta.setEllipsize(TextUtils.TruncateAt.END);
        bodyArea.addView(tvMeta);

        bodyArea.addView(createSheetTextView(
                PostAdapter.formatCardPrice(post), R.color.loopi_primary, 13.5f, true, 4, d));
        bodyArea.addView(createSheetTextView(
                "Chạm để xem chi tiết bài đăng ›", R.color.fb_text_secondary, 11.5f, false, 4, d));

        View divider = new View(this);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(d)));
        divLp.topMargin = Math.round(10 * d);
        divLp.bottomMargin = Math.round(10 * d);
        divider.setLayoutParams(divLp);
        divider.setBackgroundColor(ContextCompat.getColor(this, R.color.fb_circle_btn));
        card.addView(divider);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        card.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView btnReject = buildSheetActionButton("Từ chối", SheetButtonStyle.DANGER_SOFT, d, true, false);
        TextView btnApprove = buildSheetActionButton("Duyệt đăng", SheetButtonStyle.PRIMARY, d, true, true);
        btnReject.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            handlePendingPostModeration(post, false, btnReject, btnApprove, dialog);
        });
        btnApprove.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            handlePendingPostModeration(post, true, btnReject, btnApprove, dialog);
        });

        actions.addView(btnReject);
        actions.addView(btnApprove);
        return card;
    }

    private void handlePendingPostModeration(@NonNull PostItem post,
                                             boolean approve,
                                             @NonNull TextView btnReject,
                                             @NonNull TextView btnApprove,
                                             @NonNull BottomSheetDialog dialog) {
        btnReject.setEnabled(false);
        btnApprove.setEnabled(false);
        repository.moderateGroupPost(post.getId(), approve)
                .addOnSuccessListener(this, ignored -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (dialog.isShowing()) dialog.dismiss();
                    Toast.makeText(this,
                            approve ? "Đã duyệt hiển thị bài viết!" : "Đã từ chối bài viết.",
                            Toast.LENGTH_SHORT).show();
                    refreshGroupAndFeed(true);
                })
                .addOnFailureListener(this, err -> {
                    if (isFinishing() || isDestroyed()) return;
                    btnReject.setEnabled(true);
                    btnApprove.setEnabled(true);
                    Toast.makeText(this,
                            approve ? "Chưa thể duyệt bài viết." : "Chưa thể từ chối bài viết.",
                            Toast.LENGTH_SHORT).show();
                });
    }

    private void showGroupSettingsDialog() {
        if (currentGroup == null || !isCurrentUserGroupAdmin()) return;
        dismissActiveSheet();
        SheetFbGroupFormBinding sheet = SheetFbGroupFormBinding.inflate(getLayoutInflater());
        BottomSheetDialog dialog = new BottomSheetDialog(this);

        sheet.tvGroupFormTitle.setText("Cài đặt nhóm");
        sheet.tvGroupFormSubtitle.setText(currentGroup.getName());
        sheet.etGroupName.setText(currentGroup.getName());
        sheet.etGroupTopic.setText(currentGroup.getTopicTag());
        sheet.etGroupLocation.setText(currentGroup.getLocationScope());
        sheet.etGroupDesc.setText(currentGroup.getDescription());
        sheet.swGroupMemberApproval.setChecked(currentGroup.isRequireMemberApproval());
        sheet.swGroupPostApproval.setChecked(currentGroup.isRequirePostApproval());
        sheet.btnSubmitGroupForm.setText("Lưu thay đổi");
        sheet.btnCloseGroupAction.setVisibility(View.VISIBLE);

        sheet.btnCloseGroupForm.setOnClickListener(v -> dialog.dismiss());
        TextWatcher clearErrorWatcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                sheet.inputGroupName.setError(null);
                sheet.inputGroupDesc.setError(null);
                sheet.tvGroupFormError.setVisibility(View.GONE);
            }
            @Override public void afterTextChanged(Editable s) {}
        };
        sheet.etGroupName.addTextChangedListener(clearErrorWatcher);
        sheet.etGroupDesc.addTextChangedListener(clearErrorWatcher);
        sheet.inputGroupLocation.setEndIconOnClickListener(v ->
                VietnamLocations.showSearchableLocationDialog(
                        this,
                        "Chọn phạm vi khu vực",
                        true,
                        sheet.etGroupLocation.getText() == null ? "" : sheet.etGroupLocation.getText().toString(),
                        picked -> {
                            if (dialog.isShowing()) sheet.etGroupLocation.setText(picked);
                        }));
        sheet.btnCloseGroupAction.setOnClickListener(v -> {
            dialog.dismiss();
            confirmCloseGroup();
        });
        sheet.btnSubmitGroupForm.setOnClickListener(v -> {
            String name = sheet.etGroupName.getText() == null ? "" : sheet.etGroupName.getText().toString().trim();
            String topic = sheet.etGroupTopic.getText() == null ? "" : sheet.etGroupTopic.getText().toString().trim();
            String loc = sheet.etGroupLocation.getText() == null ? "" : sheet.etGroupLocation.getText().toString().trim();
            String desc = sheet.etGroupDesc.getText() == null ? "" : sheet.etGroupDesc.getText().toString().trim();
            sheet.inputGroupName.setError(null);
            sheet.inputGroupDesc.setError(null);
            sheet.tvGroupFormError.setVisibility(View.GONE);
            if (name.length() < 4) {
                sheet.inputGroupName.setError("Tên nhóm phải từ 4 ký tự trở lên");
                sheet.etGroupName.requestFocus();
                return;
            }
            if (desc.isEmpty()) {
                sheet.inputGroupDesc.setError("Vui lòng nhập mô tả ngắn cho nhóm");
                sheet.etGroupDesc.requestFocus();
                return;
            }
            v.setEnabled(false);
            repository.updateGroupSettings(currentGroup, name, desc, topic, loc,
                    sheet.swGroupMemberApproval.isChecked(), sheet.swGroupPostApproval.isChecked())
                    .addOnSuccessListener(this, updated -> {
                        if (isFinishing() || isDestroyed()) return;
                        if (dialog.isShowing()) dialog.dismiss();
                        currentGroup = updated;
                        renderGroupHeader();
                        Toast.makeText(this, "Đã lưu cài đặt nhóm.", Toast.LENGTH_SHORT).show();
                    })
                    .addOnFailureListener(this, err -> {
                        if (isFinishing() || isDestroyed() || !dialog.isShowing()) return;
                        v.setEnabled(true);
                        sheet.tvGroupFormError.setText("Chưa thể lưu cài đặt nhóm. Vui lòng thử lại.");
                        sheet.tvGroupFormError.setVisibility(View.VISIBLE);
                    });
        });

        dialog.setContentView(sheet.getRoot());
        LoopiBottomSheets.configureExpanded(dialog);
        trackSheet(dialog);
        dialog.show();
    }

    private void confirmCloseGroup() {
        if (currentGroup == null || !isCurrentUserGroupAdmin()) return;
        showTrackedAlert(LoopiDialogs.destructive(this)
                .setTitle("Đóng hội nhóm này?")
                .setMessage("Nhóm \"" + currentGroup.getName() + "\" sẽ bị ẩn khỏi cộng đồng và không thể đăng bài mới.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Đóng nhóm", (d, w) ->
                        repository.closeGroupByOwner(currentGroup)
                                .addOnSuccessListener(this, ignored -> {
                                    if (isFinishing() || isDestroyed()) return;
                                    Toast.makeText(this, "Đã đóng nhóm.", Toast.LENGTH_SHORT).show();
                                    finish();
                                })
                                .addOnFailureListener(this, err -> {
                                    if (isFinishing() || isDestroyed()) return;
                                    Toast.makeText(this, "Không thể đóng nhóm.", Toast.LENGTH_SHORT).show();
                                }))
                .show());
    }

    @Override
    public void onRemovePostFromGroup(@NonNull PostItem post, int position) {
        if (!isCurrentUserGroupAdmin()) return;
        showTrackedAlert(LoopiDialogs.destructive(this)
                .setTitle("Gỡ bài khỏi nhóm?")
                .setMessage("Gỡ bài \"" + post.getTitle() + "\" khỏi nhóm \"" + currentGroup.getName() + "\"?")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Gỡ bài", (d, w) ->
                        repository.moderateGroupPost(post.getId(), false)
                                .addOnSuccessListener(this, ignored -> {
                                    if (isFinishing() || isDestroyed()) return;
                                    groupPosts.removeIf(item -> item.getId().equals(post.getId()));
                                    renderFeed();
                                    Toast.makeText(this, "Đã gỡ bài khỏi nhóm.", Toast.LENGTH_SHORT).show();
                                })
                                .addOnFailureListener(this, err -> {
                                    if (isFinishing() || isDestroyed()) return;
                                    Toast.makeText(this, "Không thể gỡ bài khỏi nhóm.", Toast.LENGTH_SHORT).show();
                                }))
                .show());
    }

    @Override
    public void onAdminRemovePost(@NonNull PostItem post, int position) {
        showTrackedAlert(LoopiDialogs.destructive(this)
                .setTitle("Gỡ bài đăng vi phạm?")
                .setMessage("Gỡ vĩnh viễn bài \"" + post.getTitle() + "\" khỏi toàn hệ thống Loopi?")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Gỡ bài", (d, w) ->
                        new AdminModerationRepository()
                                .removeListing(post.getId(), null)
                                .addOnSuccessListener(this, ignored -> {
                                    if (isFinishing() || isDestroyed()) return;
                                    groupPosts.removeIf(item -> item.getId().equals(post.getId()));
                                    renderFeed();
                                    Toast.makeText(this, "Đã gỡ bài đăng vi phạm.", Toast.LENGTH_SHORT).show();
                                })
                                .addOnFailureListener(this, err -> {
                                    if (isFinishing() || isDestroyed()) return;
                                    Toast.makeText(this, "Không thể gỡ bài đăng.", Toast.LENGTH_SHORT).show();
                                }))
                .show());
    }

    @Override
    public void onOpenPost(@NonNull PostItem post, boolean focusComments) {
        Intent intent = new Intent(this, ProductDetailsActivity.class);
        intent.putExtra("POST_ITEM", post);
        intent.putExtra(ProductDetailsActivity.EXTRA_FOCUS_COMMENTS, focusComments);
        startActivity(intent);
    }

    @Override
    public void onOpenAuthorWall(@NonNull PostItem post) {
        Intent intent = new Intent(this, UserProfileActivity.class);
        intent.putExtra("SELLER_NAME", post.getContactName());
        intent.putExtra("SELLER_UID", post.getSellerUid());
        startActivity(intent);
    }

    @Override
    public void onOpenGroup(@NonNull String groupId, @NonNull String groupName) {}

    @Override
    public void onToggleLike(@NonNull PostItem post, int position) {
        if (new FirebaseAuthGateway(this).getCurrentUser() == null) {
            promptSignIn("Đăng nhập để thả tim",
                    "Hãy đăng nhập tài khoản Loopi để thả tim và tương tác với bài viết.");
            return;
        }
        repository.toggleLike(post).addOnSuccessListener(this, updated -> {
            if (binding != null && !isFinishing() && !isDestroyed()
                    && feedAdapter != null && position >= 0 && position < feedAdapter.getItemCount()) {
                feedAdapter.notifyItemChanged(position);
            }
        });
    }

    @Override
    public void onMessageSeller(@NonNull PostItem post) {
        if (new FirebaseAuthGateway(this).getCurrentUser() == null) {
            promptSignIn("Đăng nhập để nhắn tin",
                    "Vui lòng đăng nhập tài khoản Loopi để nhắn tin trực tiếp với " + post.getContactName() + ".");
            return;
        }
        startActivity(new Intent(this, ChatDetailActivity.class).putExtra("POST_ITEM", post));
    }

    private void promptSignIn(String title, String msg) {
        showTrackedAlert(LoopiDialogs.builder(this)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("Đăng nhập", (d, w) ->
                        startActivity(new Intent(this, LoginActivity.class)))
                .setNegativeButton("Để sau", null)
                .show());
    }

    @Nullable
    @SuppressWarnings("deprecation")
    private static <T extends Serializable> T getSerializableExtraCompat(
            @Nullable Intent intent, @NonNull String key, @NonNull Class<T> clazz) {
        if (intent == null) return null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getSerializableExtra(key, clazz);
        }
        Serializable value = intent.getSerializableExtra(key);
        return clazz.isInstance(value) ? clazz.cast(value) : null;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt("active_section_tab", activeSectionTab);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        feedGeneration++;
        dismissActiveDropdown();
        dismissActiveSheet();
        dismissActiveAlert();
        if (feedAdapter != null) {
            feedAdapter.dismissActiveSnackbar();
        }
        if (binding != null) {
            SkeletonHelper.stop(binding.skeletonGroupFeed.getRoot());
            binding.rvGroupFeed.clearOnScrollListeners();
            binding.rvGroupFeed.setAdapter(null);
        }
        feedAdapter = null;
        binding = null;
        super.onDestroy();
    }
}
