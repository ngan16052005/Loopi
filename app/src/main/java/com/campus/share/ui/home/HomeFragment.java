package com.campus.share.ui.home;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.campus.share.MainActivity;
import com.campus.share.R;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.AdminModerationRepository;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.ProfileAvatarStore;
import com.campus.share.data.PublicProfileRepository;
import com.campus.share.data.SocialCommunityRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.data.UserProfileRepository;
import com.campus.share.databinding.FragmentHomeBinding;
import com.campus.share.model.PostItem;
import com.campus.share.model.PublicProfile;
import com.campus.share.model.UserProfile;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.ui.common.PaginationScrollListener;
import com.campus.share.ui.common.SkeletonHelper;
import com.campus.share.ui.common.SocialFeedAdapter;
import com.campus.share.ui.groups.GroupDetailActivity;
import com.campus.share.ui.groups.GroupMemberPreferences;
import com.campus.share.ui.post.CreatePostActivity;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.ui.profile.UserProfileActivity;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.VietnamLocations;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Facebook Android-style Social News Feed:
 * - Collapsible 1-line "Bạn đang muốn bán hay trao đổi gì?" composer + photo icon
 * - True recycling RecyclerView with Firestore cursor pagination (12 items/page)
 */
public class HomeFragment extends Fragment implements SocialFeedAdapter.Listener {

    private FragmentHomeBinding binding;
    private SocialFeedAdapter feedAdapter;
    private SocialCommunityRepository socialRepository;

    private List<PostItem> remoteFeedPosts = new ArrayList<>();
    private Set<String> likedPostIds = Collections.emptySet();
    private boolean feedLoading;
    private boolean loadingMoreListings;
    private boolean hasMoreListings;
    private DocumentSnapshot feedCursor;
    private int feedGeneration;
    private int autoFillBudget = 3;
    private int homeAppBarOffset;
    private Snackbar marketplaceError;
    private AlertDialog activeDialog;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentHomeBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        socialRepository = new SocialCommunityRepository();

