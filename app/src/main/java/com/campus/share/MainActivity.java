package com.campus.share;

import android.content.Intent;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.AdminModerationRepository;
import com.campus.share.data.ChatRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.NotificationCenterStore;
import com.campus.share.data.NotificationSyncRepository;
import com.campus.share.databinding.ActivityMainBinding;
import com.campus.share.model.ChatRoom;
import com.campus.share.ui.auth.AccountStatusActivity;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.chat.ChatInboxFragment;
import com.campus.share.ui.chat.ChatUiState;
import com.campus.share.ui.common.LoopiBottomSheets;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.ui.groups.GroupsFragment;
import com.campus.share.ui.home.HomeFragment;
import com.campus.share.ui.notification.NotificationCenterFragment;
import com.campus.share.ui.post.CreatePostActivity;
import com.campus.share.ui.search.SavedPostsActivity;
import com.campus.share.ui.search.SavedPostsFragment;
import com.campus.share.ui.setting.SettingFragment;
import com.campus.share.ui.wishlist.WishlistFragment;
import com.campus.share.utils.VietnamLocations;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding binding;
    private FirebaseAuthGateway authGateway;
    private int currentTab = -1;
    private ChatRepository chatRepository;
    private ListenerRegistration chatRoomsRegistration;
    private FirebaseAuth.AuthStateListener chatSessionListener;
    private String listeningUid;
    private BottomSheetDialog activeQuickMenu;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MockDataRepository.init(this);
        authGateway = new FirebaseAuthGateway(this);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.demoNotice.setVisibility(View.GONE);
        binding.demoNotice.setOnClickListener(v -> startActivity(new Intent(this,
                authGateway.getCurrentUser() == null
                        ? LoginActivity.class : AccountStatusActivity.class)));
        binding.bottomBarContainer.setVisibility(View.GONE);
        binding.tabPostContainer.setContentDescription("Đăng tin mới");

        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.topShellContainer.setPadding(0, insets.top, 0, 0);
            binding.fragmentContainer.setPadding(0, 0, 0, insets.bottom);
            return windowInsets;
        });

        // Row 1 actions (☰ [Icon] Loopi | [+] 🔍 💬)
        binding.btnTopMenu.setOnClickListener(v -> showQuickMenuDialog());
        binding.ivBrandMark.setOnClickListener(v -> selectTab(0));
        binding.tvBrandWordmark.setOnClickListener(v -> selectTab(0));
        binding.tabPostContainer.setOnClickListener(v -> openCreatePost());
        binding.btnTopSearch.setOnClickListener(v -> {
            selectTab(1);
            binding.fragmentContainer.post(() -> {
                if (isFinishing() || isDestroyed() || binding == null) return;
                Fragment f = getSupportFragmentManager().findFragmentByTag("tab_1");
                if (f instanceof WishlistFragment) {
                    ((WishlistFragment) f).focusQuickSearch();
                }
            });
        });
        binding.tabSearch.setOnClickListener(v -> selectTab(3));

        // Row 2 5-icon Facebook Top Strip (🏠 🏪 👥 🔔 👤)
        binding.tabHome.setOnClickListener(v -> selectTab(0));
        binding.tabWishlist.setOnClickListener(v -> selectTab(1));
        binding.tabGroupsTop.setOnClickListener(v -> selectTab(6));
        View.OnClickListener openNotifications = v -> selectTab(7);
        binding.tabNotificationsTop.setOnClickListener(openNotifications);
        binding.btnMenu.setOnClickListener(openNotifications);
        binding.tabSetting.setOnClickListener(v -> selectTab(4));

        int initialTab = savedInstanceState != null
                ? savedInstanceState.getInt("active_tab", 0) : getIntent().getIntExtra("OPEN_TAB", 0);
        selectTab(initialTab);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (currentTab != 0) {
                    selectTab(0);
                    return;
                }
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
            }
        });
    }

    private void showQuickMenuDialog() {
        String currentCity = MockDataRepository.getPendingCityFilter();
        if (currentCity == null || currentCity.isEmpty()) currentCity = "Toàn Quốc";
        final String cityLabel = currentCity;
        List<LoopiBottomSheets.ActionItem> items = new ArrayList<>();
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Khu vực bảng tin: " + cityLabel,
                "Đổi tỉnh / thành phố lọc bản tin",
                R.drawable.ic_location_pin,
                this::showLocationFilterDialog));
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Khám phá Hội nhóm cộng đồng",
                "Tham gia nhóm trao đổi đồ cũ, phòng trọ",
                R.drawable.cs_ic_groups,
                () -> selectTab(6)));
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Bài viết đã lưu",
                "Xem lại các tin bạn đã đánh dấu yêu thích",
                R.drawable.cs_ic_heart,
                () -> startActivity(new Intent(this, SavedPostsActivity.class))));
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Đăng bài mới",
                "Thanh lý đồ cũ, phòng trọ hoặc báo tin thất lạc",
                R.drawable.cs_ic_plus_box,
                this::openCreatePost));
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Trang cá nhân & Cài đặt",
                "Quản lý hồ sơ, tin đăng và bảo mật",
                R.drawable.cs_ic_user,
                () -> selectTab(4)));
        dismissQuickMenu();
        BottomSheetDialog dialog = LoopiBottomSheets.showActions(
                this, "Menu Loopi", "Lối tắt nhanh trong cộng đồng", items, null);
        dialog.setOnDismissListener(d -> {
            if (activeQuickMenu == dialog) activeQuickMenu = null;
        });
        activeQuickMenu = dialog;
    }

    private void dismissQuickMenu() {
        if (activeQuickMenu != null) {
            if (activeQuickMenu.isShowing()) {
                activeQuickMenu.dismiss();
            }
            activeQuickMenu = null;
        }
    }

    private void showLocationFilterDialog() {
        String current = MockDataRepository.getPendingCityFilter();
        VietnamLocations.showSearchableLocationDialog(
                this,
                "Chọn khu vực bảng tin",
                true,
                current,
                chosen -> {
                    if (isFinishing() || isDestroyed()) return;
                    MockDataRepository.setPendingCityFilter(chosen);
                    Fragment home = getSupportFragmentManager().findFragmentByTag("tab_0");
                    if (home instanceof HomeFragment) {
                        ((HomeFragment) home).onCityFilterUpdated();
                    }
                    Fragment explore = getSupportFragmentManager().findFragmentByTag("tab_1");
                    if (explore instanceof WishlistFragment) {
                        ((WishlistFragment) explore).onCityFilterUpdated();
                    }
                    Toast.makeText(this, "Khu vực: " + chosen, Toast.LENGTH_SHORT).show();
                });
    }

    public void openCreatePost() {
        if (!LoopiDialogs.requireSignIn(this,
                "Đăng nhập để đăng bài",
                "Vui lòng đăng nhập tài khoản Loopi để đăng bán đồ cũ, tìm đồ thất lạc hoặc tìm phòng trọ.")) {
            return;
        }
        startActivity(new Intent(this, CreatePostActivity.class));
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.hasExtra("OPEN_TAB")) {
            selectTab(intent.getIntExtra("OPEN_TAB", 0));
        }
    }

    public void selectTab(int index) {
        if (index == 2) {
            openCreatePost();
            return;
        }
        if (currentTab == index) {
            scrollActiveTabToTop(index);
            return;
        }
        currentTab = index;

        Fragment fragment;
        switch (index) {
            case 1:
                fragment = new WishlistFragment();
                break;
            case 3:
                fragment = new ChatInboxFragment();
                break;
            case 4:
                fragment = new SettingFragment();
                break;
            case 5:
                fragment = SavedPostsFragment.newInstance(true);
                break;
            case 6:
                fragment = GroupsFragment.newInstance(true);
                break;
            case 7:
                fragment = NotificationCenterFragment.newInstance(true);
                break;
            case 0:
            default:
                fragment = new HomeFragment();
                break;
        }

        String tag = "tab_" + index;
        FragmentManager manager = getSupportFragmentManager();
        Fragment existing = manager.findFragmentByTag(tag);
        if (existing != null) fragment = existing;
        FragmentTransaction transaction = manager.beginTransaction();
        for (Fragment other : manager.getFragments()) {
            if (other != fragment && other.isAdded()) {
                transaction.hide(other);
                transaction.setMaxLifecycle(other, Lifecycle.State.STARTED);
            }
        }
        if (fragment.isAdded()) transaction.show(fragment);
        else transaction.add(R.id.fragmentContainer, fragment, tag);
        transaction.setMaxLifecycle(fragment, Lifecycle.State.RESUMED);
        transaction.setPrimaryNavigationFragment(fragment);
        transaction.commit();

        updateTopBarStyles(index);
    }

    private void scrollActiveTabToTop(int tabIndex) {
        Fragment active = getSupportFragmentManager().findFragmentByTag("tab_" + tabIndex);
        if (active == null || !active.isAdded()) return;
        View root = active.getView();
        if (root == null) return;

        boolean scrolled = false;
        AppBarLayout appBar = findFirstVisibleView(root, AppBarLayout.class);
        if (appBar != null && appBar.getTop() < 0) {
            appBar.setExpanded(true, true);
            scrolled = true;
        }

        RecyclerView recyclerView = findPrimaryVerticalRecyclerView(root);
        if (recyclerView != null && recyclerView.getAdapter() != null
                && recyclerView.getAdapter().getItemCount() > 0) {
            RecyclerView.LayoutManager lm = recyclerView.getLayoutManager();
            int firstVisible = 0;
            if (lm instanceof LinearLayoutManager) {
                firstVisible = ((LinearLayoutManager) lm).findFirstVisibleItemPosition();
            }
            if (firstVisible > 0 || recyclerView.canScrollVertically(-1)) {
                if (firstVisible > 15) {
                    recyclerView.scrollToPosition(12);
                }
                recyclerView.smoothScrollToPosition(0);
                scrolled = true;
            }
        } else {
            NestedScrollView nestedScroll = findFirstVisibleView(root, NestedScrollView.class);
            if (nestedScroll != null && nestedScroll.getScrollY() > 0) {
                nestedScroll.smoothScrollTo(0, 0);
                scrolled = true;
            }
        }

        if (scrolled) {
            View tabView = tabViewForIndex(tabIndex);
            if (tabView != null) {
                tabView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
        }
    }

    @Nullable
    private RecyclerView findPrimaryVerticalRecyclerView(@NonNull View view) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof RecyclerView) {
            RecyclerView rv = (RecyclerView) view;
            RecyclerView.LayoutManager lm = rv.getLayoutManager();
            if (lm == null || lm.canScrollVertically()) {
                return rv;
            }
            return null;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                RecyclerView found = findPrimaryVerticalRecyclerView(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    @Nullable
    private <T extends View> T findFirstVisibleView(@NonNull View view, @NonNull Class<T> type) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (type.isInstance(view)) return type.cast(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                T found = findFirstVisibleView(group.getChildAt(i), type);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Nullable
    private View tabViewForIndex(int tabIndex) {
        if (binding == null) return null;
        switch (tabIndex) {
            case 0: return binding.tabHome;
            case 1: return binding.tabWishlist;
            case 3: return binding.tabSearch;
            case 4: return binding.tabSetting;
            case 6: return binding.tabGroupsTop;
            case 7: return binding.tabNotificationsTop;
            default: return null;
        }
    }

    private void updateTopBarStyles(int activeIndex) {
        int activeColor = ContextCompat.getColor(this, R.color.loopi_primary);
        int inactiveColor = ContextCompat.getColor(this, R.color.fb_text_secondary);
        int darkIcon = ContextCompat.getColor(this, R.color.fb_text_primary);

        // Collapse Row 1 (☰ loopi) on secondary tabs so secondary tab toolbars never double-stack
        binding.topBrandRow.setVisibility(activeIndex == 0 ? View.VISIBLE : View.GONE);

        styleTopTab(binding.tabHome, binding.ivTabHome, binding.indicatorTabHome, activeIndex == 0,
                R.drawable.cs_ic_home_filled, R.drawable.cs_ic_home, activeColor, inactiveColor);
        styleTopTab(binding.tabWishlist, binding.ivTabWishlist, binding.indicatorTabWishlist, activeIndex == 1,
                R.drawable.cs_ic_storefront_filled, R.drawable.cs_ic_storefront, activeColor, inactiveColor);
        styleTopTab(binding.tabSearch, binding.ivTabSearch, null, activeIndex == 3,
                R.drawable.cs_ic_messenger_filled, R.drawable.cs_ic_messenger, activeColor, darkIcon);
        styleTopTab(binding.tabGroupsTop, binding.ivTabGroupsTop, binding.indicatorTabGroups, activeIndex == 6,
                R.drawable.cs_ic_groups_filled, R.drawable.cs_ic_groups, activeColor, inactiveColor);
        styleTopTab(binding.tabNotificationsTop, binding.ivTabNotificationsTop, binding.indicatorTabNotifications,
                activeIndex == 7, R.drawable.cs_ic_bell_filled, R.drawable.cs_ic_bell, activeColor, inactiveColor);
        binding.btnMenu.setSelected(activeIndex == 7);
        styleTopTab(binding.tabSetting, binding.ivTabSetting, binding.indicatorTabSetting, activeIndex == 4,
                R.drawable.cs_ic_user_circle_filled, R.drawable.cs_ic_user_circle, activeColor, inactiveColor);

        updateChatBadge();
        updateBellBadge();
    }

    private static void styleTopTab(@NonNull View tab,
                                    @NonNull ImageView icon,
                                    @Nullable View indicator,
                                    boolean active,
                                    @DrawableRes int activeIconRes,
                                    @DrawableRes int inactiveIconRes,
                                    int activeColor,
                                    int inactiveColor) {
        tab.setSelected(active);
        icon.setImageResource(active ? activeIconRes : inactiveIconRes);
        icon.setColorFilter(active ? activeColor : inactiveColor);
        if (indicator != null) {
            indicator.setVisibility(active ? View.VISIBLE : View.GONE);
        }
    }

    public void refreshBellBadge() {
        updateBellBadge();
    }

    public void refreshChatBadge() {
        updateChatBadge();
    }

    private void updateBellBadge() {
        if (binding == null) return;
        boolean signedIn = authGateway != null && authGateway.getCurrentUser() != null;
        int unread = signedIn ? NotificationCenterStore.getUnreadCount(this) : 0;
        if (unread > 0) {
            binding.viewTopBellBadge.setText(unread > 99 ? "99+" : String.valueOf(unread));
            binding.viewTopBellBadge.setVisibility(View.VISIBLE);
        } else {
            binding.viewTopBellBadge.setVisibility(View.GONE);
        }
        String desc = unread > 0 ? "Thông báo, " + unread + " chưa đọc" : "Thông báo";
        binding.tabNotificationsTop.setContentDescription(desc);
        binding.btnMenu.setContentDescription(desc);
    }

    private void updateChatBadge() {
        if (binding == null) return;
        boolean signedIn = authGateway != null && authGateway.getCurrentUser() != null;
        int chatCount = signedIn ? ChatUiState.totalUnreadConversations(this) : 0;
        if (chatCount > 0) {
            binding.viewChatBadgeNav.setVisibility(View.VISIBLE);
            binding.viewChatBadgeNav.setText(chatCount > 9 ? "9+" : String.valueOf(chatCount));
        } else {
            binding.viewChatBadgeNav.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        state.putInt("active_tab", currentTab);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateChatBadge();
        updateBellBadge();
    }

    @Override
    protected void onStart() {
        super.onStart();
        startListeningCloudRooms(false);
        chatSessionListener = auth -> {
            startListeningCloudRooms(true);
            updateChatBadge();
            updateBellBadge();
        };
        FirebaseAuth.getInstance().addAuthStateListener(chatSessionListener);
    }

    @Override
    protected void onStop() {
        if (chatSessionListener != null) {
            FirebaseAuth.getInstance().removeAuthStateListener(chatSessionListener);
            chatSessionListener = null;
        }
        if (chatRoomsRegistration != null) {
            chatRoomsRegistration.remove();
            chatRoomsRegistration = null;
        }
        listeningUid = null;
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        dismissQuickMenu();
        binding = null;
        super.onDestroy();
    }

    private void startListeningCloudRooms(boolean skipIfSameSession) {
        if (chatRepository == null) {
            chatRepository = new ChatRepository();
        }
        String uid = chatRepository.currentUid();
        if (skipIfSameSession && Objects.equals(uid, listeningUid)
                && (uid == null || chatRoomsRegistration != null)) {
            return;
        }
        if (chatRoomsRegistration != null) {
            chatRoomsRegistration.remove();
            chatRoomsRegistration = null;
        }
        listeningUid = uid;
        if (uid != null) {
            new AdminModerationRepository().isCurrentUserAdmin(false);
            new NotificationSyncRepository().syncForCurrentUser(this)
                    .addOnSuccessListener(this, changed -> {
                        if (!isFinishing() && !isDestroyed() && binding != null) updateBellBadge();
                    });
            chatRoomsRegistration = chatRepository.listenRooms(uid, new ChatRepository.OnRoomsListener() {
                @Override
                public void onRooms(@NonNull List<ChatRoom> rooms) {
                    if (isFinishing() || isDestroyed() || binding == null
                            || !uid.equals(chatRepository.currentUid())) {
                        return;
                    }
                    ChatUiState.rememberCloudRooms(uid, rooms);
                    updateChatBadge();
                }

                @Override
                public void onError(@NonNull Exception error) {
                    if (isFinishing() || isDestroyed() || binding == null) return;
                    if (!uid.equals(chatRepository.currentUid())) updateChatBadge();
                }
            });
        }
    }
}
