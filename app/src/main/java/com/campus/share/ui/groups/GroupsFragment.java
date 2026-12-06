package com.campus.share.ui.groups;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.campus.share.R;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.SocialCommunityRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.data.UserProfileRepository;
import com.campus.share.databinding.FragmentGroupsBinding;
import com.campus.share.databinding.SheetFbGroupFormBinding;
import com.campus.share.model.CommunityGroup;
import com.campus.share.model.PostItem;
import com.campus.share.model.UserProfile;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.common.LoopiBottomSheets;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.ui.common.PaginationScrollListener;
import com.campus.share.ui.common.SkeletonHelper;
import com.campus.share.ui.common.SocialFeedAdapter;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.ui.profile.UserProfileActivity;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.VietnamLocations;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Facebook Android-style Groups hub hosted inside MainActivity or GroupsActivity:
 * - Dành cho bạn: Top "Nhóm của bạn" pinned preview + "Đề xuất cho bạn" group post stream
 * - Nhóm của bạn: Full list of joined/owned groups with pin controls
 * - Hoạt động của bạn: User's own posts and liked posts across community groups
 * - Khám phá: Full Cover-Card directory of community groups
 */
public class GroupsFragment extends Fragment
        implements CommunityGroupAdapter.Listener, SocialFeedAdapter.Listener {

    private static final String ARG_EMBEDDED = "arg_embedded";

    private static final int TAB_FOR_YOU = 0;
    private static final int TAB_YOUR_GROUPS = 1;
    private static final int TAB_YOUR_ACTIVITY = 2;
    private static final int TAB_DISCOVER = 3;

    private FragmentGroupsBinding binding;
    private SocialCommunityRepository repository;
    private MarketplaceListingRepository listingRepository;
    private CommunityGroupAdapter adapter;
    private GroupsForYouHeaderAdapter forYouHeaderAdapter;
    private SocialFeedAdapter groupFeedAdapter;
    private ConcatAdapter forYouConcatAdapter;
    private LinearLayoutManager linearLayoutManager;
    private GridLayoutManager discoverGridLayoutManager;

    private int activeTab = TAB_FOR_YOU;
    private boolean searchExpanded;
    private List<CommunityGroup> allGroups = new ArrayList<>();
    private List<PostItem> remoteGroupListings = new ArrayList<>();
    private Set<String> likedPostIds = new HashSet<>();
    private boolean loading;
    private boolean loadingListings;
    private boolean loadingMore;
    private boolean hasMoreGroups;
    private DocumentSnapshot groupCursor;
    private int groupGeneration;
    private int autoFillBudget = 3;
    private int groupsAppBarOffset;
    private boolean embedded;
    private BottomSheetDialog activeSheet;
    private AlertDialog activeDialog;

    public static GroupsFragment newInstance(boolean embedded) {
        GroupsFragment fragment = new GroupsFragment();
        Bundle args = new Bundle();
        args.putBoolean(ARG_EMBEDDED, embedded);
        fragment.setArguments(args);
        return fragment;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentGroupsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Context context = requireContext();
        MockDataRepository.init(context);
        repository = new SocialCommunityRepository();
        listingRepository = new MarketplaceListingRepository();
        embedded = getArguments() != null && getArguments().getBoolean(ARG_EMBEDDED, false);

        if (savedInstanceState != null) {
            activeTab = savedInstanceState.getInt("active_groups_tab", TAB_FOR_YOU);
            searchExpanded = savedInstanceState.getBoolean("search_expanded", false);
        }

        if (embedded) {
            binding.btnBackGroups.setVisibility(View.GONE);
            binding.btnMenuGroups.setVisibility(View.VISIBLE);
            binding.btnMenuGroups.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                showGroupsNavigationSheet();
            });
        } else {
            binding.btnMenuGroups.setVisibility(View.GONE);
            binding.btnBackGroups.setVisibility(View.VISIBLE);
            binding.btnBackGroups.setOnClickListener(v -> requireActivity().finish());
        }

        binding.btnCreateGroup.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            promptCreateGroup();
        });
        binding.btnToggleGroupSearch.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            setSearchExpanded(!searchExpanded, true);
        });
        binding.btnGroupsMoreOptions.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            showGroupsNavigationSheet();
        });
        binding.btnCloseGroupSearch.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            setSearchExpanded(false, true);
        });
        binding.btnClearGroupSearch.setOnClickListener(v -> {
            binding.etSearchGroups.setText("");
            resetGroupsScroll();
        });

        binding.etSearchGroups.setOnEditorActionListener((v, actionId, event) -> {
            boolean isSearch = actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE;
            boolean isEnter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
            if (!isSearch && !isEnter) return false;
            if (isEnter && event.getAction() != KeyEvent.ACTION_DOWN) return true;
            hideKeyboard(v);
            v.clearFocus();
            resetGroupsScroll();
            return true;
        });
        binding.etSearchGroups.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                renderFilteredGroups();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        binding.chipGroupsForYou.setOnClickListener(v -> selectGroupsTab(TAB_FOR_YOU, v));
        binding.chipGroupsJoined.setOnClickListener(v -> selectGroupsTab(TAB_YOUR_GROUPS, v));
        binding.chipGroupsActivity.setOnClickListener(v -> selectGroupsTab(TAB_YOUR_ACTIVITY, v));
        binding.chipGroupsDiscover.setOnClickListener(v -> selectGroupsTab(TAB_DISCOVER, v));

        adapter = new CommunityGroupAdapter(this);
        forYouHeaderAdapter = new GroupsForYouHeaderAdapter(new GroupsForYouHeaderAdapter.Listener() {
            @Override
            public void onOpenGroup(@NonNull CommunityGroup group) {
                GroupsFragment.this.onOpenGroup(group);
            }

            @Override
            public void onTogglePin(@NonNull CommunityGroup group) {
                GroupsFragment.this.onTogglePin(group);
            }

            @Override
            public void onSeeAllClicked(boolean hasJoinedGroups) {
                selectGroupsTab(hasJoinedGroups ? TAB_YOUR_GROUPS : TAB_DISCOVER, null);
            }
        });
        groupFeedAdapter = new SocialFeedAdapter(this);
        forYouConcatAdapter = new ConcatAdapter(forYouHeaderAdapter, groupFeedAdapter);

        FirebaseUser initialUser = new FirebaseAuthGateway(context).getCurrentUser();
        adapter.setCurrentUid(initialUser != null ? initialUser.getUid() : "");
        linearLayoutManager = new LinearLayoutManager(context);
        discoverGridLayoutManager = new GridLayoutManager(context, 2);
        binding.rvGroupsList.setLayoutManager(linearLayoutManager);
        binding.rvGroupsList.setAdapter(forYouConcatAdapter);

        updateTabStyle();
        setSearchExpanded(searchExpanded, false);

        binding.appBarGroups.addOnOffsetChangedListener((appBar, verticalOffset) ->
                groupsAppBarOffset = verticalOffset);
        binding.swipeRefreshGroups.setColorSchemeResources(R.color.loopi_primary);
        binding.swipeRefreshGroups.setOnChildScrollUpCallback((parent, child) ->
                binding != null && (groupsAppBarOffset < 0
                        || (binding.rvGroupsList.getVisibility() == View.VISIBLE
                        && binding.rvGroupsList.canScrollVertically(-1))));
        binding.swipeRefreshGroups.setOnRefreshListener(() -> {
            loadGroups(true);
            loadGroupFeedListings(true);
        });
        binding.footerLoadMore.tvLoadMoreLabel.setText("Đang tải thêm hội nhóm…");
        binding.rvGroupsList.addOnScrollListener(new PaginationScrollListener(
                new PaginationScrollListener.Callback() {
                    @Override
                    public boolean canLoadMore() {
                        return binding != null && isAdded()
                                && (activeTab == TAB_DISCOVER || activeTab == TAB_YOUR_GROUPS)
                                && hasMoreGroups && !loading && !loadingMore;
                    }

                    @Override
                    public void onLoadMore() {
                        loadNextGroupsPage();
                    }
                }));

        List<PostItem> cachedPosts = listingRepository.peekCachedActiveListings();
        if (cachedPosts != null) {
            remoteGroupListings = cachedPosts;
            adapter.updateGroupCoversFromPosts(cachedPosts);
        }
        List<CommunityGroup> cached = repository.peekCachedGroups();
        if (cached != null) {
            allGroups = cached;
        }
        renderFilteredGroups();
        loadGroups(false);
        loadGroupFeedListings(false);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (adapter != null && isAdded()) {
            FirebaseUser u = new FirebaseAuthGateway(requireContext()).getCurrentUser();
            adapter.setCurrentUid(u != null ? u.getUid() : "");
        }
        loadGroups(true);
        loadGroupFeedListings(false);
    }

    private void selectGroupsTab(int nextTab, @Nullable View hapticTarget) {
        if (hapticTarget != null) {
            hapticTarget.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
        activeTab = nextTab;
        updateTabStyle();
        renderFilteredGroups();
        resetGroupsScroll();
    }

    private void showGroupsNavigationSheet() {
        if (!isAdded()) return;
        List<LoopiBottomSheets.ActionItem> items = new ArrayList<>();
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Dành cho bạn",
                "Nhóm đã ghim và bài viết đề xuất từ các cộng đồng",
                R.drawable.cs_ic_groups,
                () -> selectGroupsTab(TAB_FOR_YOU, null)));
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Nhóm của bạn",
                "Xem tất cả hội nhóm bạn đã tham gia hoặc quản lý",
                R.drawable.cs_ic_group_joined,
                () -> selectGroupsTab(TAB_YOUR_GROUPS, null)));
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Hoạt động của bạn",
                "Bài đăng và tương tác của bạn trong các nhóm",
                R.drawable.ic_account_edit,
                () -> selectGroupsTab(TAB_YOUR_ACTIVITY, null)));
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Khám phá hội nhóm",
                "Tìm và tham gia thêm các cộng đồng mới",
                R.drawable.cs_ic_compass,
                () -> selectGroupsTab(TAB_DISCOVER, null)));
        items.add(LoopiBottomSheets.ActionItem.standard(
                "Tạo nhóm mới",
                "Lập cộng đồng trao đổi, thanh lý theo chủ đề & khu vực",
                R.drawable.cs_ic_plus_box,
                this::promptCreateGroup));

        dismissActiveSheet();
        BottomSheetDialog sheet = LoopiBottomSheets.showActions(
                requireContext(), "Nhóm cộng đồng", "Điều hướng & Tùy chọn", items, null);
        sheet.setOnDismissListener(d -> {
            if (activeSheet == sheet) activeSheet = null;
        });
        activeSheet = sheet;
    }

    private void loadGroupFeedListings(boolean forceRefresh) {
        if (binding == null || !isAdded() || listingRepository == null) return;
        loadingListings = true;
        final int reqGen = groupGeneration;
        listingRepository.loadActiveListings(forceRefresh).addOnSuccessListener(requireActivity(), posts -> {
            loadingListings = false;
            if (binding == null || !isAdded() || adapter == null || reqGen != groupGeneration) return;
            remoteGroupListings = posts != null ? posts : Collections.emptyList();
            adapter.updateGroupCoversFromPosts(remoteGroupListings);
            renderFilteredGroups();

            List<PostItem> groupOnly = collectAllGroupPosts();
            if (!groupOnly.isEmpty()) {
                repository.loadLikedPostIds(groupOnly).addOnSuccessListener(requireActivity(), liked -> {
                    if (binding == null || !isAdded()) return;
                    likedPostIds = new HashSet<>(liked);
                    renderFilteredGroups();
                });
            }
        }).addOnFailureListener(requireActivity(), err -> {
            loadingListings = false;
            if (binding != null && isAdded()) renderFilteredGroups();
        });
    }

    @NonNull
    private List<PostItem> collectAllGroupPosts() {
        if (!isAdded()) return Collections.emptyList();
        Context context = requireContext();
        boolean signedIn = new FirebaseAuthGateway(context).getCurrentUser() != null;
        List<PostItem> merged = MarketplaceListingRepository.mergeFeedForSession(
                signedIn,
                MockDataRepository.getMyPosts(),
                MockDataRepository.getAllPosts(),
                remoteGroupListings);
        List<PostItem> visible = UgcModerationStore.filterVisiblePosts(context, merged);
        List<PostItem> result = new ArrayList<>();
        for (PostItem p : visible) {
            if (p != null && p.hasGroup() && p.isGroupApprovedForPublicFeed()) {
                p.setLikedByMe(likedPostIds.contains(p.getId()));
                result.add(p);
            }
        }
        return result;
    }

    private void hideKeyboard(@Nullable View view) {
        if (!isAdded() || view == null) return;
        InputMethodManager imm = (InputMethodManager) requireContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && view.getWindowToken() != null) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    private void showKeyboard(@Nullable View view) {
        if (!isAdded() || view == null) return;
        view.post(() -> {
            if (!isAdded() || binding == null) return;
            InputMethodManager imm = (InputMethodManager) requireContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private void setSearchExpanded(boolean expanded, boolean userInitiated) {
        if (binding == null || !isAdded()) return;
        this.searchExpanded = expanded;
        binding.layoutGroupSearchBar.setVisibility(expanded ? View.VISIBLE : View.GONE);
        updateSearchToggleStyle();
        if (expanded && userInitiated) {
            binding.appBarGroups.setExpanded(true, true);
            binding.etSearchGroups.requestFocus();
            showKeyboard(binding.etSearchGroups);
        } else if (!expanded && userInitiated) {
            if (binding.etSearchGroups.getText() != null
                    && binding.etSearchGroups.getText().length() > 0) {
                binding.etSearchGroups.setText("");
            }
            hideKeyboard(binding.etSearchGroups);
            binding.etSearchGroups.clearFocus();
            resetGroupsScroll();
        }
    }

    private void updateSearchToggleStyle() {
        if (binding == null || !isAdded()) return;
        Context context = requireContext();
        boolean hasQuery = binding.etSearchGroups.getText() != null
                && !binding.etSearchGroups.getText().toString().trim().isEmpty();
        boolean active = searchExpanded || hasQuery;
        int tintColor = ContextCompat.getColor(context,
                active ? R.color.loopi_primary : R.color.fb_text_primary);
        ImageViewCompat.setImageTintList(
                binding.btnToggleGroupSearch, ColorStateList.valueOf(tintColor));
    }

    private void resetGroupsScroll() {
        if (binding == null) return;
        binding.appBarGroups.setExpanded(true, true);
        binding.rvGroupsList.post(() -> {
            if (binding != null && isAdded() && binding.rvGroupsList.getVisibility() == View.VISIBLE) {
                binding.rvGroupsList.scrollToPosition(0);
            }
        });
    }

    private void updateTabStyle() {
        if (binding == null || !isAdded()) return;
        Context context = requireContext();
        styleSubTabChip(binding.chipGroupsForYou, activeTab == TAB_FOR_YOU, context);
        styleSubTabChip(binding.chipGroupsJoined, activeTab == TAB_YOUR_GROUPS, context);
        styleSubTabChip(binding.chipGroupsActivity, activeTab == TAB_YOUR_ACTIVITY, context);
        styleSubTabChip(binding.chipGroupsDiscover, activeTab == TAB_DISCOVER, context);
    }

    private static void styleSubTabChip(@NonNull TextView chip, boolean selected, @NonNull Context context) {
        chip.setSelected(selected);
        chip.setTextColor(ContextCompat.getColor(context,
                selected ? R.color.loopi_primary : R.color.fb_text_primary));
    }

    private void loadGroups(boolean forceRefresh) {
        if (binding == null || !isAdded() || (loading && !forceRefresh)) return;
        loading = true;
        final int requestGen = ++groupGeneration;
        if (!forceRefresh) {
            loadingMore = false;
            hasMoreGroups = false;
            groupCursor = null;
            autoFillBudget = 3;
            binding.footerLoadMore.getRoot().setVisibility(View.GONE);
        }
        if (allGroups.isEmpty()) renderFilteredGroups();

        repository.loadActiveGroupsPage(null, SocialCommunityRepository.GROUP_PAGE_SIZE, forceRefresh)
                .addOnSuccessListener(requireActivity(), page -> {
                    if (requestGen != groupGeneration) return;
                    loading = false;
                    loadingMore = false;
                    if (binding == null || !isAdded()) return;
                    binding.swipeRefreshGroups.setRefreshing(false);
                    binding.footerLoadMore.getRoot().setVisibility(View.GONE);
                    allGroups = new ArrayList<>(page.groups);
                    groupCursor = page.lastCursor;
                    hasMoreGroups = page.hasMore;
                    autoFillBudget = 3;
                    renderFilteredGroups();
                    if (forceRefresh && !binding.rvGroupsList.canScrollVertically(-1)) {
                        binding.rvGroupsList.post(() -> {
                            if (binding != null && isAdded()) binding.rvGroupsList.scrollToPosition(0);
                        });
                    }
                    maybeFillGroupsViewport();
                })
                .addOnFailureListener(requireActivity(), err -> {
                    if (requestGen != groupGeneration) return;
                    loading = false;
                    if (binding == null || !isAdded()) return;
                    binding.swipeRefreshGroups.setRefreshing(false);
                    renderFilteredGroups();
                });
    }

    private void loadNextGroupsPage() {
        if (binding == null || !isAdded()
                || loading || loadingMore || !hasMoreGroups || groupCursor == null) {
            return;
        }
        final int requestGen = groupGeneration;
        loadingMore = true;
        binding.footerLoadMore.getRoot().setVisibility(View.VISIBLE);

        repository.loadActiveGroupsPage(groupCursor, SocialCommunityRepository.GROUP_PAGE_SIZE)
                .addOnSuccessListener(requireActivity(), page -> {
                    if (requestGen != groupGeneration) return;
                    loadingMore = false;
                    if (binding == null || !isAdded()) return;
                    binding.footerLoadMore.getRoot().setVisibility(View.GONE);
                    allGroups = SocialCommunityRepository.mergeGroupPage(allGroups, page.groups);
                    groupCursor = page.lastCursor;
                    hasMoreGroups = page.hasMore;
                    renderFilteredGroups();
                    maybeFillGroupsViewport();
                })
                .addOnFailureListener(requireActivity(), err -> {
                    if (requestGen != groupGeneration) return;
                    loadingMore = false;
                    if (binding != null) binding.footerLoadMore.getRoot().setVisibility(View.GONE);
                });
    }

    private void maybeFillGroupsViewport() {
        if (binding == null || !isAdded()
                || (activeTab != TAB_DISCOVER && activeTab != TAB_YOUR_GROUPS)
                || !hasMoreGroups || loading || loadingMore || autoFillBudget <= 0) {
            return;
        }
        PaginationScrollListener.requestNextIfUnderfilled(binding.rvGroupsList,
                new PaginationScrollListener.Callback() {
                    @Override
                    public boolean canLoadMore() {
                        return binding != null && isAdded()
                                && (activeTab == TAB_DISCOVER || activeTab == TAB_YOUR_GROUPS)
                                && hasMoreGroups && !loading && !loadingMore
                                && autoFillBudget > 0;
                    }

                    @Override
                    public void onLoadMore() {
                        autoFillBudget--;
                        loadNextGroupsPage();
                    }
                });
    }

    private void sortPinnedFirst(@NonNull List<CommunityGroup> groups, @NonNull Context context) {
        groups.sort((a, b) -> {
            boolean pinA = GroupMemberPreferences.isPinned(context, a.getId());
            boolean pinB = GroupMemberPreferences.isPinned(context, b.getId());
            return Boolean.compare(pinB, pinA);
        });
    }

    private void setRecyclerAdapterIfNeeded(@NonNull RecyclerView.Adapter<?> targetAdapter,
                                            boolean twoColumns,
                                            int horizontalPaddingDp,
                                            int topPaddingDp) {
        if (!isAdded() || binding == null) return;
        RecyclerView.LayoutManager desiredLm = twoColumns ? discoverGridLayoutManager : linearLayoutManager;
        if (binding.rvGroupsList.getLayoutManager() != desiredLm) {
            binding.rvGroupsList.setLayoutManager(desiredLm);
        }
        float d = getResources().getDisplayMetrics().density;
        int padHPx = Math.round(horizontalPaddingDp * d);
        int padTopPx = Math.round(topPaddingDp * d);
        int padBottomPx = Math.round(24 * d);
        if (binding.rvGroupsList.getPaddingLeft() != padHPx
                || binding.rvGroupsList.getPaddingTop() != padTopPx) {
            binding.rvGroupsList.setPadding(padHPx, padTopPx, padHPx, padBottomPx);
        }
        if (binding.rvGroupsList.getAdapter() != targetAdapter) {
            binding.rvGroupsList.setAdapter(targetAdapter);
        }
    }

    private void renderFilteredGroups() {
        if (binding == null || !isAdded() || adapter == null
                || groupFeedAdapter == null || forYouHeaderAdapter == null) {
            return;
        }
        Context context = requireContext();
        FirebaseUser currentUser = new FirebaseAuthGateway(context).getCurrentUser();
        String uid = currentUser == null ? "" : currentUser.getUid();

        String rawQuery = binding.etSearchGroups.getText().toString();
        String q = ListingText.normalize(rawQuery);
        if (!rawQuery.isEmpty() && !searchExpanded) {
            searchExpanded = true;
            binding.layoutGroupSearchBar.setVisibility(View.VISIBLE);
        }
        binding.btnClearGroupSearch.setVisibility(rawQuery.isEmpty() ? View.GONE : View.VISIBLE);
        updateSearchToggleStyle();

        // Build joined/pending group IDs for inline "· Tham gia" feed rendering
        Set<String> joinedOrPendingIds = new HashSet<>();
        List<CommunityGroup> joinedGroups = new ArrayList<>();
        for (CommunityGroup g : allGroups) {
            if (g.isJoinedByMe() || g.isOwnedBy(uid)) {
                joinedOrPendingIds.add(g.getId());
                joinedGroups.add(g);
            } else if (g.isPendingJoinByMe()) {
                joinedOrPendingIds.add(g.getId());
            }
        }
        sortPinnedFirst(joinedGroups, context);

        groupFeedAdapter.setGroupFeedMetadata(
                adapter.getGroupCoverUrls(),
                joinedOrPendingIds,
                true);

        // 1. Search query active -> show matching Group Cover Cards across all tabs
        if (!q.isEmpty()) {
            List<CommunityGroup> matched = new ArrayList<>();
            for (CommunityGroup g : allGroups) {
                if (activeTab == TAB_YOUR_GROUPS && !g.isJoinedByMe() && !g.isOwnedBy(uid)) {
                    continue;
                }
                if (ListingText.normalize(g.getName()).contains(q)
                        || ListingText.normalize(g.getDescription()).contains(q)
                        || ListingText.normalize(g.getTopicTag()).contains(q)
                        || ListingText.normalize(g.getLocationScope()).contains(q)) {
                    matched.add(g);
                }
            }
            setRecyclerAdapterIfNeeded(adapter, true, 7, 6);
            adapter.setCompactMode(false);
            adapter.submitList(matched);
            SkeletonHelper.setVisible(binding.skeletonGroupsList.getRoot(), false);
            binding.tvGroupsSectionTitle.setText("Kết quả tìm kiếm");
            binding.tvGroupsCount.setText(getResources().getQuantityString(
                    R.plurals.groups_result_count, matched.size(), matched.size()));
            boolean empty = matched.isEmpty();
            binding.layoutGroupsSectionHeader.setVisibility(empty ? View.GONE : View.VISIBLE);
            binding.layoutGroupsEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
            if (empty) {
                binding.tvGroupsEmptyTitle.setText("Không tìm thấy hội nhóm phù hợp");
                binding.tvGroupsEmptyDesc.setText("Không có nhóm nào khớp với \"" + rawQuery.trim()
                        + "\". Hãy thử từ khóa khác hoặc tạo nhóm mới.");
                binding.btnGroupsEmptyAction.setText("Xóa tìm kiếm");
                binding.btnGroupsEmptyAction.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    binding.etSearchGroups.setText("");
                    resetGroupsScroll();
                });
            }
            binding.rvGroupsList.setVisibility(empty ? View.GONE : View.VISIBLE);
            return;
        }

        // 2. Tab 0: Dành cho bạn (Nhóm của bạn preview + Đề xuất cho bạn post feed)
        if (activeTab == TAB_FOR_YOU) {
            List<PostItem> groupPosts = collectAllGroupPosts();
            // Prioritize posts from unjoined/suggested groups first, then followed joined groups
            List<PostItem> suggestedOrdered = new ArrayList<>();
            List<PostItem> joinedFeedPosts = new ArrayList<>();
            for (PostItem p : groupPosts) {
                if (!uid.isEmpty() && !GroupMemberPreferences.isFollowing(context, p.getGroupId())) {
                    continue;
                }
                if (!joinedOrPendingIds.contains(p.getGroupId())) {
                    suggestedOrdered.add(p);
                } else {
                    joinedFeedPosts.add(p);
                }
            }
            suggestedOrdered.addAll(joinedFeedPosts);

            boolean hasJoined = !joinedGroups.isEmpty();
            List<CommunityGroup> topPreview = hasJoined ? joinedGroups : allGroups;
            boolean showSkeleton = allGroups.isEmpty() && suggestedOrdered.isEmpty()
                    && (loading || loadingListings);

            binding.layoutGroupsSectionHeader.setVisibility(View.GONE);
            SkeletonHelper.setVisible(binding.skeletonGroupsList.getRoot(), showSkeleton);

            forYouHeaderAdapter.updateData(
                    !showSkeleton && (!topPreview.isEmpty() || !suggestedOrdered.isEmpty()),
                    hasJoined,
                    topPreview,
                    adapter.getGroupCoverUrls(),
                    adapter.getGroupPostCounts());
            groupFeedAdapter.submitList(suggestedOrdered);
            setRecyclerAdapterIfNeeded(forYouConcatAdapter, false, 0, 0);

            boolean showEmpty = !showSkeleton && topPreview.isEmpty() && suggestedOrdered.isEmpty();
            binding.layoutGroupsEmpty.setVisibility(showEmpty ? View.VISIBLE : View.GONE);
            binding.rvGroupsList.setVisibility(showEmpty || showSkeleton ? View.GONE : View.VISIBLE);
            if (showEmpty) {
                binding.tvGroupsEmptyTitle.setText("Chưa có bài viết hội nhóm");
                binding.tvGroupsEmptyDesc.setText("Khám phá và tham gia các hội nhóm để xem bài chia sẻ mới nhất.");
                binding.btnGroupsEmptyAction.setText("Khám phá nhóm");
                binding.btnGroupsEmptyAction.setOnClickListener(v -> selectGroupsTab(TAB_DISCOVER, v));
            }
            return;
        }

        // 3. Tab 2: Hoạt động của bạn (User's own group posts & liked group posts)
        if (activeTab == TAB_YOUR_ACTIVITY) {
            List<PostItem> allGroupPosts = collectAllGroupPosts();
            List<PostItem> myActivity = new ArrayList<>();
            for (PostItem p : allGroupPosts) {
                boolean mine = p.isOwnedByCurrentUser()
                        || (!uid.isEmpty() && uid.equals(p.getSellerUid()));
                if (mine || p.isLikedByMe()) {
                    myActivity.add(p);
                }
            }
            setRecyclerAdapterIfNeeded(groupFeedAdapter, false, 0, 0);
            groupFeedAdapter.submitList(myActivity);
            SkeletonHelper.setVisible(binding.skeletonGroupsList.getRoot(), false);
            boolean showEmpty = myActivity.isEmpty();
            binding.layoutGroupsSectionHeader.setVisibility(showEmpty ? View.GONE : View.VISIBLE);
            binding.tvGroupsSectionTitle.setText("Hoạt động của bạn");
            binding.tvGroupsCount.setText(myActivity.size() + " bài viết");
            binding.layoutGroupsEmpty.setVisibility(showEmpty ? View.VISIBLE : View.GONE);
            binding.rvGroupsList.setVisibility(showEmpty ? View.GONE : View.VISIBLE);
            if (showEmpty) {
                binding.tvGroupsEmptyTitle.setText(uid.isEmpty()
                        ? "Đăng nhập để xem hoạt động nhóm"
                        : "Chưa có hoạt động trong nhóm");
                binding.tvGroupsEmptyDesc.setText(uid.isEmpty()
                        ? "Đăng nhập tài khoản Loopi để quản lý bài đăng và tương tác của bạn trong các hội nhóm."
                        : "Các bài viết bạn đăng hoặc thả tim trong hội nhóm sẽ xuất hiện tại đây.");
                binding.btnGroupsEmptyAction.setText(uid.isEmpty() ? "Đăng nhập" : "Xem Dành cho bạn");
                binding.btnGroupsEmptyAction.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    if (uid.isEmpty()) {
                        startActivity(new Intent(requireContext(), LoginActivity.class));
                    } else {
                        selectGroupsTab(TAB_FOR_YOU, null);
                    }
                });
            }
            return;
        }

        // 4. Tab 1 (Nhóm của bạn) or Tab 3 (Khám phá — 2-column Grid)
        boolean onlyJoined = activeTab == TAB_YOUR_GROUPS;
        List<CommunityGroup> targetGroups = onlyJoined ? joinedGroups : new ArrayList<>(allGroups);
        setRecyclerAdapterIfNeeded(adapter, !onlyJoined, onlyJoined ? 0 : 7, onlyJoined ? 0 : 6);
        adapter.setCompactMode(onlyJoined);
        adapter.submitList(targetGroups);

        boolean showSkeleton = targetGroups.isEmpty() && loading;
        SkeletonHelper.setVisible(binding.skeletonGroupsList.getRoot(), showSkeleton);
        binding.tvGroupsSectionTitle.setText(onlyJoined ? "Nhóm của bạn" : "Gợi ý hội nhóm");
        binding.tvGroupsCount.setText(showSkeleton
                ? "Đang tải…"
                : getResources().getQuantityString(R.plurals.groups_result_count,
                        targetGroups.size(), targetGroups.size()));
        boolean showEmpty = targetGroups.isEmpty() && !showSkeleton;
        binding.layoutGroupsSectionHeader.setVisibility(
                (showEmpty || showSkeleton) ? View.GONE : View.VISIBLE);
        binding.layoutGroupsEmpty.setVisibility(showEmpty ? View.VISIBLE : View.GONE);
        if (showEmpty) {
            if (onlyJoined) {
                binding.tvGroupsEmptyTitle.setText("Bạn chưa tham gia nhóm nào");
                binding.tvGroupsEmptyDesc.setText("Khám phá hội nhóm theo khu vực và chủ đề để giao lưu, trao đổi cùng cộng đồng.");
                binding.btnGroupsEmptyAction.setText("Khám phá nhóm");
                binding.btnGroupsEmptyAction.setOnClickListener(v -> selectGroupsTab(TAB_DISCOVER, v));
            } else {
                binding.tvGroupsEmptyTitle.setText("Chưa có hội nhóm phù hợp");
                binding.tvGroupsEmptyDesc.setText("Hãy tham gia các hội nhóm hoặc tự tạo nhóm mới cho cộng đồng của bạn.");
                binding.btnGroupsEmptyAction.setText("+ Tạo nhóm mới");
                binding.btnGroupsEmptyAction.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    promptCreateGroup();
                });
            }
        }
        binding.rvGroupsList.setVisibility(targetGroups.isEmpty() ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onOpenGroup(@NonNull CommunityGroup group) {
        if (!isAdded()) return;
        Intent intent = new Intent(requireContext(), GroupDetailActivity.class);
        intent.putExtra(GroupDetailActivity.EXTRA_GROUP, group);
        startActivity(intent);
    }

    @Override
    public void onTogglePin(@NonNull CommunityGroup group) {
        if (!isAdded()) return;
        boolean pinned = GroupMemberPreferences.togglePinned(requireContext(), group.getId());
        Toast.makeText(requireContext(),
                pinned ? "Đã ghim \"" + group.getName() + "\" lên đầu"
                        : "Đã bỏ ghim \"" + group.getName() + "\"",
                Toast.LENGTH_SHORT).show();
        adapter.notifyPinStateChanged();
        renderFilteredGroups();
    }

    @Override
    public void onToggleJoin(@NonNull CommunityGroup group, int position) {
        if (!isAdded()) return;
        Context context = requireContext();
        FirebaseUser user = new FirebaseAuthGateway(context).getCurrentUser();
        if (user == null) {
            promptSignIn("Đăng nhập để tham gia nhóm",
                    "Hãy đăng nhập tài khoản Loopi để tham gia hội nhóm và đăng bài giao lưu cùng cộng đồng.");
            return;
        }
        resolveUserDisplayName(user, name -> repository.toggleMembership(group, name)
                .addOnSuccessListener(requireActivity(), updated -> {
                    if (binding == null || !isAdded() || adapter == null) return;
                    boolean replaced = false;
                    for (int i = 0; i < allGroups.size(); i++) {
                        if (updated.getId().equals(allGroups.get(i).getId())) {
                            allGroups.set(i, updated);
                            replaced = true;
                            break;
                        }
                    }
                    if (!replaced) {
                        allGroups.add(updated);
                    }
                    String msg = updated.isPendingJoinByMe()
                            ? "Đã gửi yêu cầu tham gia \"" + updated.getName() + "\" (chờ Admin duyệt)"
                            : updated.isJoinedByMe()
                            ? "Đã tham gia \"" + updated.getName() + "\""
                            : "Đã cập nhật trạng thái nhóm \"" + updated.getName() + "\"";
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
                    renderFilteredGroups();
                })
                .addOnFailureListener(requireActivity(), err -> {
                    if (isAdded()) {
                        Toast.makeText(requireContext(),
                                err.getMessage() != null ? err.getMessage() : "Không thể cập nhật trạng thái nhóm.",
                                Toast.LENGTH_SHORT).show();
                    }
                }));
    }

    // -------------------------------------------------------------------------
    // SocialFeedAdapter.Listener callbacks (for Đề xuất cho bạn & Hoạt động của bạn)
    // -------------------------------------------------------------------------

    @Override
    public void onOpenPost(@NonNull PostItem post, boolean focusComments) {
        if (!isAdded()) return;
        Intent intent = new Intent(requireContext(), ProductDetailsActivity.class);
        intent.putExtra("POST_ITEM", post);
        intent.putExtra(ProductDetailsActivity.EXTRA_FOCUS_COMMENTS, focusComments);
        startActivity(intent);
    }

    @Override
    public void onOpenAuthorWall(@NonNull PostItem post) {
        if (!isAdded()) return;
        Intent intent = new Intent(requireContext(), UserProfileActivity.class);
        intent.putExtra("SELLER_NAME", post.getContactName());
        intent.putExtra("SELLER_UID", post.getSellerUid());
        startActivity(intent);
    }

    @Override
    public void onOpenGroup(@NonNull String groupId, @NonNull String groupName) {
        if (!isAdded()) return;
        for (CommunityGroup g : allGroups) {
            if (groupId.equals(g.getId())) {
                onOpenGroup(g);
                return;
            }
        }
        Intent intent = new Intent(requireContext(), GroupDetailActivity.class);
        intent.putExtra(GroupDetailActivity.EXTRA_GROUP_ID, groupId);
        intent.putExtra(GroupDetailActivity.EXTRA_GROUP_NAME, groupName);
        startActivity(intent);
    }

    @Override
    public void onJoinGroupFromPost(@NonNull String groupId, @NonNull String groupName) {
        if (!isAdded()) return;
        for (int i = 0; i < allGroups.size(); i++) {
            CommunityGroup g = allGroups.get(i);
            if (groupId.equals(g.getId())) {
                onToggleJoin(g, i);
                return;
            }
        }
        CommunityGroup fallback = new CommunityGroup(
                groupId, groupName, "", "Cộng đồng", "Toàn quốc",
                "", "", 1, CommunityGroup.STATUS_ACTIVE, false);
        onToggleJoin(fallback, 0);
    }

    @Override
    public void onToggleLike(@NonNull PostItem post, int position) {
        if (!isAdded()) return;
        if (new FirebaseAuthGateway(requireContext()).getCurrentUser() == null) {
            promptSignIn("Đăng nhập để thả tim",
                    "Hãy đăng nhập tài khoản Loopi để thả tim và tương tác với bài viết.");
            return;
        }
        repository.toggleLike(post).addOnSuccessListener(requireActivity(), updated -> {
            if (binding == null || !isAdded() || groupFeedAdapter == null) return;
            if (updated.isLikedByMe()) {
                likedPostIds.add(updated.getId());
            } else {
                likedPostIds.remove(updated.getId());
            }
            if (position >= 0 && position < groupFeedAdapter.getItemCount()) {
                groupFeedAdapter.notifyItemChanged(position);
            } else {
                renderFilteredGroups();
            }
        });
    }

    @Override
    public void onMessageSeller(@NonNull PostItem post) {
        if (!isAdded()) return;
        if (new FirebaseAuthGateway(requireContext()).getCurrentUser() == null) {
            promptSignIn("Đăng nhập để nhắn tin",
                    "Vui lòng đăng nhập tài khoản Loopi để nhắn tin trực tiếp với " + post.getContactName() + ".");
            return;
        }
        startActivity(new Intent(requireContext(), ChatDetailActivity.class).putExtra("POST_ITEM", post));
    }

    @Override
    public void onPostHidden(@NonNull PostItem post) {
        renderFilteredGroups();
    }

    private void promptCreateGroup() {
        if (!isAdded()) return;
        Context context = requireContext();
        FirebaseUser user = new FirebaseAuthGateway(context).getCurrentUser();
        if (user == null) {
            promptSignIn("Đăng nhập để tạo nhóm mới",
                    "Bạn cần đăng nhập tài khoản Loopi để lập hội nhóm trao đổi & mua bán mới.");
            return;
        }
        dismissActiveSheet();
        SheetFbGroupFormBinding sheet = SheetFbGroupFormBinding.inflate(getLayoutInflater());
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        sheet.tvGroupFormTitle.setText("Tạo hội nhóm mới");
        sheet.tvGroupFormSubtitle.setText("Xây dựng cộng đồng chia sẻ đồ cũ và khu vực của bạn");
        sheet.btnSubmitGroupForm.setText("Tạo nhóm");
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
                        context,
                        "Chọn phạm vi khu vực",
                        true,
                        sheet.etGroupLocation.getText() == null ? "" : sheet.etGroupLocation.getText().toString(),
                        picked -> {
                            if (dialog.isShowing()) sheet.etGroupLocation.setText(picked);
                        }));

        sheet.btnSubmitGroupForm.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            String name = sheet.etGroupName.getText() == null ? "" : sheet.etGroupName.getText().toString().trim();
            String topic = sheet.etGroupTopic.getText() == null ? "" : sheet.etGroupTopic.getText().toString().trim();
            String loc = sheet.etGroupLocation.getText() == null ? "" : sheet.etGroupLocation.getText().toString().trim();
            String desc = sheet.etGroupDesc.getText() == null ? "" : sheet.etGroupDesc.getText().toString().trim();
            boolean reqMembers = sheet.swGroupMemberApproval.isChecked();
            boolean reqPosts = sheet.swGroupPostApproval.isChecked();
            sheet.inputGroupName.setError(null);
            sheet.inputGroupDesc.setError(null);
            sheet.tvGroupFormError.setVisibility(View.GONE);
            if (name.length() < 4) {
                sheet.inputGroupName.setError("Nhập tên nhóm từ 4 ký tự trở lên");
                sheet.etGroupName.requestFocus();
                return;
            }
            if (desc.isEmpty()) {
                sheet.inputGroupDesc.setError("Vui lòng nhập mô tả ngắn cho hội nhóm");
                sheet.etGroupDesc.requestFocus();
                return;
            }
            v.setEnabled(false);
            resolveUserDisplayName(user, creatorName ->
                    repository.createGroup(name, desc, topic, loc, creatorName, reqMembers, reqPosts)
                            .addOnSuccessListener(requireActivity(), created -> {
                                if (dialog.isShowing()) dialog.dismiss();
                                if (!isAdded()) return;
                                Toast.makeText(requireContext(),
                                        "Đã tạo hội nhóm \"" + created.getName() + "\"!", Toast.LENGTH_SHORT).show();
                                onOpenGroup(created);
                            })
                            .addOnFailureListener(requireActivity(), err -> {
                                if (!isAdded() || !dialog.isShowing()) return;
                                v.setEnabled(true);
                                sheet.tvGroupFormError.setText("Chưa thể tạo nhóm lúc này. Vui lòng thử lại.");
                                sheet.tvGroupFormError.setVisibility(View.VISIBLE);
                            }));
        });

        dialog.setContentView(sheet.getRoot());
        LoopiBottomSheets.configureExpanded(dialog);
        dialog.setOnDismissListener(d -> {
            if (activeSheet == dialog) activeSheet = null;
        });
        activeSheet = dialog;
        dialog.show();
    }

    private interface NameCallback {
        void onName(@NonNull String name);
    }

    private void resolveUserDisplayName(@NonNull FirebaseUser user, @NonNull NameCallback callback) {
        if (!isAdded()) return;
        new UserProfileRepository().load(user.getUid()).addOnCompleteListener(requireActivity(), t -> {
            if (!isAdded()) return;
            UserProfile p = t.isSuccessful() ? t.getResult() : null;
            if (p != null && !p.getDisplayName().trim().isEmpty()) {
                callback.onName(p.getDisplayName().trim());
            } else if (user.getDisplayName() != null && !user.getDisplayName().trim().isEmpty()) {
                callback.onName(user.getDisplayName().trim());
            } else if (user.getEmail() != null && user.getEmail().contains("@")) {
                callback.onName(user.getEmail().substring(0, user.getEmail().indexOf('@')));
            } else {
                callback.onName("Thành viên Loopi");
            }
        });
    }

    private void promptSignIn(String title, String msg) {
        if (!isAdded()) return;
        dismissActiveDialog();
        AlertDialog dialog = LoopiDialogs.builder(requireContext())
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("Đăng nhập", (d, w) ->
                        startActivity(new Intent(requireContext(), LoginActivity.class)))
                .setNegativeButton("Để sau", null)
                .show();
        dialog.setOnDismissListener(d -> {
            if (activeDialog == dialog) activeDialog = null;
        });
        activeDialog = dialog;
    }

    private void dismissActiveSheet() {
        if (activeSheet != null) {
            if (activeSheet.isShowing()) {
                activeSheet.dismiss();
            }
            activeSheet = null;
        }
    }

    private void dismissActiveDialog() {
        if (activeDialog != null) {
            if (activeDialog.isShowing()) {
                activeDialog.dismiss();
            }
            activeDialog = null;
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt("active_groups_tab", activeTab);
        outState.putBoolean("search_expanded", searchExpanded);
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onDestroyView() {
        groupGeneration++;
        loading = false;
        loadingListings = false;
        loadingMore = false;
        dismissActiveSheet();
        dismissActiveDialog();
        if (groupFeedAdapter != null) {
            groupFeedAdapter.dismissActiveSnackbar();
        }
        if (binding != null) {
            SkeletonHelper.stop(binding.skeletonGroupsList.getRoot());
            binding.rvGroupsList.clearOnScrollListeners();
            binding.rvGroupsList.setAdapter(null);
        }
        forYouConcatAdapter = null;
        forYouHeaderAdapter = null;
        groupFeedAdapter = null;
        linearLayoutManager = null;
        discoverGridLayoutManager = null;
        adapter = null;
        binding = null;
        super.onDestroyView();
    }
}
