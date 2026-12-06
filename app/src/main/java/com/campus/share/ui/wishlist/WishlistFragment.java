package com.campus.share.ui.wishlist;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.view.ViewCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.campus.share.MainActivity;
import com.campus.share.R;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.databinding.FragmentWishlistBinding;
import com.campus.share.model.PostItem;
import com.campus.share.ui.common.LoopiBottomSheets;
import com.campus.share.ui.common.PaginationScrollListener;
import com.campus.share.ui.common.PostAdapter;
import com.campus.share.ui.common.SkeletonHelper;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.UiSupport;
import com.campus.share.utils.VietnamLocations;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.firestore.DocumentSnapshot;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public class WishlistFragment extends Fragment {

    private static final int EXPLORE_INITIAL_PAGE_SIZE = 30;
    private static final Pattern NON_ALNUM_PATTERN = Pattern.compile("[^a-z0-9]+");

    private static final String[] CATEGORY_TABS = {
            "Tất cả", "Đồ Cũ", "Thất Lạc", "Phòng Trọ", "Tặng 0đ", "Đã lưu"
    };
    private static final String[] PICKER_CATEGORIES = {
            "Tất cả", "Thời trang", "Điện tử", "Gia dụng", "Thể thao",
            "Phương tiện", "Sách vở", "Đồ Cũ", "Thất Lạc", "Phòng Trọ", "Tặng 0đ", "Đã lưu"
    };
    private static final String[] SORT_SHEET_LABELS = {
            "Đề xuất", "Giá thấp đến cao", "Giá cao đến thấp", "Khoảng cách gần nhất"
    };
    private static final String[] SORT_CHIP_LABELS = {
            "Đề xuất", "Giá tăng", "Giá giảm", "Gần nhất"
    };
    private static final String[] ROOM_PRICE_SHEET_LABELS = {
            "Tất cả mức thuê",
            "Dưới 2.000.000 đ/tháng",
            "Từ 2.000.000 – 3.500.000 đ/tháng",
            "Trên 3.500.000 đ/tháng"
    };
    private static final String[] DEFAULT_PRICE_SHEET_LABELS = {
            "Tất cả mức giá",
            "Miễn phí (0đ) / Tặng đồ",
            "Dưới 2.000.000 đ",
            "Từ 2.000.000 đ trở lên"
    };
    private static final String[] ROOM_PRICE_QUICK_LABELS = {
            "Tất cả mức thuê", "Dưới 2 triệu", "2 – 3,5 triệu", "Trên 3,5 triệu"
    };
    private static final String[] DEFAULT_PRICE_QUICK_LABELS = {
            "Tất cả mức giá", "Miễn phí (0đ)", "Dưới 2 triệu", "Từ 2 triệu"
    };
    private static final String[] ROOM_PRICE_CHIP_LABELS = {
            "Giá thuê", "Dưới 2 triệu", "2 – 3,5 triệu", "Trên 3,5 triệu"
    };
    private static final String[] DEFAULT_PRICE_CHIP_LABELS = {
            "Mức giá", "Miễn phí", "Dưới 2 triệu", "Từ 2 triệu"
    };
    private static final String[] RADIUS_OPTIONS = {
            "Toàn bộ bán kính", "Trong 1 km", "Trong 2 km", "Trong 3 km"
    };
    private static final float[] RADIUS_VALUES = {999f, 1.0f, 2.0f, 3.0f};
    private static final String[] RADIUS_SHORT_LABELS = {
            "Khoảng cách", "≤ 1 km", "≤ 2 km", "≤ 3 km"
    };
    private static final String[] SUB_FILTERS_LOST_FOUND = {"Tất cả", "Cần tìm đồ", "Nhặt được của rơi"};
    private static final String[] SUB_FILTERS_ROOM = {"Tất cả", "Còn phòng", "Tìm ở ghép"};
    private static final String[] SUB_FILTERS_SECONDHAND = {
            "Tất cả", "Điện tử", "Sách vở", "Gia dụng", "Thời trang", "Phương tiện"
    };
    private static final String[] EMPTY_SUB_FILTERS = new String[0];

    private static final String[] KW_FASHION = normalizeKeywordTokens(
            "áo", "quần", "váy", "giày", "dép", "túi", "balo", "thời trang");
    private static final String[] KW_ELECTRONICS = normalizeKeywordTokens(
            "máy ảnh", "camera", "điện thoại", "laptop", "máy tính", "máy chơi game", "ps4", "tai nghe", "loa");
    private static final String[] KW_APPLIANCES = normalizeKeywordTokens(
            "tủ lạnh", "máy giặt", "bàn", "ghế", "sofa", "nồi", "bếp", "gia dụng");
    private static final String[] KW_SPORTS = normalizeKeywordTokens(
            "thể thao", "bóng", "vợt", "tạ", "găng boxing", "máy chạy bộ");
    private static final String[] KW_VEHICLES = normalizeKeywordTokens(
            "xe máy", "xe đạp", "ô tô", "xe tay ga", "vision", "scooter");
    private static final String[] KW_BOOKS = normalizeKeywordTokens(
            "sách", "giáo trình", "truyện", "vở", "từ điển");
    private static final String[] KW_ALL_KNOWN = concatTokenArrays(
            KW_FASHION, KW_ELECTRONICS, KW_APPLIANCES, KW_SPORTS, KW_VEHICLES, KW_BOOKS);

    private static String[] normalizeKeywordTokens(String... rawKeywords) {
        String[] normalized = new String[rawKeywords.length];
        for (int i = 0; i < rawKeywords.length; i++) {
            normalized[i] = " " + NON_ALNUM_PATTERN.matcher(ListingText.normalize(rawKeywords[i]))
                    .replaceAll(" ").trim() + " ";
        }
        return normalized;
    }

    private static String[] concatTokenArrays(String[]... arrays) {
        int total = 0;
        for (String[] a : arrays) total += a.length;
        String[] combined = new String[total];
        int offset = 0;
        for (String[] a : arrays) {
            System.arraycopy(a, 0, combined, offset, a.length);
            offset += a.length;
        }
        return combined;
    }

    public static class ExploreResults extends ViewModel {
        private List<PostItem> listings = new ArrayList<>();
        private boolean loaded;
        private boolean hasMore;
        private DocumentSnapshot cursor;
        private int autoFillBudget = 3;
    }

    private FragmentWishlistBinding binding;
    private PostAdapter adapter;
    private TextView dynamicCategoryChip;
    private Typeface baseFontNormal;
    private Typeface baseFontBold;
    private List<PostItem> allPosts;
    private ExploreResults results;
    private boolean resumeWithRetainedResults;
    private boolean remoteListingsLoading;
    private boolean loadingMoreListings;
    private int loadGeneration;
    private Snackbar marketplaceError;
    private BottomSheetDialog activeSheet;
    private String selectedCategory = "Tất cả";
    private int selectedSubFilter = 0;
    private String selectedCity = "Toàn Quốc";
    private int selectedPriceOption = 0; // 0: Tất cả, 1: Miễn phí 0đ, 2: Dưới 2 triệu, 3: Trên 2 triệu
    private float maxRadiusKm = 999f;    // 999f = Tất cả bán kính
    private int sortOption = 0;
    private boolean suppressSearchTextWatcher;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentWishlistBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ViewCompat.setAccessibilityHeading(binding.tvExploreTitle, true);
        Typeface loopiFont = ResourcesCompat.getFont(requireContext(), R.font.be_vietnam_pro);
        if (loopiFont != null) {
            baseFontNormal = Typeface.create(loopiFont, Typeface.NORMAL);
            baseFontBold = Typeface.create(loopiFont, Typeface.BOLD);
        }

        results = new ViewModelProvider(this).get(ExploreResults.class);
        resumeWithRetainedResults = savedInstanceState != null && results.loaded;
        if (!results.loaded) {
            List<PostItem> cachedCloud = new MarketplaceListingRepository().peekCachedActiveListings();
            if (cachedCloud != null) {
                results.listings = MarketplaceListingRepository.filterApprovedForPublicFeed(cachedCloud);
            }
        }
        boolean signedIn = new FirebaseAuthGateway(requireContext()).getCurrentUser() != null;
        allPosts = MarketplaceListingRepository.mergeFeedForSession(
                signedIn, MockDataRepository.getMyPosts(), MockDataRepository.getAllPosts(), results.listings);
        int cols = UiSupport.listingColumns(requireContext());
        GridLayoutManager gridManager = new GridLayoutManager(requireContext(), cols);
        adapter = PostAdapter.forExplorePosts(allPosts, this::openPostDetails);
        binding.rvWishlistGrid.setLayoutManager(gridManager);
        binding.rvWishlistGrid.setItemAnimator(null);
        binding.rvWishlistGrid.setAdapter(adapter);
        binding.footerLoadMore.tvLoadMoreLabel.setText("Đang tải thêm tin đăng…");
        binding.rvWishlistGrid.addOnScrollListener(new PaginationScrollListener(
                new PaginationScrollListener.Callback() {
                    @Override
                    public boolean canLoadMore() {
                        return binding != null && isAdded()
                                && results.hasMore && !remoteListingsLoading && !loadingMoreListings;
                    }

                    @Override
                    public void onLoadMore() {
                        loadNextExplorePage();
                    }
                }));
        binding.rvWishlistGrid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (binding == null || !isAdded()) return;
                if (dy < 0 && !loadingMoreListings) {
                    hideExploreFooter();
                    return;
                }
                if (dy > 0 && !results.hasMore && !remoteListingsLoading && !loadingMoreListings
                        && adapter != null && adapter.getItemCount() > 0
                        && !recyclerView.canScrollVertically(1)
                        && recyclerView.canScrollVertically(-1)) {
                    showExploreEndOfFeedFooter();
                }
            }
        });

        String pendingCat = MockDataRepository.consumePendingCategoryFilter();
        if (pendingCat != null && !pendingCat.isEmpty()) {
            selectedCategory = pendingCat;
        }
        String pendingCity = MockDataRepository.getPendingCityFilter();
        if (pendingCity != null && !pendingCity.isEmpty()) {
            selectedCity = pendingCity;
            binding.tvLocationFilterLabel.setText(selectedCity);
        }

        if (savedInstanceState != null) {
            selectedCategory = savedInstanceState.getString("category", "Tất cả");
            selectedSubFilter = savedInstanceState.getInt("sub_filter", 0);
            selectedCity = savedInstanceState.getString("city", "Toàn Quốc");
            selectedPriceOption = savedInstanceState.getInt("price", 0);
            maxRadiusKm = savedInstanceState.getFloat("radius", 999f);
            sortOption = savedInstanceState.getInt("sort", 0);
            binding.etSearchWishlist.setText(savedInstanceState.getString("query", ""));
            binding.tvLocationFilterLabel.setText(selectedCity);
            binding.tvNearbyRadiusLabel.setText(maxRadiusKm >= 999f ? "Khoảng cách" : "≤ " + (int) maxRadiusKm + " km");
        }
        setupCategoryChips();

        binding.btnBackExplore.setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).selectTab(0);
            }
        });
        binding.btnSelectListingCategory.setOnClickListener(v -> showCategoryPicker());
        binding.btnQuickSearch.setOnClickListener(v -> focusQuickSearch());
        binding.btnQuickFilter.setOnClickListener(v -> showQuickFilterSheet());

        binding.swipeRefreshExplore.setColorSchemeResources(R.color.loopi_primary);
        binding.swipeRefreshExplore.setOnChildScrollUpCallback((parent, child) ->
                binding != null && binding.rvWishlistGrid.getVisibility() == View.VISIBLE
                        && binding.rvWishlistGrid.canScrollVertically(-1));
        binding.swipeRefreshExplore.setOnRefreshListener(() -> refreshRemoteListings(true));

        binding.btnLocationFilter.setOnClickListener(v -> showLocationPickerDialog());

        binding.btnNearbyRadius.setOnClickListener(v -> showRadiusPickerDialog());

        binding.btnChangeRadiusFilter.setOnClickListener(v -> showRadiusPickerDialog());

        binding.etSearchWishlist.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (suppressSearchTextWatcher) return;
                applyFilters(true);
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        binding.btnSortWishlist.setOnClickListener(v -> showSortPickerSheet());

        binding.btnFilterWishlist.setOnClickListener(v -> showPriceFilterSheet());

        binding.btnResetFilters.setOnClickListener(v -> resetFilters());
        binding.btnClearFilters.setOnClickListener(v -> resetFilters());
        binding.btnClearSearch.setOnClickListener(v -> {
            suppressSearchTextWatcher = true;
            binding.etSearchWishlist.setText("");
            suppressSearchTextWatcher = false;
            applyFilters(true);
        });
        binding.etSearchWishlist.setOnEditorActionListener((field, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH) return false;
            hideSearchKeyboard();
            return true;
        });
        applyFilters(false);
    }

    public void onCityFilterUpdated() {
        if (binding == null || adapter == null || !isAdded()) return;
        String city = MockDataRepository.getPendingCityFilter();
        if (city != null && !city.isEmpty()) {
            selectedCity = city;
            binding.tvLocationFilterLabel.setText(city);
        }
        applyFilters(true);
    }

    private void trackSheet(@NonNull BottomSheetDialog dialog) {
        dismissActiveSheet();
        dialog.setOnDismissListener(d -> {
            if (activeSheet == dialog) activeSheet = null;
        });
        activeSheet = dialog;
    }

    private void dismissActiveSheet() {
        if (activeSheet != null) {
            if (activeSheet.isShowing()) {
                activeSheet.dismiss();
            }
            activeSheet = null;
        }
    }

    private void showLocationPickerDialog() {
        if (!isAdded()) return;
        VietnamLocations.showSearchableLocationDialog(
                requireContext(),
                "Chọn khu vực",
                true,
                selectedCity,
                chosen -> {
                    if (binding == null || !isAdded()) return;
                    selectedCity = (chosen == null || chosen.trim().isEmpty()) ? "Toàn Quốc" : chosen.trim();
                    MockDataRepository.setPendingCityFilter(selectedCity);
                    binding.tvLocationFilterLabel.setText(selectedCity);
                    applyFilters(true);
                });
    }

    private void showSortPickerSheet() {
        if (!isAdded()) return;
        trackSheet(LoopiBottomSheets.showSingleChoice(
                requireContext(),
                "Sắp xếp tin đăng",
                "Chọn thứ tự ưu tiên hiển thị bài đăng",
                SORT_SHEET_LABELS,
                sortOption,
                which -> {
                    if (binding == null || !isAdded()) return;
                    sortOption = which;
                    applyFilters(true);
                }));
    }

    private void showPriceFilterSheet() {
        if (!isAdded()) return;
        boolean isRoom = isRoomCategory();
        trackSheet(LoopiBottomSheets.showSingleChoice(
                requireContext(),
                isRoom ? "Chọn mức giá thuê" : "Chọn mức giá",
                null,
                isRoom ? ROOM_PRICE_SHEET_LABELS : DEFAULT_PRICE_SHEET_LABELS,
                selectedPriceOption,
                which -> {
                    if (binding == null || !isAdded()) return;
                    selectedPriceOption = which;
                    applyFilters(true);
                }));
    }

    private void showQuickFilterSheet() {
        if (binding == null || !isAdded()) return;
        boolean hidePrice = isLostFoundCategory() || "Tặng 0đ".equalsIgnoreCase(selectedCategory);
        boolean isRoom = isRoomCategory();
        String[] prices = isRoom ? ROOM_PRICE_QUICK_LABELS : DEFAULT_PRICE_QUICK_LABELS;
        String radiusLabel = maxRadiusKm >= 999f ? "Toàn bộ bán kính" : "Trong " + (int) maxRadiusKm + " km";

        List<LoopiBottomSheets.ActionItem> actions = new ArrayList<>();
        actions.add(LoopiBottomSheets.ActionItem.nav(
                "Danh mục",
                selectedCategory,
                R.drawable.cs_ic_storefront,
                this::showCategoryPicker));
        actions.add(LoopiBottomSheets.ActionItem.nav(
                "Khu vực",
                selectedCity,
                R.drawable.ic_location_pin,
                this::showLocationPickerDialog));
        actions.add(LoopiBottomSheets.ActionItem.nav(
                "Khoảng cách",
                radiusLabel,
                R.drawable.cs_ic_compass,
                this::showRadiusPickerDialog));
        if (!hidePrice) {
            actions.add(LoopiBottomSheets.ActionItem.nav(
                    isRoom ? "Mức giá thuê" : "Mức giá",
                    prices[Math.min(selectedPriceOption, prices.length - 1)],
                    R.drawable.cs_ic_filter,
                    this::showPriceFilterSheet));
        }
        actions.add(LoopiBottomSheets.ActionItem.nav(
                "Sắp xếp",
                SORT_SHEET_LABELS[Math.min(sortOption, SORT_SHEET_LABELS.length - 1)],
                R.drawable.cs_ic_sort,
                this::showSortPickerSheet));
        if (hasActiveFilters()) {
            actions.add(LoopiBottomSheets.ActionItem.danger(
                    "Đặt lại tất cả bộ lọc",
                    "Xóa toàn bộ bộ lọc và từ khóa đang chọn",
                    R.drawable.cs_ic_close,
                    this::resetFilters));
        }
        trackSheet(LoopiBottomSheets.showActions(
                requireContext(),
                "Bộ lọc nhanh",
                "Tùy chỉnh nhanh danh mục, khu vực, mức giá và sắp xếp",
                actions,
                null));
    }

    private void hideSearchKeyboard() {
        if (binding == null || !isAdded()) return;
        InputMethodManager keyboard = (InputMethodManager) requireContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) {
            keyboard.hideSoftInputFromWindow(binding.etSearchWishlist.getWindowToken(), 0);
        }
        binding.etSearchWishlist.clearFocus();
    }

    private boolean hasActiveFilters() {
        if (binding == null) return false;
        boolean hidePrice = isLostFoundCategory() || "Tặng 0đ".equalsIgnoreCase(selectedCategory);
        boolean hasQuery = binding.etSearchWishlist.length() > 0;
        return hasQuery
                || !"Tất cả".equalsIgnoreCase(selectedCategory)
                || selectedSubFilter != 0
                || !"Toàn Quốc".equalsIgnoreCase(selectedCity)
                || (!hidePrice && selectedPriceOption != 0)
                || maxRadiusKm < 999f
                || sortOption != 0;
    }

    private void resetFilters() {
        if (binding == null || !isAdded()) return;
        selectedCategory = "Tất cả";
        selectedSubFilter = 0;
        selectedCity = "Toàn Quốc";
        selectedPriceOption = 0;
        maxRadiusKm = 999f;
        sortOption = 0;
        MockDataRepository.setPendingCityFilter(selectedCity);
        binding.cardNearbyMapPanel.setVisibility(View.GONE);
        hideSearchKeyboard();
        suppressSearchTextWatcher = true;
        binding.etSearchWishlist.setText("");
        suppressSearchTextWatcher = false;
        setupCategoryChips();
        scrollHorizontalParentToStart(binding.categoryChipContainer);
        scrollHorizontalParentToStart((View) binding.btnLocationFilter.getParent());
        hideExploreFooter();
        applyFilters(true);
    }

    private void scrollHorizontalParentToStart(@Nullable View child) {
        if (child != null && child.getParent() instanceof HorizontalScrollView) {
            ((HorizontalScrollView) child.getParent()).smoothScrollTo(0, 0);
        }
    }

    private void showCategoryPicker() {
        if (!isAdded()) return;
        trackSheet(LoopiBottomSheets.showSingleChoice(
                requireContext(),
                "Chọn danh mục",
                null,
                PICKER_CATEGORIES,
                Arrays.asList(PICKER_CATEGORIES).indexOf(selectedCategory),
                which -> {
                    if (binding == null || !isAdded()) return;
                    selectedCategory = PICKER_CATEGORIES[which];
                    selectedSubFilter = 0;
                    selectedPriceOption = 0;
                    setupCategoryChips();
                    applyFilters(true);
                }));
    }

    private boolean isLostFoundCategory() {
        return "Thất Lạc".equalsIgnoreCase(selectedCategory);
    }

    private boolean isRoomCategory() {
        return "Phòng Trọ".equalsIgnoreCase(selectedCategory);
    }

    private boolean isSecondHandCategory() {
        return "Đồ Cũ".equalsIgnoreCase(selectedCategory);
    }

    private void updateFilterAppearance() {
        boolean isRoom = isRoomCategory();
        boolean hidePrice = isLostFoundCategory() || "Tặng 0đ".equalsIgnoreCase(selectedCategory);
        String[] prices = isRoom ? ROOM_PRICE_CHIP_LABELS : DEFAULT_PRICE_CHIP_LABELS;
        binding.btnFilterWishlist.setVisibility(hidePrice ? View.GONE : View.VISIBLE);
        binding.btnQuickFilter.setVisibility(hidePrice ? View.GONE : View.VISIBLE);
        binding.tvLocationFilterLabel.setText(selectedCity);
        binding.tvPriceFilterLabel.setText(prices[Math.min(selectedPriceOption, prices.length - 1)]);
        binding.tvSortLabel.setText(SORT_CHIP_LABELS[Math.min(sortOption, SORT_CHIP_LABELS.length - 1)]);
        binding.tvNearbyRadiusLabel.setText(maxRadiusKm >= 999f ? "Khoảng cách" : "≤ " + (int) maxRadiusKm + " km");
        boolean cityActive = selectedCity != null && !"Toàn Quốc".equalsIgnoreCase(selectedCity.trim());
        boolean priceActive = !hidePrice && selectedPriceOption != 0;
        boolean radiusActive = maxRadiusKm < 999f;
        boolean sortActive = sortOption != 0;
        styleFilter(binding.btnLocationFilter, cityActive);
        styleFilter(binding.btnFilterWishlist, priceActive);
        styleFilter(binding.btnNearbyRadius, radiusActive);
        styleFilter(binding.btnSortWishlist, sortActive);
        boolean hasQuery = binding.etSearchWishlist.length() > 0;
        boolean active = hasActiveFilters();
        styleFilter(binding.btnQuickFilter, cityActive || priceActive || radiusActive || sortActive);
        binding.btnClearFilters.setVisibility(active ? View.VISIBLE : View.GONE);
        binding.btnClearSearch.setVisibility(hasQuery ? View.VISIBLE : View.GONE);
    }

    private void styleFilter(View view, boolean active) {
        view.setSelected(active);
        view.refreshDrawableState();
        int tint = ContextCompat.getColor(
                requireContext(), active ? R.color.loopi_primary : R.color.fb_text_primary);
        ColorStateList tintList = ColorStateList.valueOf(tint);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof TextView) {
                    ((TextView) child).setTextColor(tint);
                } else if (child instanceof ImageView) {
                    ImageViewCompat.setImageTintList((ImageView) child, tintList);
                }
            }
        }
    }

    private void showRadiusPickerDialog() {
        if (!isAdded()) return;
        trackSheet(LoopiBottomSheets.showSingleChoice(
                requireContext(),
                "Lọc theo khoảng cách",
                "Ưu tiên tin đăng gần khu vực của bạn",
                RADIUS_OPTIONS,
                maxRadiusKm >= 999f ? 0 : (int) maxRadiusKm,
                which -> {
                    if (binding == null || !isAdded()) return;
                    maxRadiusKm = RADIUS_VALUES[which];
                    binding.tvNearbyRadiusLabel.setText(RADIUS_SHORT_LABELS[which]);
                    binding.cardNearbyMapPanel.setVisibility(View.GONE);
                    applyFilters(true);
                }));
    }

    private void openPostDetails(PostItem post) {
        Intent intent = new Intent(requireContext(), ProductDetailsActivity.class);
        intent.putExtra("POST_ITEM", post);
        startActivity(intent);
    }

    private void setupCategoryChips() {
        TextView[] chips = new TextView[]{
                binding.chipAll,
                binding.chipSecondHand,
                binding.chipLostFound,
                binding.chipRoom,
                binding.chipGiveaway,
                binding.chipSavedFilter
        };

        for (int i = 0; i < chips.length; i++) {
            final int index = i;
            chips[i].setOnClickListener(v -> {
                if (!CATEGORY_TABS[index].equalsIgnoreCase(selectedCategory)) {
                    selectedSubFilter = 0;
                    selectedPriceOption = 0;
                }
                selectedCategory = CATEGORY_TABS[index];
                if (dynamicCategoryChip != null) dynamicCategoryChip.setVisibility(View.GONE);
                updateChipStyles(chips, CATEGORY_TABS);
                setupSubFilterBar();
                applyFilters(true);
            });
        }

        if (dynamicCategoryChip != null) {
            binding.categoryChipContainer.removeView(dynamicCategoryChip);
            dynamicCategoryChip = null;
        }
        boolean hasFixedChip = false;
        for (String name : CATEGORY_TABS) {
            if (name.equalsIgnoreCase(selectedCategory)) {
                hasFixedChip = true;
                break;
            }
        }
        if (!hasFixedChip) {
            dynamicCategoryChip = new TextView(requireContext());
            dynamicCategoryChip.setText(selectedCategory);
            dynamicCategoryChip.setTextSize(13.5f);
            dynamicCategoryChip.setGravity(Gravity.CENTER);
            dynamicCategoryChip.setBackgroundResource(R.drawable.bg_fb_grid_category_tab);
            dynamicCategoryChip.setPadding(dp(12), dp(8), dp(12), dp(8));
            dynamicCategoryChip.setFocusable(true);
            dynamicCategoryChip.setClickable(true);
            dynamicCategoryChip.setMinWidth(dp(56));
            dynamicCategoryChip.setMinHeight(dp(48));
            applyChipTypeface(dynamicCategoryChip, true);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            binding.categoryChipContainer.addView(dynamicCategoryChip, 1, params);
            dynamicCategoryChip.setOnClickListener(v -> {
                selectedCategory = "Tất cả";
                selectedSubFilter = 0;
                setupCategoryChips();
                applyFilters(true);
            });
        }
        updateChipStyles(chips, CATEGORY_TABS);
        setupSubFilterBar();
    }

    private void setupSubFilterBar() {
        if (binding == null) return;
        binding.layoutExploreSubFilters.removeAllViews();
        String[] subLabels = subFilterLabelsForCategory();
        if (subLabels.length == 0) {
            binding.scrollExploreSubFilters.setVisibility(View.GONE);
            binding.etSearchWishlist.setHint("Tìm đồ cũ, phòng trọ, đồ thất lạc...");
            return;
        }
        if (selectedSubFilter >= subLabels.length) selectedSubFilter = 0;
        binding.scrollExploreSubFilters.setVisibility(View.VISIBLE);
        if (isLostFoundCategory()) {
            binding.etSearchWishlist.setHint("Tìm giấy tờ, vật dụng, khu vực...");
        } else if (isRoomCategory()) {
            binding.etSearchWishlist.setHint("Tìm khu vực, diện tích, tiện ích phòng...");
        } else {
            binding.etSearchWishlist.setHint("Tìm tên món đồ, khu vực...");
        }

        int activeText = ContextCompat.getColor(requireContext(), R.color.loopi_primary);
        int inactiveText = ContextCompat.getColor(requireContext(), R.color.fb_text_primary);

        for (int i = 0; i < subLabels.length; i++) {
            final int index = i;
            TextView pill = new TextView(requireContext());
            boolean active = index == selectedSubFilter;
            pill.setSelected(active);
            pill.setText(subLabels[i]);
            pill.setTextSize(12.5f);
            pill.setGravity(Gravity.CENTER);
            pill.setMinHeight(dp(48));
            pill.setMinWidth(dp(48));
            applyChipTypeface(pill, active);
            pill.setTextColor(active ? activeText : inactiveText);
            // Set inset background BEFORE setPadding so horizontal padding is preserved cleanly.
            pill.setBackgroundResource(R.drawable.bg_fb_grid_subfilter_pill);
            pill.setPadding(dp(14), dp(8), dp(14), dp(8));
            pill.setClickable(true);
            pill.setFocusable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.setMarginStart(dp(8));
            pill.setOnClickListener(v -> {
                if (selectedSubFilter == index) return;
                selectedSubFilter = index;
                setupSubFilterBar();
                applyFilters(true);
            });
            binding.layoutExploreSubFilters.addView(pill, lp);
        }
    }

    private String[] subFilterLabelsForCategory() {
        if (isLostFoundCategory()) return SUB_FILTERS_LOST_FOUND;
        if (isRoomCategory()) return SUB_FILTERS_ROOM;
        if (isSecondHandCategory()) return SUB_FILTERS_SECONDHAND;
        return EMPTY_SUB_FILTERS;
    }

    private void applyChipTypeface(@NonNull TextView view, boolean bold) {
        if (bold && baseFontBold != null) {
            view.setTypeface(baseFontBold);
        } else if (!bold && baseFontNormal != null) {
            view.setTypeface(baseFontNormal);
        } else {
            view.setTypeface(view.getTypeface(), bold ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void updateChipStyles(TextView[] chips, String[] names) {
        binding.tvExploreTitle.setText("Tất cả".equalsIgnoreCase(selectedCategory)
                ? "Khám phá tin đăng" : selectedCategory);
        int unselectedColor = ContextCompat.getColor(requireContext(), R.color.fb_text_secondary);
        int selectedColor = ContextCompat.getColor(requireContext(), R.color.loopi_primary);
        for (int i = 0; i < chips.length; i++) {
            boolean active = names[i].equalsIgnoreCase(selectedCategory);
            chips[i].setSelected(active);
            chips[i].setTextColor(active ? selectedColor : unselectedColor);
            applyChipTypeface(chips[i], active);
        }
        if (dynamicCategoryChip != null) {
            boolean active = dynamicCategoryChip.getText().toString()
                    .equalsIgnoreCase(selectedCategory);
            dynamicCategoryChip.setVisibility(active ? View.VISIBLE : View.GONE);
            dynamicCategoryChip.setSelected(active);
            dynamicCategoryChip.setTextColor(active ? selectedColor : unselectedColor);
        }
    }

    private void applyFilters() {
        applyFilters(false);
    }

    private void applyFilters(boolean scrollToTop) {
        if (binding == null || !isAdded() || adapter == null) return;
        boolean signedIn = new FirebaseAuthGateway(requireContext()).getCurrentUser() != null;
        allPosts = MarketplaceListingRepository.mergeFeedForSession(
                signedIn, MockDataRepository.getMyPosts(), MockDataRepository.getAllPosts(), results.listings);
        String query = ListingText.normalize(binding.etSearchWishlist.getText().toString());

        List<PostItem> filtered = new ArrayList<>();
        for (PostItem p : allPosts) {
            if (UgcModerationStore.isPostHidden(requireContext(), p)) continue;
            if (!matchesCategory(p, selectedCategory)) continue;
            if (!matchesSubFilter(p)) continue;
            if (!matchesCity(p, selectedCity)) continue;
            if (!isLostFoundCategory() && !"Tặng 0đ".equalsIgnoreCase(selectedCategory)
                    && !matchesPrice(p, selectedPriceOption)) continue;
            if (maxRadiusKm < 999f && p.isCloudBacked()) continue;
            if (!p.isCloudBacked() && p.getDistanceKm() > maxRadiusKm) continue;
            if (!query.isEmpty()) {
                boolean matchText = ListingText.normalize(p.getTitle()).contains(query)
                        || ListingText.normalize(p.getDescription()).contains(query)
                        || ListingText.normalize(p.getLocation()).contains(query);
                if (!matchText) continue;
            }
            filtered.add(p);
        }

        if (sortOption == 1 || sortOption == 2) {
            filtered.sort((left, right) -> {
                Long a = ListingText.priceValue(left.getPrice());
                Long b = ListingText.priceValue(right.getPrice());
                if (a == null) return b == null ? 0 : 1;
                if (b == null) return -1;
                return sortOption == 1 ? Long.compare(a, b) : Long.compare(b, a);
            });
        } else if (sortOption == 3) {
            filtered.sort(Comparator.comparingDouble(post -> post.isCloudBacked()
                    ? Float.MAX_VALUE : post.getDistanceKm()));
        }
        updateFilterAppearance();

        adapter.updateList(filtered);
        boolean initialCloudLoading = remoteListingsLoading && !results.loaded
                && binding.etSearchWishlist.length() == 0;
        boolean showSkeleton = initialCloudLoading && filtered.isEmpty();
        SkeletonHelper.setVisible(binding.skeletonExploreGrid.getRoot(), showSkeleton);
        binding.tvItemCount.setText(showSkeleton
                ? getString(R.string.explore_loading_listings)
                : getResources().getQuantityString(R.plurals.explore_matching_listings,
                        filtered.size(), filtered.size()));
        binding.layoutEmptyExplore.setVisibility(
                filtered.isEmpty() && !showSkeleton ? View.VISIBLE : View.GONE);
        binding.rvWishlistGrid.setVisibility(filtered.isEmpty() ? View.GONE : View.VISIBLE);
        if (filtered.isEmpty()) {
            hideExploreFooter();
        } else if (scrollToTop) {
            hideExploreFooter();
            scrollExploreToTop();
        }

        updateMapPins(filtered);
        if (filtered.isEmpty()) {
            maybeFillExploreViewport();
        }
    }

    private void scrollExploreToTop() {
        if (binding == null || binding.rvWishlistGrid.getVisibility() != View.VISIBLE) return;
        binding.rvWishlistGrid.scrollToPosition(0);
    }

    private void updateMapPins(List<PostItem> list) {
        TextView[] pinViews = new TextView[]{
                binding.tvMapPin1,
                binding.tvMapPin2,
                binding.tvMapPin3
        };
        for (int i = 0; i < pinViews.length; i++) {
            if (i < list.size()) {
                PostItem item = list.get(i);
                pinViews[i].setVisibility(View.VISIBLE);
                pinViews[i].setText(String.format(Locale.getDefault(),
                        "Cách %.1f km · %s · %s",
                        item.getDistanceKm(), item.getLocation(), item.getTitle()));
                pinViews[i].setOnClickListener(v -> openPostDetails(item));
            } else {
                pinViews[i].setVisibility(View.GONE);
            }
        }
    }

    private boolean matchesCategory(PostItem item, String cat) {
        if (cat == null || cat.equalsIgnoreCase("Tất cả") || cat.equalsIgnoreCase("Dịch Vụ")) {
            return true;
        }
        if (cat.equalsIgnoreCase("Đã lưu")) {
            return MockDataRepository.isPostSaved(item.getId());
        }
        if (cat.equalsIgnoreCase("Đồ Cũ")) {
            return item.getPostType() == PostItem.PostType.DO_CU
                    || item.getPostType() == PostItem.PostType.TRAO_DOI;
        }
        if (cat.equalsIgnoreCase("Thất Lạc")) {
            return item.getPostType() == PostItem.PostType.THAT_LAC
                    || item.getPostType() == PostItem.PostType.NHAT_DUOC;
        }
        if (cat.equalsIgnoreCase("Phòng Trọ")) {
            return item.getPostType() == PostItem.PostType.NHA_TRO;
        }
        if (cat.equalsIgnoreCase("Tặng 0đ")) {
            return item.getPostType() == PostItem.PostType.TANG_DO;
        }
        if (cat.equalsIgnoreCase("Thời trang")) {
            return matchesProductTokens(item, false, KW_FASHION);
        }
        if (cat.equalsIgnoreCase("Điện tử")) {
            return matchesProductTokens(item, false, KW_ELECTRONICS);
        }
        if (cat.equalsIgnoreCase("Gia dụng")) {
            return matchesProductTokens(item, false, KW_APPLIANCES);
        }
        if (cat.equalsIgnoreCase("Thể thao")) {
            return matchesProductTokens(item, false, KW_SPORTS);
        }
        if (cat.equalsIgnoreCase("Phương tiện")) {
            return matchesProductTokens(item, false, KW_VEHICLES);
        }
        if (cat.equalsIgnoreCase("Sách vở")) {
            return matchesProductTokens(item, true, KW_BOOKS);
        }
        if (cat.equalsIgnoreCase("Đồ khác")) {
            return (item.getPostType() == PostItem.PostType.DO_CU
                    || item.getPostType() == PostItem.PostType.TRAO_DOI)
                    && !matchesProductTokens(item, false, KW_ALL_KNOWN);
        }
        return true;
    }

    private boolean matchesProductTokens(PostItem item, boolean includeGiveaways,
                                         String[] paddedNormalizedKeywords) {
        if (item.getPostType() != PostItem.PostType.DO_CU
                && item.getPostType() != PostItem.PostType.TRAO_DOI
                && !(includeGiveaways && item.getPostType() == PostItem.PostType.TANG_DO)) {
            return false;
        }
        String content = " " + NON_ALNUM_PATTERN.matcher(
                ListingText.normalize(item.getTitle() + " " + item.getDescription()))
                .replaceAll(" ").trim() + " ";
        for (String paddedKeyword : paddedNormalizedKeywords) {
            if (content.contains(paddedKeyword)) return true;
        }
        return false;
    }

    public void focusQuickSearch() {
        if (binding == null || !isAdded()) return;
        binding.etSearchWishlist.requestFocus();
        binding.etSearchWishlist.post(() -> {
            if (binding == null || !isAdded()) return;
            InputMethodManager keyboard = (InputMethodManager) requireContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (keyboard != null) {
                keyboard.showSoftInput(binding.etSearchWishlist, InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private boolean matchesCity(PostItem item, String city) {
        return VietnamLocations.matchesCity(item.getLocation(), city);
    }

    private boolean matchesSubFilter(PostItem item) {
        if (selectedSubFilter == 0) return true;
        if (isLostFoundCategory()) {
            return selectedSubFilter == 1
                    ? item.getPostType() == PostItem.PostType.THAT_LAC
                    : item.getPostType() == PostItem.PostType.NHAT_DUOC;
        }
        if (isRoomCategory()) {
            boolean sharedRoom = "Tìm ở ghép".equalsIgnoreCase(item.getStatusTag());
            return selectedSubFilter == 1 ? !sharedRoom : sharedRoom;
        }
        if (isSecondHandCategory()) {
            String[] labels = subFilterLabelsForCategory();
            if (selectedSubFilter < labels.length) {
                return matchesCategory(item, labels[selectedSubFilter]);
            }
        }
        return true;
    }

    private boolean matchesPrice(PostItem item, int option) {
        if (option == 0) return true;
        Long value = ListingText.priceValue(item.getPrice());
        if (isRoomCategory()) {
            if (value == null) return false;
            if (option == 1) return value < 2_000_000L;
            if (option == 2) return value >= 2_000_000L && value <= 3_500_000L;
            return value > 3_500_000L;
        }
        if (option == 1) return item.getPostType() == PostItem.PostType.TANG_DO
                || (value != null && value == 0L);
        if (value == null) return false;
        return option == 2 ? value < 2000000L : value >= 2000000L;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("category", selectedCategory);
        state.putInt("sub_filter", selectedSubFilter);
        state.putString("city", selectedCity);
        state.putInt("price", selectedPriceOption);
        state.putFloat("radius", maxRadiusKm);
        state.putInt("sort", sortOption);
        if (binding != null) state.putString("query", binding.etSearchWishlist.getText().toString());
    }

    @Override
    public void onResume() {
        super.onResume();
        if (binding == null || adapter == null) return;
        boolean filterChanged = false;
        String pending = MockDataRepository.consumePendingCategoryFilter();
        if (pending != null && !pending.isEmpty()) {
            if (!pending.equalsIgnoreCase(selectedCategory)) {
                selectedSubFilter = 0;
                selectedPriceOption = 0;
                filterChanged = true;
            }
            selectedCategory = pending;
            setupCategoryChips();
        }
        String city = MockDataRepository.getPendingCityFilter();
        if (city != null && !city.isEmpty()) {
            if (!city.equalsIgnoreCase(selectedCity)) {
                filterChanged = true;
            }
            selectedCity = city;
            binding.tvLocationFilterLabel.setText(city);
        }
        if (resumeWithRetainedResults) {
            resumeWithRetainedResults = false;
            applyFilters(filterChanged);
            maybeFillExploreViewport();
        } else {
            refreshRemoteListings();
            applyFilters(filterChanged);
        }
    }

    private void refreshRemoteListings() {
        refreshRemoteListings(false);
    }

    @Override
    public void onPause() {
        super.onPause();
        dismissMarketplaceError();
    }

    private void refreshRemoteListings(boolean forceRefresh) {
        if (binding == null || (remoteListingsLoading && !forceRefresh)) return;
        remoteListingsLoading = true;
        final int requestGen = ++loadGeneration;
        if (!forceRefresh) {
            loadingMoreListings = false;
            hideExploreFooter();
        }

        final List<PostItem> previousPosts = new ArrayList<>(results.listings);
        new MarketplaceListingRepository()
                .loadActiveListingsPage(null, EXPLORE_INITIAL_PAGE_SIZE, forceRefresh)
                .addOnSuccessListener(page -> {
                    if (requestGen != loadGeneration) return;
                    remoteListingsLoading = false;
                    loadingMoreListings = false;
                    if (binding == null || adapter == null || !isAdded()) return;
                    binding.swipeRefreshExplore.setRefreshing(false);
                    hideExploreFooter();
                    dismissMarketplaceError();
                    List<PostItem> nextPosts = MarketplaceListingRepository.filterApprovedForPublicFeed(page.posts);
                    int newCount = MarketplaceListingRepository.countNewlyAddedListings(previousPosts, nextPosts);
                    boolean topChanged = MarketplaceListingRepository.didTopListingChange(previousPosts, nextPosts);
                    results.listings = nextPosts;
                    results.cursor = page.lastCursor;
                    results.hasMore = page.hasMore;
                    results.autoFillBudget = 3;
                    results.loaded = true;
                    applyFilters();
                    if (forceRefresh && (newCount > 0 || topChanged || !binding.rvWishlistGrid.canScrollVertically(-1))) {
                        binding.rvWishlistGrid.post(() -> {
                            if (binding != null && isAdded()) binding.rvWishlistGrid.scrollToPosition(0);
                        });
                    }
                    if (forceRefresh && isResumed() && !isHidden() && !nextPosts.isEmpty()) {
                        String msg = newCount > 0
                                ? getString(R.string.feed_refresh_new_listings, newCount)
                                : getString(R.string.feed_refresh_up_to_date);
                        showExploreSnackbar(msg, Snackbar.LENGTH_SHORT, null, null);
                    }
                    maybeFillExploreViewport();
                })
                .addOnFailureListener(error -> {
                    if (requestGen != loadGeneration) return;
                    remoteListingsLoading = false;
                    Log.w("WishlistFragment", "Could not refresh marketplace listings", error);
                    if (binding != null && isAdded()) {
                        binding.swipeRefreshExplore.setRefreshing(false);
                        applyFilters();
                    }
                    if (!forceRefresh || binding == null || !isAdded() || !isResumed() || isHidden()) return;
                    showExploreSnackbar(
                            "Chưa tải được tin mới. Nội dung đã có vẫn được giữ.",
                            Snackbar.LENGTH_LONG,
                            "Thử lại",
                            view -> refreshRemoteListings(true));
                });
    }

    private void showExploreSnackbar(String message, int duration,
                                     @Nullable String actionLabel,
                                     @Nullable View.OnClickListener actionListener) {
        if (binding == null || !isAdded()) return;
        dismissMarketplaceError();
        marketplaceError = Snackbar.make(binding.getRoot(), message, duration);
        if (actionLabel != null && actionListener != null) {
            marketplaceError.setAction(actionLabel, actionListener);
        }
        View navigation = requireActivity().findViewById(R.id.bottomBarContainer);
        if (navigation != null && navigation.getVisibility() == View.VISIBLE) {
            marketplaceError.setAnchorView(navigation);
        }
        marketplaceError.show();
    }

    private void loadNextExplorePage() {
        if (binding == null || !isAdded()
                || remoteListingsLoading || loadingMoreListings || !results.hasMore || results.cursor == null) {
            return;
        }
        final int requestGen = loadGeneration;
        loadingMoreListings = true;
        showExploreLoadingFooter();

        new MarketplaceListingRepository()
                .loadActiveListingsPage(results.cursor, MarketplaceListingRepository.STREAM_PAGE_SIZE)
                .addOnSuccessListener(page -> {
                    if (requestGen != loadGeneration) return;
                    loadingMoreListings = false;
                    if (binding == null || adapter == null || !isAdded()) return;
                    hideExploreFooter();
                    List<PostItem> nextApproved = MarketplaceListingRepository.filterApprovedForPublicFeed(page.posts);
                    results.listings = MarketplaceListingRepository.mergePagePosts(results.listings, nextApproved);
                    results.cursor = page.lastCursor;
                    results.hasMore = page.hasMore;
                    applyFilters();
                    maybeFillExploreViewport();
                })
                .addOnFailureListener(error -> {
                    if (requestGen != loadGeneration) return;
                    loadingMoreListings = false;
                    hideExploreFooter();
                });
    }

    private void showExploreLoadingFooter() {
        if (binding == null) return;
        binding.footerLoadMore.progressLoadMore.setVisibility(View.VISIBLE);
        binding.footerLoadMore.tvLoadMoreLabel.setText("Đang tải thêm tin đăng…");
        binding.footerLoadMore.tvLoadMoreLabel.setVisibility(View.VISIBLE);
        binding.footerLoadMore.tvEndOfFeedLabel.setVisibility(View.GONE);
        binding.footerLoadMore.getRoot().setVisibility(View.VISIBLE);
    }

    private void showExploreEndOfFeedFooter() {
        if (binding == null) return;
        binding.footerLoadMore.progressLoadMore.setVisibility(View.GONE);
        binding.footerLoadMore.tvLoadMoreLabel.setVisibility(View.GONE);
        binding.footerLoadMore.tvEndOfFeedLabel.setText("Đã xem hết bài viết");
        binding.footerLoadMore.tvEndOfFeedLabel.setVisibility(View.VISIBLE);
        binding.footerLoadMore.getRoot().setVisibility(View.VISIBLE);
    }

    private void hideExploreFooter() {
        if (binding == null) return;
        binding.footerLoadMore.getRoot().setVisibility(View.GONE);
    }

    private void maybeFillExploreViewport() {
        if (binding == null || !isAdded() || !results.hasMore
                || remoteListingsLoading || loadingMoreListings || results.autoFillBudget <= 0) {
            return;
        }
        PaginationScrollListener.requestNextIfUnderfilled(binding.rvWishlistGrid,
                new PaginationScrollListener.Callback() {
                    @Override
                    public boolean canLoadMore() {
                        return binding != null && isAdded()
                                && results.hasMore && !remoteListingsLoading && !loadingMoreListings
                                && results.autoFillBudget > 0;
                    }

                    @Override
                    public void onLoadMore() {
                        results.autoFillBudget--;
                        loadNextExplorePage();
                    }
                });
    }

    private void dismissMarketplaceError() {
        if (marketplaceError == null) return;
        marketplaceError.dismiss();
        marketplaceError = null;
    }

    @Override
    public void onDestroyView() {
        loadGeneration++;
        remoteListingsLoading = false;
        loadingMoreListings = false;
        dismissMarketplaceError();
        dismissActiveSheet();
        if (binding != null) {
            SkeletonHelper.stop(binding.skeletonExploreGrid.getRoot());
            binding.rvWishlistGrid.clearOnScrollListeners();
            binding.rvWishlistGrid.setAdapter(null);
        }
        adapter = null;
        dynamicCategoryChip = null;
        baseFontNormal = null;
        baseFontBold = null;
        super.onDestroyView();
        binding = null;
    }
}