        // Layer 4: True recycling 1-column Facebook Social Feed + infinite scroll
        feedAdapter = new SocialFeedAdapter(this);
        binding.rvSocialFeed.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvSocialFeed.setItemAnimator(null);
        binding.rvSocialFeed.setAdapter(feedAdapter);
        binding.footerLoadMore.tvLoadMoreLabel.setText("Đang tải thêm bài viết…");
        binding.rvSocialFeed.addOnScrollListener(new PaginationScrollListener(
                new PaginationScrollListener.Callback() {
                    @Override
                    public boolean canLoadMore() {
                        return binding != null && isAdded()
                                && hasMoreListings && !feedLoading && !loadingMoreListings;
                    }

                    @Override
                    public void onLoadMore() {
                        loadNextHomePage();
                    }
                }));
        binding.rvSocialFeed.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (binding == null || !isAdded()) return;
                if (dy < 0 && !loadingMoreListings) {
                    hideLoadMoreFooter();
                    return;
                }
                if (dy > 0 && !hasMoreListings && !feedLoading && !loadingMoreListings
                        && feedAdapter.getItemCount() > 0
                        && !recyclerView.canScrollVertically(1)
                        && recyclerView.canScrollVertically(-1)) {
                    showEndOfFeedFooter();
                }
            }
        });

        List<PostItem> cachedListings = new MarketplaceListingRepository().peekCachedActiveListings();
        if (cachedListings != null) {
            remoteFeedPosts = MarketplaceListingRepository.filterApprovedForPublicFeed(cachedListings);
        }

        // Layer 3: 1-Line Quick Compose
        View.OnClickListener openNewPost = v -> {
            if (!LoopiDialogs.requireSignIn(requireContext(),
                    "Đăng nhập để đăng bài",
                    "Vui lòng đăng nhập tài khoản Loopi để đăng bán đồ cũ, tìm đồ thất lạc hoặc tìm phòng trọ.")) {
                return;
            }
            startActivity(new Intent(requireContext(), CreatePostActivity.class));
        };
        binding.btnQuickComposeInput.setOnClickListener(openNewPost);
        binding.btnQuickPhoto.setOnClickListener(openNewPost);
        binding.btnFeedEmptyCreate.setOnClickListener(openNewPost);
        binding.btnComposeAvatar.setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).selectTab(4);
            }
        });

        binding.appBarHome.addOnOffsetChangedListener((appBar, verticalOffset) ->
                homeAppBarOffset = verticalOffset);
        binding.swipeRefreshHome.setColorSchemeResources(R.color.loopi_primary);
        binding.swipeRefreshHome.setOnChildScrollUpCallback((parent, child) ->
                binding != null && (homeAppBarOffset < 0
                        || (binding.rvSocialFeed.getVisibility() == View.VISIBLE
                        && binding.rvSocialFeed.canScrollVertically(-1))));
        binding.swipeRefreshHome.setOnRefreshListener(() -> refreshHomeCloudData(true));

        renderComposeAvatar();
        renderFeedList();
        refreshHomeCloudData(false);
    }

    public void onCityFilterUpdated() {
        if (binding == null || !isAdded()) return;
        autoFillBudget = 3;
        hideLoadMoreFooter();
        renderFeedList();
        binding.appBarHome.setExpanded(true, true);
        binding.rvSocialFeed.post(() -> {
            if (binding != null && isAdded() && binding.rvSocialFeed.getVisibility() == View.VISIBLE) {
                binding.rvSocialFeed.scrollToPosition(0);
            }
        });
    }

    private void renderComposeAvatar() {
        if (binding == null || !isAdded()) return;
        FirebaseUser user = new FirebaseAuthGateway(requireContext()).getCurrentUser();
        if (user == null) {
            binding.ivComposeAvatar.setVisibility(View.GONE);
            binding.tvComposeInitials.setVisibility(View.VISIBLE);
            binding.tvComposeInitials.setText("K");
            return;
        }
        String fallbackName = user.getDisplayName() == null ? "Tài khoản Loopi" : user.getDisplayName();
        PublicProfileRepository.bindAvatar(
                requireContext(), user.getUid(), fallbackName,
                binding.ivComposeAvatar, binding.tvComposeInitials);
        new UserProfileRepository().load(user.getUid()).addOnCompleteListener(task -> {
            if (binding == null || !isAdded()) return;
            UserProfile p = task.isSuccessful() ? task.getResult() : null;
            String name = p != null ? p.getDisplayName() : fallbackName;
            String init = ListingText.initials(name);
            binding.tvComposeInitials.setText(init.isEmpty() ? "L" : init);
            PublicProfile pub = PublicProfileRepository.peekCached(user.getUid());
            if (pub == null || !pub.hasAvatar()) {
                String deviceAvatar = ProfileAvatarStore.get(requireContext());
                if (deviceAvatar != null && !deviceAvatar.trim().isEmpty()) {
                    binding.ivComposeAvatar.setVisibility(View.VISIBLE);
                    binding.tvComposeInitials.setVisibility(View.GONE);
                    Glide.with(this).load(deviceAvatar).centerCrop().into(binding.ivComposeAvatar);
                }
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        renderComposeAvatar();
        renderFeedList();
        refreshHomeCloudData(false);
    }

    @Override
    public void onPause() {
        super.onPause();
        dismissMarketplaceError();
        if (feedAdapter != null) feedAdapter.dismissActiveSnackbar();
    }

    private void refreshHomeCloudData(boolean forceRefresh) {
        if (binding == null || !isAdded()) return;
        if (feedLoading && !forceRefresh) return;

        feedLoading = true;
        final int requestGen = ++feedGeneration;
        if (!forceRefresh) {
            loadingMoreListings = false;
            hasMoreListings = false;
            feedCursor = null;
            autoFillBudget = 3;
            hideLoadMoreFooter();
        }
        renderFeedList();

        final List<PostItem> previousPosts = new ArrayList<>(remoteFeedPosts);
        new MarketplaceListingRepository()
                .loadActiveListingsPage(null, MarketplaceListingRepository.STREAM_PAGE_SIZE, forceRefresh)
                .addOnSuccessListener(page -> {
                    if (requestGen != feedGeneration) return;
                    feedLoading = false;
                    loadingMoreListings = false;
                    if (binding == null || !isAdded()) return;
                    binding.swipeRefreshHome.setRefreshing(false);
                    hideLoadMoreFooter();
                    dismissMarketplaceError();
                    List<PostItem> nextPosts = MarketplaceListingRepository.filterApprovedForPublicFeed(page.posts);
                    int newCount = MarketplaceListingRepository.countNewlyAddedListings(previousPosts, nextPosts);
                    boolean topChanged = MarketplaceListingRepository.didTopListingChange(previousPosts, nextPosts);
                    remoteFeedPosts = nextPosts;
                    feedCursor = page.lastCursor;
                    hasMoreListings = page.hasMore;
                    autoFillBudget = 3;
                    renderFeedList();
                    if (forceRefresh && (newCount > 0 || topChanged || !binding.rvSocialFeed.canScrollVertically(-1))) {
                        binding.appBarHome.setExpanded(true, true);
                        binding.rvSocialFeed.post(() -> {
                            if (binding != null && isAdded()) binding.rvSocialFeed.scrollToPosition(0);
                        });
                    }
                    if (forceRefresh && isResumed() && !isHidden() && !nextPosts.isEmpty()) {
                        dismissMarketplaceError();
                        String msg = newCount > 0
                                ? getString(R.string.feed_refresh_new_listings, newCount)
                                : getString(R.string.feed_refresh_up_to_date);
                        marketplaceError = Snackbar.make(binding.getRoot(), msg, Snackbar.LENGTH_SHORT);
                        marketplaceError.show();
                    }
                    socialRepository.loadLikedPostIds(remoteFeedPosts).addOnSuccessListener(liked -> {
                        if (binding == null || !isAdded() || requestGen != feedGeneration) return;
                        Set<String> nextLiked = new HashSet<>(liked);
                        if (nextLiked.equals(likedPostIds)) return;
                        likedPostIds = nextLiked;
                        renderFeedList();
                    });
                })
                .addOnFailureListener(error -> {
                    if (requestGen != feedGeneration) return;
                    feedLoading = false;
                    if (binding == null || !isAdded()) return;
                    binding.swipeRefreshHome.setRefreshing(false);
                    renderFeedList();
                    if (!forceRefresh || !isResumed() || isHidden()) return;
                    dismissMarketplaceError();
                    marketplaceError = Snackbar.make(binding.getRoot(),
                            "Chưa tải được bảng tin mới. Nội dung đã có vẫn được giữ.", Snackbar.LENGTH_LONG)
                            .setAction("Thử lại", v -> refreshHomeCloudData(true));
                    marketplaceError.show();
                });
    }

    private void loadNextHomePage() {
        if (binding == null || !isAdded()
                || feedLoading || loadingMoreListings || !hasMoreListings || feedCursor == null) {
            return;
        }
        final int requestGen = feedGeneration;
        loadingMoreListings = true;
        showLoadingMoreFooter();

        new MarketplaceListingRepository()
                .loadActiveListingsPage(feedCursor, MarketplaceListingRepository.STREAM_PAGE_SIZE)
                .addOnSuccessListener(page -> {
                    if (requestGen != feedGeneration) return;
                    loadingMoreListings = false;
                    if (binding == null || !isAdded()) return;
                    hideLoadMoreFooter();

                    List<PostItem> nextApproved = MarketplaceListingRepository.filterApprovedForPublicFeed(page.posts);
                    remoteFeedPosts = MarketplaceListingRepository.mergePagePosts(remoteFeedPosts, nextApproved);
                    feedCursor = page.lastCursor;
                    hasMoreListings = page.hasMore;
                    renderFeedList();

                    if (!nextApproved.isEmpty()) {
                        socialRepository.loadLikedPostIds(nextApproved).addOnSuccessListener(liked -> {
                            if (binding == null || !isAdded() || requestGen != feedGeneration) return;
                            Set<String> mergedLikes = new HashSet<>(likedPostIds);
                            mergedLikes.addAll(liked);
                            if (mergedLikes.equals(likedPostIds)) return;
                            likedPostIds = mergedLikes;
                            renderFeedList();
                        });
                    }
                })
                .addOnFailureListener(error -> {
                    if (requestGen != feedGeneration) return;
                    loadingMoreListings = false;
                    hideLoadMoreFooter();
                });
    }

    private void renderFeedList() {
        if (binding == null || !isAdded() || feedAdapter == null) return;
        boolean signedIn = new FirebaseAuthGateway(requireContext()).getCurrentUser() != null;
        List<PostItem> merged = MarketplaceListingRepository.mergeFeedForSession(
                signedIn,
                MockDataRepository.getMyPosts(),
                MockDataRepository.getAllPosts(),
                remoteFeedPosts);
        List<PostItem> visible = UgcModerationStore.filterVisiblePosts(requireContext(), merged);

        String cityFilter = MockDataRepository.getPendingCityFilter();

        Context context = requireContext();
        List<PostItem> filtered = new ArrayList<>();
        for (PostItem p : visible) {
            p.setLikedByMe(likedPostIds.contains(p.getId()));
            if (signedIn && p.hasGroup() && !p.isOwnedByCurrentUser()
                    && !GroupMemberPreferences.isFollowing(context, p.getGroupId())) {
                continue;
            }
            if (!VietnamLocations.matchesCity(p.getLocation(), cityFilter)) {
                continue;
            }
            filtered.add(p);
        }

        feedAdapter.submitList(filtered);
        boolean showSkeleton = filtered.isEmpty() && feedLoading;
        SkeletonHelper.setVisible(binding.skeletonHomeFeed.getRoot(), showSkeleton);
        if (filtered.isEmpty() && !feedLoading) {
            hideLoadMoreFooter();
            binding.layoutFeedEmpty.setVisibility(View.VISIBLE);
            binding.rvSocialFeed.setVisibility(View.GONE);
            binding.tvFeedEmptyTitle.setText("Chưa có bài viết trong khu vực này");
            binding.tvFeedEmptyDesc.setText("Hãy đổi khu vực hoặc đăng bài chia sẻ đầu tiên của bạn!");
        } else if (showSkeleton) {
            hideLoadMoreFooter();
            binding.layoutFeedEmpty.setVisibility(View.GONE);
            binding.rvSocialFeed.setVisibility(View.GONE);
        } else {
            binding.layoutFeedEmpty.setVisibility(View.GONE);
            binding.rvSocialFeed.setVisibility(View.VISIBLE);
        }

        if (hasMoreListings && !feedLoading && !loadingMoreListings && autoFillBudget > 0) {
            PaginationScrollListener.requestNextIfUnderfilled(binding.rvSocialFeed,
                    new PaginationScrollListener.Callback() {
                        @Override
                        public boolean canLoadMore() {
                            return binding != null && isAdded()
                                    && hasMoreListings && !feedLoading && !loadingMoreListings
                                    && autoFillBudget > 0;
                        }

                        @Override
                        public void onLoadMore() {
                            autoFillBudget--;
                            loadNextHomePage();
                        }
                    });
        }
    }

    @Override
    public void onOpenPost(@NonNull PostItem post, boolean focusComments) {
        Intent intent = new Intent(requireContext(), ProductDetailsActivity.class);
        intent.putExtra("POST_ITEM", post);
        intent.putExtra(ProductDetailsActivity.EXTRA_FOCUS_COMMENTS, focusComments);
        startActivity(intent);
    }

    @Override
    public void onOpenAuthorWall(@NonNull PostItem post) {
        Intent intent = new Intent(requireContext(), UserProfileActivity.class);
        intent.putExtra("SELLER_NAME", post.getContactName());
        intent.putExtra("SELLER_UID", post.getSellerUid());
        startActivity(intent);
    }

    @Override
    public void onOpenGroup(@NonNull String groupId, @NonNull String groupName) {
        Intent intent = new Intent(requireContext(), GroupDetailActivity.class);
        intent.putExtra(GroupDetailActivity.EXTRA_GROUP_ID, groupId);
        intent.putExtra(GroupDetailActivity.EXTRA_GROUP_NAME, groupName);
        startActivity(intent);
    }

    @Override
    public void onToggleLike(@NonNull PostItem post, int position) {
        if (new FirebaseAuthGateway(requireContext()).getCurrentUser() == null) {
            promptSignIn("Đăng nhập để thích bài viết",
                    "Hãy đăng nhập tài khoản Loopi để tương tác với bài viết.");
            return;
        }
        socialRepository.toggleLike(post).addOnSuccessListener(updated -> {
            if (binding == null || !isAdded() || feedAdapter == null) return;
            HashSet<String> nextLiked = new HashSet<>(likedPostIds);
            if (updated.isLikedByMe()) nextLiked.add(updated.getId());
            else nextLiked.remove(updated.getId());
            likedPostIds = nextLiked;
            if (position >= 0 && position < feedAdapter.getItemCount()) {
                feedAdapter.notifyItemChanged(position);
            } else {
                renderFeedList();
            }
        });
    }

    private void showLoadingMoreFooter() {
        if (binding == null) return;
        binding.footerLoadMore.progressLoadMore.setVisibility(View.VISIBLE);
        binding.footerLoadMore.tvLoadMoreLabel.setText("Đang tải thêm bài viết…");
        binding.footerLoadMore.tvLoadMoreLabel.setVisibility(View.VISIBLE);
        binding.footerLoadMore.tvEndOfFeedLabel.setVisibility(View.GONE);
        binding.footerLoadMore.getRoot().setVisibility(View.VISIBLE);
    }

    private void showEndOfFeedFooter() {
        if (binding == null) return;
        binding.footerLoadMore.progressLoadMore.setVisibility(View.GONE);
        binding.footerLoadMore.tvLoadMoreLabel.setVisibility(View.GONE);
        binding.footerLoadMore.tvEndOfFeedLabel.setText("Đã xem hết bài viết");
        binding.footerLoadMore.tvEndOfFeedLabel.setVisibility(View.VISIBLE);
        binding.footerLoadMore.getRoot().setVisibility(View.VISIBLE);
    }

    private void hideLoadMoreFooter() {
        if (binding == null) return;
        binding.footerLoadMore.getRoot().setVisibility(View.GONE);
    }

    @Override
    public void onMessageSeller(@NonNull PostItem post) {
        if (new FirebaseAuthGateway(requireContext()).getCurrentUser() == null) {
            promptSignIn("Đăng nhập để nhắn tin",
                    "Vui lòng đăng nhập tài khoản Loopi để nhắn tin trực tiếp với " + post.getContactName() + ".");
            return;
        }
        startActivity(new Intent(requireContext(), ChatDetailActivity.class)
                .putExtra("POST_ITEM", post));
    }

    @Override
    public void onAdminRemovePost(@NonNull PostItem post, int position) {
        if (!isAdded()) return;
        showTrackedDialog(LoopiDialogs.destructive(requireContext())
                .setTitle("Gỡ bài đăng vi phạm?")
                .setMessage("Bài đăng \"" + post.getTitle() + "\" sẽ bị ẩn khỏi Trang chủ & Khám phá của toàn bộ người dùng ngay lập tức.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Gỡ bài", (d, w) ->
                        new AdminModerationRepository()
                                .removeListing(post.getId(), null)
                                .addOnSuccessListener(ignored -> {
                                    remoteFeedPosts.removeIf(item -> item.getId().equals(post.getId()));
                                    if (!isAdded() || binding == null) return;
                                    renderFeedList();
                                    Toast.makeText(requireContext(),
                                            "Đã gỡ bài đăng vi phạm", Toast.LENGTH_SHORT).show();
                                })
                                .addOnFailureListener(err -> {
                                    if (isAdded()) {
                                        Toast.makeText(requireContext(),
                                                "Không thể gỡ bài đăng lúc này.", Toast.LENGTH_SHORT).show();
                                    }
                                }))
                .show());
    }

    private void promptSignIn(String title, String message) {
        if (!isAdded()) return;
        showTrackedDialog(LoopiDialogs.builder(requireContext())
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Đăng nhập", (d, w) ->
                        startActivity(new Intent(requireContext(), LoginActivity.class)))
                .setNegativeButton("Để sau", null)
                .show());
    }

    private void showTrackedDialog(@NonNull AlertDialog dialog) {
        dismissActiveDialog();
        dialog.setOnDismissListener(d -> {
            if (activeDialog == dialog) activeDialog = null;
        });
        activeDialog = dialog;
    }

    private void dismissActiveDialog() {
        if (activeDialog != null) {
            if (activeDialog.isShowing()) {
                activeDialog.dismiss();
            }
            activeDialog = null;
        }
    }

    private void dismissMarketplaceError() {
        if (marketplaceError != null) {
            marketplaceError.dismiss();
            marketplaceError = null;
        }
    }

    @Override
    public void onDestroyView() {
        feedGeneration++;
        feedLoading = false;
        loadingMoreListings = false;
        dismissMarketplaceError();
        dismissActiveDialog();
        if (feedAdapter != null) {
            feedAdapter.dismissActiveSnackbar();
        }
        if (binding != null) {
            SkeletonHelper.stop(binding.skeletonHomeFeed.getRoot());
            binding.rvSocialFeed.clearOnScrollListeners();
            binding.rvSocialFeed.setAdapter(null);
        }
        feedAdapter = null;
        super.onDestroyView();
        binding = null;
    }
}
