package com.campus.share.ui.notification;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.campus.share.MainActivity;
import com.campus.share.R;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.NotificationCenterStore;
import com.campus.share.data.NotificationSyncRepository;
import com.campus.share.databinding.FragmentNotificationCenterBinding;
import com.campus.share.model.NotificationEntry;
import com.campus.share.model.PostItem;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.common.LoopiBottomSheets;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.ui.common.SkeletonHelper;
import com.campus.share.ui.groups.GroupDetailActivity;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Notification center content hosted inside MainActivity or NotificationCenterActivity.
 */
public class NotificationCenterFragment extends Fragment {

    private static final String ARG_EMBEDDED = "arg_embedded";
    private static final String STATE_UNREAD_ONLY = "unread_only";
    private static final String STATE_EXPANDED_EARLIER = "expanded_earlier";
    private static final int INITIAL_VISIBLE_LIMIT = 8;

    private FragmentNotificationCenterBinding binding;
    private NotificationEntryAdapter adapter;
    private Typeface chipTypefaceNormal;
    private Typeface chipTypefaceBold;
    private BottomSheetDialog activeSheet;
    private boolean unreadOnly;
    private boolean expandedEarlier;
    private boolean embedded;
    private boolean syncingCloud;
    private String searchQuery = "";

    public static NotificationCenterFragment newInstance(boolean embedded) {
        NotificationCenterFragment fragment = new NotificationCenterFragment();
        Bundle args = new Bundle();
        args.putBoolean(ARG_EMBEDDED, embedded);
        fragment.setArguments(args);
        return fragment;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentNotificationCenterBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ViewCompat.setAccessibilityHeading(binding.tvNotificationsTitle, true);
        Context context = requireContext();
        MockDataRepository.init(context);
        Typeface baseChipTypeface = ResourcesCompat.getFont(context, R.font.be_vietnam_pro);
        if (baseChipTypeface != null) {
            chipTypefaceNormal = Typeface.create(baseChipTypeface, Typeface.NORMAL);
            chipTypefaceBold = Typeface.create(baseChipTypeface, Typeface.BOLD);
        }
        embedded = getArguments() != null && getArguments().getBoolean(ARG_EMBEDDED, false);
        if (savedInstanceState != null) {
            unreadOnly = savedInstanceState.getBoolean(STATE_UNREAD_ONLY, false);
            expandedEarlier = savedInstanceState.getBoolean(STATE_EXPANDED_EARLIER, false);
        }

        if (embedded) {
            binding.btnBackNotifications.setVisibility(View.GONE);
            binding.btnMenuNotifications.setVisibility(View.VISIBLE);
            binding.layoutNotificationFilterRow.setVisibility(View.GONE);
            binding.dividerNotificationHeader.setVisibility(View.GONE);
        } else {
            binding.btnBackNotifications.setVisibility(View.VISIBLE);
            binding.btnMenuNotifications.setVisibility(View.GONE);
            binding.layoutNotificationFilterRow.setVisibility(View.VISIBLE);
            binding.dividerNotificationHeader.setVisibility(View.VISIBLE);
            binding.btnBackNotifications.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                requireActivity().finish();
            });
        }

        binding.btnMenuNotifications.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            showHeaderMenuOptions();
        });

        setupSearchControls();

        binding.rvNotifications.setLayoutManager(new LinearLayoutManager(context));
        adapter = new NotificationEntryAdapter(new ArrayList<>(),
                new NotificationEntryAdapter.OnEntryClickListener() {
                    @Override
                    public void onClick(NotificationEntry entry) {
                        openNotification(entry);
                    }

                    @Override
                    public void onMoreClick(NotificationEntry entry) {
                        showNotificationActions(entry);
                    }

                    @Override
                    public void onSeeEarlierClick() {
                        expandedEarlier = true;
                        if (unreadOnly) {
                            unreadOnly = false;
                        }
                        refreshList();
                        syncCloudNotifications();
                    }
                });
        binding.rvNotifications.setAdapter(adapter);

        binding.btnMarkAllRead.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            NotificationCenterStore.markAllRead(requireContext());
            refreshList();
        });
        binding.btnClearReadNotifications.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            int cleared = NotificationCenterStore.clearRead(requireContext());
            if (cleared > 0) {
                Toast.makeText(requireContext(),
                        "Đã xóa " + cleared + " thông báo đã đọc.", Toast.LENGTH_SHORT).show();
            }
            refreshList();
        });
        binding.chipAllNotifications.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            unreadOnly = false;
            refreshList();
            scrollNotificationsToTop();
        });
        binding.chipUnreadNotifications.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            unreadOnly = true;
            refreshList();
            scrollNotificationsToTop();
        });
        binding.btnShowAllNotifications.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            unreadOnly = false;
            refreshList();
            scrollNotificationsToTop();
        });
        binding.btnExploreFromNotifications.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (!LoopiDialogs.isSignedIn(requireContext())) {
                startActivity(new Intent(requireContext(), LoginActivity.class));
            } else if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).selectTab(1);
            } else {
                Intent intent = new Intent(requireContext(), MainActivity.class);
                intent.putExtra("OPEN_TAB", 1);
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
                requireActivity().finish();
            }
        });
        binding.swipeRefreshNotifications.setColorSchemeResources(R.color.loopi_primary);
        binding.swipeRefreshNotifications.setOnChildScrollUpCallback((parent, child) ->
                binding != null && binding.rvNotifications.getVisibility() == View.VISIBLE
                        && binding.rvNotifications.canScrollVertically(-1));
        binding.swipeRefreshNotifications.setOnRefreshListener(this::syncCloudNotifications);

        refreshList();
        syncCloudNotifications();
    }

    private void setupSearchControls() {
        binding.btnToggleNotificationSearch.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (binding.layoutNotificationSearchBar.getVisibility() == View.VISIBLE) {
                closeSearchBar();
            } else {
                binding.layoutNotificationSearchBar.setVisibility(View.VISIBLE);
                binding.etSearchNotifications.requestFocus();
                InputMethodManager imm = (InputMethodManager) requireContext()
                        .getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(binding.etSearchNotifications, InputMethodManager.SHOW_IMPLICIT);
                }
            }
        });

        binding.btnCloseNotificationSearch.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            closeSearchBar();
        });

        binding.btnClearNotificationSearch.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            binding.etSearchNotifications.setText("");
        });

        binding.etSearchNotifications.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (binding == null) return;
                String next = s == null ? "" : s.toString().trim();
                binding.btnClearNotificationSearch.setVisibility(next.isEmpty() ? View.GONE : View.VISIBLE);
                if (!next.equals(searchQuery)) {
                    searchQuery = next;
                    refreshList();
                }
            }
        });

        binding.etSearchNotifications.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideSoftKeyboard();
                return true;
            }
            return false;
        });
    }

    private void closeSearchBar() {
        if (binding == null) return;
        binding.etSearchNotifications.setText("");
        searchQuery = "";
        binding.layoutNotificationSearchBar.setVisibility(View.GONE);
        hideSoftKeyboard();
        refreshList();
    }

    private void hideSoftKeyboard() {
        if (binding == null || !isAdded()) return;
        InputMethodManager imm = (InputMethodManager) requireContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(binding.etSearchNotifications.getWindowToken(), 0);
        }
    }

    private void showHeaderMenuOptions() {
        if (!isAdded()) return;
        Context context = requireContext();
        if (!LoopiDialogs.isSignedIn(context)) {
            startActivity(new Intent(context, LoginActivity.class));
            return;
        }
        List<NotificationEntry> all = NotificationCenterStore.getAll(context);
        int unreadCount = 0;
        int readCount = 0;
        for (NotificationEntry item : all) {
            if (item.isRead()) readCount++;
            else unreadCount++;
        }

        List<LoopiBottomSheets.ActionItem> items = new ArrayList<>();
        if (unreadCount > 0) {
            items.add(LoopiBottomSheets.ActionItem.standard(
                    "Đánh dấu tất cả là đã đọc",
                    "Đánh dấu " + unreadCount + " thông báo chưa đọc",
                    R.drawable.ic_form_check,
                    () -> {
                        NotificationCenterStore.markAllRead(context);
                        refreshList();
                    }));
        }
        items.add(LoopiBottomSheets.ActionItem.standard(
                unreadOnly ? "Hiện tất cả thông báo" : "Chỉ hiện thông báo chưa đọc",
                unreadOnly ? "Quay lại danh sách đầy đủ" : "Lọc nhanh các thông báo mới",
                R.drawable.cs_ic_bell,
                () -> {
                    unreadOnly = !unreadOnly;
                    refreshList();
                    scrollNotificationsToTop();
                }));
        items.add(LoopiBottomSheets.ActionItem.standard(
                "Làm mới thông báo",
                "Đồng bộ tin nhắn, bình luận và hoạt động nhóm mới nhất",
                R.drawable.cs_ic_search,
                this::syncCloudNotifications));
        if (readCount > 0) {
            items.add(LoopiBottomSheets.ActionItem.danger(
                    "Xóa thông báo đã đọc",
                    "Dọn dẹp " + readCount + " thông báo đã xem",
                    R.drawable.ic_form_delete,
                    () -> {
                        int cleared = NotificationCenterStore.clearRead(context);
                        if (cleared > 0) {
                            Toast.makeText(context,
                                    "Đã xóa " + cleared + " thông báo đã đọc.", Toast.LENGTH_SHORT).show();
                        }
                        refreshList();
                    }));
        }

        dismissActiveSheet();
        BottomSheetDialog dialog = LoopiBottomSheets.showActions(
                context, "Thông báo", "Quản lý danh sách thông báo của bạn", items, null);
        dialog.setOnDismissListener(d -> {
            if (activeSheet == dialog) activeSheet = null;
        });
        activeSheet = dialog;
    }

    private void syncCloudNotifications() {
        if (!isAdded() || syncingCloud) return;
        syncingCloud = true;
        refreshList();
        new NotificationSyncRepository().syncForCurrentUser(requireContext())
                .addOnCompleteListener(task -> {
                    syncingCloud = false;
                    if (binding != null && isAdded()) {
                        binding.swipeRefreshNotifications.setRefreshing(false);
                        refreshList();
                    }
                });
    }

    private void updateFilterChipStyles(@NonNull Context context) {
        if (binding == null) return;
        applyChipStyle(context, binding.chipAllNotifications, !unreadOnly);
        applyChipStyle(context, binding.chipUnreadNotifications, unreadOnly);
    }

    private void applyChipStyle(@NonNull Context context, @NonNull TextView chip, boolean active) {
        chip.setSelected(active);
        chip.setTextColor(ContextCompat.getColor(context,
                active ? R.color.loopi_primary : R.color.fb_text_primary));
        if (chipTypefaceBold != null) {
            chip.setTypeface(active ? chipTypefaceBold
                    : (chipTypefaceNormal != null ? chipTypefaceNormal : chipTypefaceBold));
        } else {
            chip.setTypeface(chip.getTypeface(), active ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private boolean matchesSearch(@NonNull NotificationEntry entry, @NonNull String queryLower) {
        if (queryLower.isEmpty()) return true;
        return entry.getTitle().toLowerCase(Locale.ROOT).contains(queryLower)
                || entry.getBody().toLowerCase(Locale.ROOT).contains(queryLower)
                || entry.getTargetLabel().toLowerCase(Locale.ROOT).contains(queryLower);
    }

    private void refreshList() {
        if (binding == null || !isAdded() || adapter == null) return;
        Context context = requireContext();
        updateFilterChipStyles(context);
        if (!LoopiDialogs.isSignedIn(context)) {
            adapter.setShowSeeEarlierFooter(false);
            adapter.replaceEntries(Collections.emptyList());
            SkeletonHelper.setVisible(binding.skeletonNotifications.getRoot(), false);
            binding.rvNotifications.setVisibility(View.GONE);
            binding.layoutNotificationsEmpty.setVisibility(View.VISIBLE);
            binding.btnMarkAllRead.setVisibility(View.GONE);
            binding.btnClearReadNotifications.setVisibility(View.GONE);
            binding.btnShowAllNotifications.setVisibility(View.GONE);
            binding.chipUnreadNotifications.setText("Chưa đọc");
            binding.tvNotificationEmptyTitle.setText("Đăng nhập để xem thông báo");
            binding.tvNotificationEmptyBody.setText("Theo dõi tin nhắn mới, bình luận, lượt thích và cập nhật bài đăng của bạn.");
            binding.btnExploreFromNotifications.setText("Đăng nhập ngay");
            binding.btnExploreFromNotifications.setVisibility(View.VISIBLE);
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).refreshBellBadge();
            }
            return;
        }

        List<NotificationEntry> allEntries = NotificationCenterStore.getAll(context);
        List<NotificationEntry> filtered = new ArrayList<>();
        String queryLower = searchQuery.toLowerCase(Locale.ROOT);
        int unreadCount = 0;
        int readCount = 0;
        for (NotificationEntry entry : allEntries) {
            if (entry.isRead()) readCount++;
            else unreadCount++;
            if ((!unreadOnly || !entry.isRead()) && matchesSearch(entry, queryLower)) {
                filtered.add(entry);
            }
        }

        boolean searching = !queryLower.isEmpty();
        boolean showSeeEarlier = !expandedEarlier && !searching && !filtered.isEmpty();
        List<NotificationEntry> displayed = (!expandedEarlier && !searching
                && filtered.size() > INITIAL_VISIBLE_LIMIT)
                ? new ArrayList<>(filtered.subList(0, INITIAL_VISIBLE_LIMIT))
                : filtered;

        adapter.setShowSeeEarlierFooter(showSeeEarlier);
        adapter.replaceEntries(displayed);

        boolean hasEntries = !displayed.isEmpty();
        boolean showSkeleton = allEntries.isEmpty() && syncingCloud;
        SkeletonHelper.setVisible(binding.skeletonNotifications.getRoot(), showSkeleton);
        binding.rvNotifications.setVisibility(hasEntries ? View.VISIBLE : View.GONE);
        binding.layoutNotificationsEmpty.setVisibility(!hasEntries && !showSkeleton ? View.VISIBLE : View.GONE);

        binding.btnMarkAllRead.setVisibility(unreadCount > 0 ? View.VISIBLE : View.GONE);
        binding.btnClearReadNotifications.setVisibility(readCount > 0 && unreadCount == 0 ? View.VISIBLE : View.GONE);
        binding.chipUnreadNotifications.setText(unreadCount > 0
                ? "Chưa đọc (" + unreadCount + ")" : "Chưa đọc");

        if (searching && !hasEntries) {
            binding.tvNotificationEmptyTitle.setText("Không tìm thấy thông báo");
            binding.tvNotificationEmptyBody.setText("Không có thông báo nào khớp với từ khóa \"" + searchQuery + "\".");
            binding.btnShowAllNotifications.setVisibility(View.GONE);
            binding.btnExploreFromNotifications.setVisibility(View.GONE);
        } else {
            binding.tvNotificationEmptyTitle.setText(unreadOnly ? "Bạn đã xem hết rồi!" : "Chưa có thông báo");
            binding.tvNotificationEmptyBody.setText(unreadOnly
                    ? "Không còn thông báo chưa đọc. Bạn có thể xem lại ở mục Tất cả."
                    : "Tin nhắn mới, bình luận, lượt thích và duyệt bài nhóm sẽ tự động cập nhật tại đây.");
            binding.btnShowAllNotifications.setVisibility(unreadOnly && !allEntries.isEmpty() ? View.VISIBLE : View.GONE);
            binding.btnExploreFromNotifications.setText("Khám phá ngay");
            binding.btnExploreFromNotifications.setVisibility(allEntries.isEmpty() ? View.VISIBLE : View.GONE);
        }

        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).refreshBellBadge();
        }
    }

    private void scrollNotificationsToTop() {
        if (binding == null) return;
        binding.rvNotifications.post(() -> {
            if (binding != null && isAdded() && binding.rvNotifications.getVisibility() == View.VISIBLE) {
                binding.rvNotifications.scrollToPosition(0);
            }
        });
    }

    private void showNotificationActions(@NonNull NotificationEntry entry) {
        if (!isAdded()) return;
        Context context = requireContext();
        List<LoopiBottomSheets.ActionItem> items = new ArrayList<>();
        boolean hasTarget = !entry.getTargetId().isEmpty();
        if (hasTarget) {
            items.add(LoopiBottomSheets.ActionItem.nav(
                    "Mở chi tiết",
                    "Đi tới nội dung liên quan đến thông báo này",
                    R.drawable.cs_ic_search,
                    () -> openNotification(entry)));
        }
        items.add(LoopiBottomSheets.ActionItem.standard(
                entry.isRead() ? "Đánh dấu chưa đọc" : "Đánh dấu đã đọc",
                null,
                R.drawable.ic_form_check,
                () -> {
                    NotificationCenterStore.toggleRead(context, entry.getId());
                    refreshList();
                }));
        items.add(LoopiBottomSheets.ActionItem.danger(
                "Xóa thông báo này",
                "Gỡ thông báo khỏi danh sách của bạn",
                R.drawable.ic_form_delete,
                () -> {
                    NotificationCenterStore.deleteEntry(context, entry.getId());
                    refreshList();
                }));
        dismissActiveSheet();
        BottomSheetDialog dialog = LoopiBottomSheets.showActions(
                context, entry.getTitle(), "Tùy chọn thông báo", items, null);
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

    @Override
    public void onResume() {
        super.onResume();
        refreshList();
        syncCloudNotifications();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean(STATE_UNREAD_ONLY, unreadOnly);
        outState.putBoolean(STATE_EXPANDED_EARLIER, expandedEarlier);
        super.onSaveInstanceState(outState);
    }

    private void openNotification(NotificationEntry entry) {
        if (!isAdded()) return;
        Context context = requireContext();
        NotificationCenterStore.markRead(context, entry.getId());
        refreshList();

        String type = entry.getTargetType();
        String targetId = entry.getTargetId();
        if (NotificationEntry.TYPE_CHAT.equals(type) && !targetId.isEmpty()) {
            Intent chatIntent = new Intent(context, ChatDetailActivity.class);
            chatIntent.putExtra(ChatDetailActivity.EXTRA_ROOM_ID, targetId);
            startActivity(chatIntent);
            return;
        }
        if ((NotificationEntry.TYPE_GROUP.equals(type) || NotificationEntry.TYPE_GROUP_MOD.equals(type))
                && !targetId.isEmpty()) {
            Intent groupIntent = new Intent(context, GroupDetailActivity.class);
            groupIntent.putExtra(GroupDetailActivity.EXTRA_GROUP_ID, targetId);
            groupIntent.putExtra(GroupDetailActivity.EXTRA_GROUP_NAME, entry.getTargetLabel());
            startActivity(groupIntent);
            return;
        }

        if (targetId.isEmpty()) return;
        boolean focusComments = entry.getTitle().toLowerCase(Locale.ROOT).contains("bình luận");
        PostItem post = MockDataRepository.findPostById(targetId);
        if (post != null) {
            Intent intent = new Intent(context, ProductDetailsActivity.class);
            intent.putExtra("POST_ITEM", post);
            if (focusComments) intent.putExtra(ProductDetailsActivity.EXTRA_FOCUS_COMMENTS, true);
            startActivity(intent);
            return;
        }
        new MarketplaceListingRepository().loadByIds(Collections.singletonList(targetId))
                .addOnSuccessListener(requireActivity(), remotePosts -> {
                    if (!isAdded()) return;
                    if (!remotePosts.isEmpty()) {
                        Intent intent = new Intent(requireContext(), ProductDetailsActivity.class);
                        intent.putExtra("POST_ITEM", remotePosts.get(0));
                        if (focusComments) intent.putExtra(ProductDetailsActivity.EXTRA_FOCUS_COMMENTS, true);
                        startActivity(intent);
                    } else {
                        Toast.makeText(requireContext(),
                                "Bài đăng không còn tồn tại hoặc đã bị gỡ.",
                                Toast.LENGTH_SHORT).show();
                    }
                });
    }

    @Override
    public void onDestroyView() {
        syncingCloud = false;
        dismissActiveSheet();
        if (binding != null) {
            SkeletonHelper.stop(binding.skeletonNotifications.getRoot());
            binding.rvNotifications.setAdapter(null);
        }
        adapter = null;
        binding = null;
        super.onDestroyView();
    }
}
