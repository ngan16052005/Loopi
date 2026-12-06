package com.campus.share.ui.search;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;

import com.campus.share.MainActivity;
import com.campus.share.R;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.databinding.FragmentSavedPostsBinding;
import com.campus.share.model.PostItem;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.common.PostAdapter;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.UiSupport;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.auth.FirebaseUser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Saved posts content hosted inside MainActivity or SavedPostsActivity.
 */
public class SavedPostsFragment extends Fragment {

    private static final String ARG_EMBEDDED = "arg_embedded";

    private enum SavedFilter { ALL, DO_CU, NHA_TRO, THAT_LAC, TANG_DO }

    private FragmentSavedPostsBinding binding;
    private PostAdapter adapter;
    private List<PostItem> savedPosts = new ArrayList<>();
    private List<PostItem> cloudSavedPosts = new ArrayList<>();
    private SavedFilter selectedFilter = SavedFilter.ALL;
    private Typeface chipTypefaceNormal;
    private Typeface chipTypefaceBold;
    private boolean cloudSavedPostsLoading;
    private String cloudSavedIdsSignature = "";
    private String lastSessionUid = null;
    private long cloudSavedPostsLoadedAt;
    private boolean cloudSavedLoadFailed;
    private int loadGeneration;
    private Snackbar cloudError;
    private boolean embedded;

    public static SavedPostsFragment newInstance(boolean embedded) {
        SavedPostsFragment fragment = new SavedPostsFragment();
        Bundle args = new Bundle();
        args.putBoolean(ARG_EMBEDDED, embedded);
        fragment.setArguments(args);
        return fragment;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentSavedPostsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ViewCompat.setAccessibilityHeading(binding.tvSavedPostsTitle, true);
        Context context = requireContext();
        MockDataRepository.init(context);
        Typeface baseChipTypeface = ResourcesCompat.getFont(context, R.font.be_vietnam_pro);
        if (baseChipTypeface != null) {
            chipTypefaceNormal = Typeface.create(baseChipTypeface, Typeface.NORMAL);
            chipTypefaceBold = Typeface.create(baseChipTypeface, Typeface.BOLD);
        }
        embedded = getArguments() != null && getArguments().getBoolean(ARG_EMBEDDED, false);

        if (savedInstanceState != null) {
            try {
                selectedFilter = SavedFilter.valueOf(savedInstanceState.getString("saved_filter", "ALL"));
            } catch (IllegalArgumentException ignored) {
                selectedFilter = SavedFilter.ALL;
            }
        }

        if (embedded) {
            binding.btnBackSavedPosts.setVisibility(View.GONE);
        } else {
            binding.btnBackSavedPosts.setVisibility(View.VISIBLE);
            binding.btnBackSavedPosts.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                requireActivity().finish();
            });
        }

        binding.btnClearSavedSearch.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            binding.etSearchSaved.setText("");
            scrollSavedToTop();
        });
        binding.btnResetSavedFilter.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            resetSavedFilters();
        });
        binding.btnSavedEmptyAction.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (currentFirebaseUid().isEmpty()) {
                startActivity(new Intent(requireContext(), LoginActivity.class));
            } else if (!ListingText.normalize(binding.etSearchSaved.getText().toString()).isEmpty()
                    || selectedFilter != SavedFilter.ALL) {
                resetSavedFilters();
            } else if (cloudSavedLoadFailed) {
                loadCloudSavedPosts(MockDataRepository.getSavedPostIds(), true);
            } else if (getActivity() instanceof MainActivity) {
                ((MainActivity) requireActivity()).selectTab(1);
            } else {
                Intent intent = new Intent(requireContext(), MainActivity.class);
                intent.putExtra("OPEN_TAB", 1);
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
                requireActivity().finish();
            }
        });
        binding.etSearchSaved.setOnEditorActionListener((v, actionId, event) -> {
            boolean isSearch = actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE;
            boolean isEnter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
            if (!isSearch && !isEnter) return false;
            if (isEnter && event.getAction() != KeyEvent.ACTION_DOWN) return true;
            hideKeyboard(v);
            v.clearFocus();
            scrollSavedToTop();
            return true;
        });

        binding.chipSavedAll.setOnClickListener(v -> selectFilter(v, SavedFilter.ALL));
        binding.chipSavedSecondHand.setOnClickListener(v -> selectFilter(v, SavedFilter.DO_CU));
        binding.chipSavedRoom.setOnClickListener(v -> selectFilter(v, SavedFilter.NHA_TRO));
        binding.chipSavedLostFound.setOnClickListener(v -> selectFilter(v, SavedFilter.THAT_LAC));
        binding.chipSavedGiveaway.setOnClickListener(v -> selectFilter(v, SavedFilter.TANG_DO));
        updatePillarChips();

        savedPosts = new ArrayList<>(MockDataRepository.getSavedPosts());
        binding.rvSavedList.setLayoutManager(new GridLayoutManager(context,
                UiSupport.listingColumns(context)));
        adapter = PostAdapter.forSavedPosts(savedPosts, post -> {
            Intent intent = new Intent(requireContext(), ProductDetailsActivity.class);
            intent.putExtra("POST_ITEM", post);
            startActivity(intent);
        });
        adapter.setOnSavedStateChangedListener(() -> refreshSavedPosts(true));
        binding.rvSavedList.setAdapter(adapter);
        binding.swipeRefreshSaved.setColorSchemeResources(R.color.loopi_primary);
        binding.swipeRefreshSaved.setOnChildScrollUpCallback((parent, child) ->
                binding != null && binding.rvSavedList.getVisibility() == View.VISIBLE
                        && binding.rvSavedList.canScrollVertically(-1));
        binding.swipeRefreshSaved.setOnRefreshListener(
                () -> loadCloudSavedPosts(MockDataRepository.getSavedPostIds(), true));

        binding.etSearchSaved.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterSaved(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        refreshSavedPosts(true);
    }

    private void selectFilter(@NonNull View chip, SavedFilter filter) {
        chip.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        selectedFilter = filter;
        updatePillarChips();
        filterSaved(binding.etSearchSaved.getText().toString());
        scrollSavedToTop();
    }

    private void resetSavedFilters() {
        if (binding == null) return;
        hideKeyboard(binding.etSearchSaved);
        binding.etSearchSaved.clearFocus();
        selectedFilter = SavedFilter.ALL;
        updatePillarChips();
        if (binding.etSearchSaved.length() > 0) {
            binding.etSearchSaved.setText("");
        } else {
            filterSaved("");
        }
        scrollSavedToTop();
    }

    private void hideKeyboard(@Nullable View view) {
        if (!isAdded() || view == null) return;
        InputMethodManager input = (InputMethodManager) requireContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (input != null && view.getWindowToken() != null) {
            input.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    private void scrollSavedToTop() {
        if (binding == null) return;
        binding.rvSavedList.post(() -> {
            if (binding != null && isAdded() && binding.rvSavedList.getVisibility() == View.VISIBLE) {
                binding.rvSavedList.scrollToPosition(0);
            }
        });
    }

    private void updatePillarChips() {
        if (binding == null || !isAdded()) return;
        Context context = requireContext();
        int secondHandCount = 0;
        int roomCount = 0;
        int lostFoundCount = 0;
        int giveawayCount = 0;
        for (PostItem post : savedPosts) {
            if (post == null) continue;
            if (matchesCategory(post, SavedFilter.DO_CU)) secondHandCount++;
            else if (matchesCategory(post, SavedFilter.NHA_TRO)) roomCount++;
            else if (matchesCategory(post, SavedFilter.THAT_LAC)) lostFoundCount++;
            else if (matchesCategory(post, SavedFilter.TANG_DO)) giveawayCount++;
        }

        binding.chipSavedAll.setText(savedPosts.isEmpty() ? "Tất cả" : "Tất cả (" + savedPosts.size() + ")");
        binding.chipSavedSecondHand.setText(secondHandCount > 0 ? "Đồ cũ (" + secondHandCount + ")" : "Đồ cũ");
        binding.chipSavedRoom.setText(roomCount > 0 ? "Phòng trọ (" + roomCount + ")" : "Phòng trọ");
        binding.chipSavedLostFound.setText(lostFoundCount > 0 ? "Thất lạc (" + lostFoundCount + ")" : "Thất lạc");
        binding.chipSavedGiveaway.setText(giveawayCount > 0 ? "Tặng 0đ (" + giveawayCount + ")" : "Tặng 0đ");

        TextView[] chips = {
                binding.chipSavedAll,
                binding.chipSavedSecondHand,
                binding.chipSavedRoom,
                binding.chipSavedLostFound,
                binding.chipSavedGiveaway
        };
        SavedFilter[] values = {
                SavedFilter.ALL,
                SavedFilter.DO_CU,
                SavedFilter.NHA_TRO,
                SavedFilter.THAT_LAC,
                SavedFilter.TANG_DO
        };
        int activeColor = ContextCompat.getColor(context, R.color.loopi_primary);
        int inactiveColor = ContextCompat.getColor(context, R.color.fb_text_primary);
        for (int i = 0; i < chips.length; i++) {
            boolean active = selectedFilter == values[i];
            chips[i].setSelected(active);
            chips[i].setTextColor(active ? activeColor : inactiveColor);
            if (active && chipTypefaceBold != null) {
                chips[i].setTypeface(chipTypefaceBold);
            } else if (!active && chipTypefaceNormal != null) {
                chips[i].setTypeface(chipTypefaceNormal);
            } else {
                chips[i].setTypeface(chips[i].getTypeface(), active ? Typeface.BOLD : Typeface.NORMAL);
            }
        }
    }

    private boolean matchesFilter(PostItem post) {
        return matchesCategory(post, selectedFilter);
    }

    private static boolean matchesCategory(PostItem post, SavedFilter filter) {
        switch (filter) {
            case DO_CU: return post.getPostType() == PostItem.PostType.DO_CU
                    || post.getPostType() == PostItem.PostType.TRAO_DOI;
            case NHA_TRO: return post.getPostType() == PostItem.PostType.NHA_TRO;
            case THAT_LAC: return post.getPostType() == PostItem.PostType.THAT_LAC
                    || post.getPostType() == PostItem.PostType.NHAT_DUOC;
            case TANG_DO: return post.getPostType() == PostItem.PostType.TANG_DO;
            default: return true;
        }
    }

    private String currentFirebaseUid() {
        if (!isAdded()) return "";
        FirebaseUser user = new FirebaseAuthGateway(requireContext()).getCurrentUser();
        return user == null ? "" : user.getUid();
    }

    private static List<PostItem> fallbackCachedCloudSavedPosts(List<String> savedIds) {
        if (savedIds == null || savedIds.isEmpty()) return Collections.emptyList();
        List<PostItem> cachedActive = new MarketplaceListingRepository().peekCachedActiveListings();
        if (cachedActive == null || cachedActive.isEmpty()) return Collections.emptyList();
        Set<String> idSet = new HashSet<>(savedIds);
        List<PostItem> matched = new ArrayList<>();
        for (PostItem post : cachedActive) {
            if (post != null && post.getId() != null && idSet.contains(post.getId())) {
                matched.add(post);
            }
        }
        return matched;
    }

    private void refreshSavedPosts(boolean loadCloud) {
        if (binding == null || !isAdded()) return;
        Context context = requireContext();
        String currentUid = currentFirebaseUid();
        if (currentUid.isEmpty()) {
            lastSessionUid = "";
            cloudSavedPosts = new ArrayList<>();
            cloudSavedIdsSignature = "";
            cloudSavedPostsLoadedAt = 0L;
            cloudSavedLoadFailed = false;
            cloudSavedPostsLoading = false;
            savedPosts = new ArrayList<>();
            binding.swipeRefreshSaved.setRefreshing(false);

            filterSaved(binding.etSearchSaved.getText().toString());
            return;
        }

        if (!currentUid.equals(lastSessionUid)) {
            lastSessionUid = currentUid;
            cloudSavedPosts = new ArrayList<>();
            cloudSavedIdsSignature = "";
            cloudSavedPostsLoadedAt = 0L;
            cloudSavedLoadFailed = false;
        }
        List<String> savedIds = MockDataRepository.getSavedPostIds();
        cloudSavedPosts.removeIf(post -> !savedIds.contains(post.getId()));
        List<String> sortedIds = new ArrayList<>(savedIds);
        Collections.sort(sortedIds);
        boolean hasCurrentCloudSnapshot = cloudSavedPostsLoadedAt > 0L
                && sortedIds.toString().equals(cloudSavedIdsSignature);
        List<PostItem> remoteSource = hasCurrentCloudSnapshot
                ? cloudSavedPosts
                : fallbackCachedCloudSavedPosts(savedIds);
        List<PostItem> merged = MarketplaceListingRepository.mergeCloudListingsOnly(
                MockDataRepository.getSavedPosts(), remoteSource);
        savedPosts = UgcModerationStore.filterVisiblePosts(context, merged);
        filterSaved(binding.etSearchSaved.getText().toString());
        if (loadCloud) loadCloudSavedPosts(savedIds);
    }

    private void loadCloudSavedPosts(List<String> savedIds) {
        loadCloudSavedPosts(savedIds, false);
    }

    private void loadCloudSavedPosts(List<String> savedIds, boolean forceRefresh) {
        if (binding == null || !isAdded()) return;
        List<String> sortedIds = new ArrayList<>(savedIds);
        Collections.sort(sortedIds);
        String requestedSignature = sortedIds.toString();
        if (!forceRefresh && requestedSignature.equals(cloudSavedIdsSignature)
                && System.currentTimeMillis() - cloudSavedPostsLoadedAt < 30_000L) return;
        if (cloudSavedPostsLoading) return;
        if (sortedIds.isEmpty()) {
            cloudSavedLoadFailed = false;
            dismissCloudError();
            binding.swipeRefreshSaved.setRefreshing(false);
            cloudSavedPosts = new ArrayList<>();
            cloudSavedIdsSignature = requestedSignature;
            cloudSavedPostsLoadedAt = System.currentTimeMillis();
            refreshSavedPosts(false);
            return;
        }

        cloudSavedPostsLoading = true;
        cloudSavedLoadFailed = false;
        final int requestGen = ++loadGeneration;
        filterSaved(binding.etSearchSaved.getText().toString());
        new MarketplaceListingRepository().loadByIds(sortedIds)
                .addOnSuccessListener(posts -> {
                    if (requestGen != loadGeneration) return;
                    cloudSavedPostsLoading = false;
                    cloudSavedLoadFailed = false;
                    dismissCloudError();
                    cloudSavedIdsSignature = requestedSignature;
                    cloudSavedPostsLoadedAt = System.currentTimeMillis();
                    cloudSavedPosts = new ArrayList<>(posts);
                    if (binding != null && isAdded()) {
                        binding.swipeRefreshSaved.setRefreshing(false);
                        refreshSavedPosts(false);
                        List<String> currentIds = MockDataRepository.getSavedPostIds();
                        Collections.sort(currentIds);
                        if (!currentIds.toString().equals(requestedSignature)) {
                            loadCloudSavedPosts(currentIds);
                        }
                    }
                })
                .addOnFailureListener(error -> {
                    if (requestGen != loadGeneration) return;
                    cloudSavedPostsLoading = false;
                    cloudSavedLoadFailed = true;
                    android.util.Log.w("SavedPostsFragment", "Could not load saved cloud listings", error);
                    if (binding == null || !isAdded()) return;
                    binding.swipeRefreshSaved.setRefreshing(false);
                    filterSaved(binding.etSearchSaved.getText().toString());
                    if (forceRefresh) {
                        dismissCloudError();
                        cloudError = Snackbar.make(binding.getRoot(),
                                "Chưa tải được tin đã lưu. Nội dung đã có vẫn được giữ.", Snackbar.LENGTH_LONG)
                                .setAction("Thử lại", view -> loadCloudSavedPosts(MockDataRepository.getSavedPostIds(), true));
                        cloudError.show();
                    }
                });
    }

    private void filterSaved(String query) {
        if (binding == null || !isAdded() || adapter == null) return;
        boolean signedIn = !currentFirebaseUid().isEmpty();
        if (!signedIn) {
            adapter.updateList(Collections.emptyList());
            binding.tvSavedHeaderCountBadge.setVisibility(View.GONE);
            binding.savedSearchContainer.setVisibility(View.GONE);
            binding.scrollSavedPillarChips.setVisibility(View.GONE);
            binding.btnClearSavedSearch.setVisibility(View.GONE);
            binding.layoutSavedSummaryBar.setVisibility(View.GONE);
            binding.tvSavedResultCount.setVisibility(View.GONE);
            binding.btnResetSavedFilter.setVisibility(View.GONE);
            binding.tvSavedEmptyTitle.setText("Đăng nhập để xem tin đã lưu");
            binding.tvEmptySavedList.setText("Lưu lại đồ cũ, phòng trọ và tin quan trọng để xem nhanh trên mọi thiết bị.");
            binding.ivSavedEmptyIcon.setImageResource(R.drawable.cs_ic_heart);
            binding.btnSavedEmptyAction.setText("Đăng nhập ngay");
            binding.btnSavedEmptyAction.setEnabled(true);
            binding.layoutEmptySaved.setVisibility(View.VISIBLE);
            binding.rvSavedList.setVisibility(View.GONE);
            return;
        }
        String q = ListingText.normalize(query);
        boolean searching = !q.isEmpty();
        boolean filtering = searching || selectedFilter != SavedFilter.ALL;
        boolean showControls = !savedPosts.isEmpty() || filtering;
        binding.savedSearchContainer.setVisibility(showControls ? View.VISIBLE : View.GONE);
        binding.scrollSavedPillarChips.setVisibility(showControls ? View.VISIBLE : View.GONE);

        if (savedPosts.isEmpty()) {
            binding.tvSavedHeaderCountBadge.setVisibility(View.GONE);
        } else {
            binding.tvSavedHeaderCountBadge.setText(savedPosts.size() + " tin");
            binding.tvSavedHeaderCountBadge.setContentDescription(getResources().getQuantityString(
                    R.plurals.saved_posts_count, savedPosts.size(), savedPosts.size()));
            binding.tvSavedHeaderCountBadge.setVisibility(View.VISIBLE);
        }
        updatePillarChips();

        List<PostItem> filtered = new ArrayList<>();
        for (PostItem p : savedPosts) {
            if (!matchesFilter(p)) continue;
            if (q.isEmpty()
                    || ListingText.normalize(p.getTitle()).contains(q)
                    || ListingText.normalize(p.getDescription()).contains(q)
                    || ListingText.normalize(p.getLocation()).contains(q)) {
                filtered.add(p);
            }
        }
        adapter.updateList(filtered);
        binding.btnClearSavedSearch.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        String savedCount = getResources().getQuantityString(R.plurals.saved_posts_count,
                savedPosts.size(), savedPosts.size());
        binding.layoutSavedSummaryBar.setVisibility(filtered.isEmpty() ? View.GONE : View.VISIBLE);
        binding.tvSavedResultCount.setVisibility(filtered.isEmpty() ? View.GONE : View.VISIBLE);
        binding.btnResetSavedFilter.setVisibility(!filtered.isEmpty() && filtering ? View.VISIBLE : View.GONE);
        binding.tvSavedResultCount.setText(filtering
                ? getResources().getQuantityString(R.plurals.saved_posts_filtered_count,
                        filtered.size(), filtered.size(), savedCount)
                : savedCount);
        binding.tvSavedEmptyTitle.setText(filtering
                ? "Chưa tìm thấy tin phù hợp"
                : "Chưa có tin nào được lưu");
        binding.tvEmptySavedList.setText(searching
                ? "Thử từ khóa khác hoặc đặt lại bộ lọc để xem toàn bộ tin đã lưu."
                : filtering
                ? "Chưa có tin đã lưu nào trong chuyên mục này. Chạm bên dưới để xem tất cả."
                : "Chạm biểu tượng trái tim trên tin bạn quan tâm để lưu lại và xem nhanh khi cần.");
        binding.ivSavedEmptyIcon.setImageResource(filtering ? R.drawable.cs_ic_search : R.drawable.cs_ic_heart);
        binding.btnSavedEmptyAction.setText(searching ? "Xóa tìm kiếm"
                : selectedFilter != SavedFilter.ALL ? "Xem tất cả đã lưu" : "Khám phá ngay");
        binding.btnSavedEmptyAction.setEnabled(filtering || !cloudSavedPostsLoading);
        if (filtered.isEmpty() && !filtering && cloudSavedLoadFailed) {
            binding.tvSavedEmptyTitle.setText("Chưa tải được tin đã lưu");
            binding.tvEmptySavedList.setText("Danh sách đã lưu vẫn được giữ trên thiết bị. Kiểm tra kết nối rồi thử lại.");
            binding.btnSavedEmptyAction.setText("Thử lại");
        } else if (filtered.isEmpty() && !filtering && cloudSavedPostsLoading) {
            binding.tvSavedEmptyTitle.setText("Đang tải tin đã lưu…");
            binding.tvEmptySavedList.setText("Đang kiểm tra các tin bạn đã lưu.");
            binding.btnSavedEmptyAction.setText("Đang tải…");
        }
        binding.layoutEmptySaved.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
        binding.rvSavedList.setVisibility(filtered.isEmpty() ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putString("saved_filter", selectedFilter.name());
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (adapter != null) {
            refreshSavedPosts(true);
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        dismissCloudError();
    }

    private void dismissCloudError() {
        if (cloudError != null) {
            cloudError.dismiss();
            cloudError = null;
        }
    }

    @Override
    public void onDestroyView() {
        loadGeneration++;
        cloudSavedPostsLoading = false;
        dismissCloudError();
        if (binding != null) {
            binding.rvSavedList.setAdapter(null);
        }
        adapter = null;
        binding = null;
        super.onDestroyView();
    }
}
