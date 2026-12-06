package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.espresso.UiController;
import androidx.test.espresso.ViewAction;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.runner.lifecycle.ActivityLifecycleCallback;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitor;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.MockDataRepository;
import com.campus.share.model.PostItem;
import com.campus.share.ui.notification.NotificationCenterActivity;
import com.campus.share.ui.post.CreatePostActivity;
import com.campus.share.ui.profile.ProfileActivity;
import com.campus.share.ui.profile.UserProfileActivity;
import com.campus.share.ui.search.SavedPostsActivity;
import com.campus.share.ui.setting.AccountPostAdapter;
import com.google.firebase.auth.FirebaseUser;
import com.google.android.material.textfield.TextInputLayout;

import org.hamcrest.Matcher;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayingAtLeast;
import static androidx.test.espresso.matcher.ViewMatchers.isSelected;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Account navigation and owned-list filters without changing the signed-in account. */
@RunWith(AndroidJUnit4.class)
public class AccountUiTest {
    @org.junit.Before
    public void requireGuestFixture() {
        org.junit.Assume.assumeTrue("Local account tests must preserve any signed-in account",
                com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() == null);
    }

    private static final String ACTIVE_ID = "ui_account_active_test";
    private static final String FEATURED_ID = "ui_account_featured_test";
    private static final String CLOSED_ID = "ui_account_closed_test";
    private static final String ACTIVE_TITLE = "Máy ảnh kiểm thử tài khoản Loopi";
    private static final String FEATURED_TITLE = "Máy chơi game kiểm thử tài khoản Loopi";
    private static final String CLOSED_TITLE = "Giày kiểm thử tài khoản Loopi";
    private static final String TEST_SELLER = "Người đăng kiểm thử tài khoản";

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();
    private final AtomicReference<Activity> openedActivity = new AtomicReference<>();

    @Test
    public void guestAccountHidesPersonalDataAndRequiresSignInForAccountActions() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        assertTrue("Guest must have empty local personal name", MockDataRepository.getUserName().isEmpty());
        assertTrue("Guest must have empty local email", MockDataRepository.getUserEmail().isEmpty());
        assertTrue("Guest must have zero pre-seeded owned posts", MockDataRepository.getMyPosts().isEmpty());
        assertTrue("Guest must have zero pre-seeded saved posts", MockDataRepository.getSavedPostIds().isEmpty());

        String originalUid = currentUid();
        Activity account = null;
        try {
            account = FeatureUiTestSupport.open(new Intent(context, MainActivity.class)
                    .putExtra("OPEN_TAB", 4));
            awaitResumed(account);
            assertAccountHeader(account, "Khách truy cập");

            int[] gatedViews = {
                    R.id.shortcutMyPosts,
                    R.id.statBoxSaved,
                    R.id.menuPublicProfile,
                    R.id.menuEditContactInfo,
                    R.id.menuNotificationSettings,
                    R.id.menuAccountLocation,
                    R.id.btnAccountNotifications
            };
            for (int viewId : gatedViews) {
                clickVisible(viewId);
                onView(withText("Đăng nhập")).inRoot(isDialog()).check(matches(isDisplayed()));
                onView(withText("Để sau")).inRoot(isDialog()).perform(click());
                assertTrue("Cancelling sign-in prompt must preserve Guest state", currentUid().isEmpty());
            }

            clickVisible(R.id.menuHelpCenter);
            onView(withText("Tìm lại món đồ đã lưu")).inRoot(isDialog()).perform(click());
            onView(withText("Món đồ đã lưu")).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            clickVisible(R.id.menuSafetyGuide);
            onView(withText("Giao dịch an toàn")).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            clickVisible(R.id.menuAboutLoopi);
            onView(withText("Về Loopi")).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            assertEquals("Information dialogs must preserve the Firebase session", originalUid, currentUid());
            assertFalse(account.isFinishing());
        } finally {
            FeatureUiTestSupport.close(account);
        }
    }

    @Test
    public void guestLoginBannerAndSecuritySummaryOpenSignIn() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        String originalUid = currentUid();
        Activity account = null;
        try {
            account = FeatureUiTestSupport.open(new Intent(context, MainActivity.class)
                    .putExtra("OPEN_TAB", 4));
            awaitResumed(account);
            assertAccountHeader(account, "Khách truy cập");
            FeatureUiTestSupport.capture("account-layout");

            assertEquals("Cần đăng nhập",
                    ((TextView) account.findViewById(R.id.tvAccountPostCount)).getText().toString());
            assertEquals("Cần đăng nhập",
                    ((TextView) account.findViewById(R.id.tvSavedCountBadgeMenu)).getText().toString());
            assertEquals("Cần đăng nhập",
                    ((TextView) account.findViewById(R.id.tvPublicProfileSub)).getText().toString());
            assertEquals("Đăng nhập / Tạo tài khoản",
                    ((TextView) account.findViewById(R.id.btnLogoutAccount)).getText().toString());

            openAndReturn(account, R.id.tvChangePassword, com.campus.share.ui.auth.LoginActivity.class);
            openAndReturn(account, R.id.btnLogoutAccount, com.campus.share.ui.auth.LoginActivity.class);
            openAndReturn(account, R.id.btnAccountIdentityState, com.campus.share.ui.auth.LoginActivity.class);
            assertEquals("Returning from Login must preserve the Firebase session", originalUid, currentUid());
        } finally {
            FeatureUiTestSupport.close(openedActivity.getAndSet(null));
            FeatureUiTestSupport.close(account);
        }
    }

    private void assertAccountHeader(Activity account, String expectedName) {
        assertTrue("Cá nhân must remain the selected top-navigation tab",
                account.findViewById(R.id.tabSetting).isSelected());
        assertEquals(View.VISIBLE, account.findViewById(R.id.topIconTabRow).getVisibility());
        assertEquals("Cá nhân", ((TextView) account.findViewById(R.id.tvTabSetting))
                .getText().toString());
        assertEquals(expectedName, ((TextView) account.findViewById(R.id.tvHeaderUserName))
                .getText().toString());
        assertEquals("Guest header must hide profile edit button", View.GONE,
                account.findViewById(R.id.btnEditProfileHeader).getVisibility());
        assertEquals("Guest header must hide avatar camera edit badge", View.GONE,
                account.findViewById(R.id.badgeAvatarEdit).getVisibility());
        assertEquals("Guest identity chip must invite sign-in",
                "Chế độ Khách · Chạm để đăng nhập",
                ((TextView) account.findViewById(R.id.tvAccountIdentityState)).getText().toString());
    }

    private void openAndReturn(Activity account, int viewId, Class<? extends Activity> destination)
            throws InterruptedException {
        Activity child = launchFrom(viewId, destination);
        closeAndAwaitResume(child, account);
        openedActivity.set(null);
    }

    private Activity launchFrom(int viewId, Class<? extends Activity> destination)
            throws InterruptedException {
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(
                destination.getName(), null, false);
        try {
            clickVisible(viewId);
            Activity child = instrumentation.waitForMonitorWithTimeout(monitor, 5000);
            openedActivity.set(child);
            assertNotNull("Shortcut should open " + destination.getSimpleName(), child);
            awaitResumed(child);
            return child;
        } finally {
            instrumentation.removeMonitor(monitor);
        }
    }

    private void clickVisible(int viewId) {
        AtomicBoolean visible = new AtomicBoolean();
        onView(withId(viewId)).check((view, failure) -> {
            if (failure != null) throw failure;
            visible.set(isDisplayingAtLeast(90).matches(view));
        });
        if (!visible.get()) onView(withId(viewId)).perform(scrollTo());
        onView(withId(viewId)).perform(click());
    }

    private void assertFixtureTitles(boolean active, boolean featured, boolean closed) {
        Set<String> titles = renderedPostTitles();
        assertEquals("The active fixture should follow the selected filter", active,
                titles.contains(ACTIVE_TITLE));
        assertEquals("The featured fixture should follow the selected filter", featured,
                titles.contains(FEATURED_TITLE));
        assertEquals("The completed fixture should follow the selected filter", closed,
                titles.contains(CLOSED_TITLE));
        onView(withId(R.id.tvEmptyMyPosts)).check((view, failure) -> {
            if (failure != null) throw failure;
            assertFalse("A populated filter must not show the empty-state message", view.isShown());
        });
    }

    private Set<String> renderedPostTitles() {
        AtomicInteger itemCount = new AtomicInteger();
        onView(withId(R.id.rvMyPosts)).check((view, failure) -> {
            if (failure != null) throw failure;
            RecyclerView.Adapter<?> adapter = ((RecyclerView) view).getAdapter();
            assertTrue("Management should use the compact owned-list adapter", adapter instanceof AccountPostAdapter);
            itemCount.set(adapter.getItemCount());
        });
        Set<String> titles = new HashSet<>();
        for (int position = 0; position < itemCount.get(); position++) {
            final int rowPosition = position;
            onView(withId(R.id.rvMyPosts)).perform(new ViewAction() {
                @Override public Matcher<View> getConstraints() { return isAssignableFrom(RecyclerView.class); }
                @Override public String getDescription() { return "Read rendered owned listing at " + rowPosition; }
                @Override public void perform(UiController ui, View view) {
                    RecyclerView recycler = (RecyclerView) view;
                    recycler.scrollToPosition(rowPosition);
                    ui.loopMainThreadUntilIdle();
                    RecyclerView.ViewHolder holder = recycler.findViewHolderForAdapterPosition(rowPosition);
                    assertNotNull("The requested owned listing must be laid out", holder);
                    titles.add(((TextView) holder.itemView.findViewById(R.id.tvPostTitle)).getText().toString());
                }
            });
        }
        onView(withId(R.id.rvMyPosts)).perform(new ViewAction() {
            @Override public Matcher<View> getConstraints() { return isAssignableFrom(RecyclerView.class); }
            @Override public String getDescription() { return "Restore the start of the owned listing list"; }
            @Override public void perform(UiController ui, View view) {
                ((RecyclerView) view).scrollToPosition(0);
                ui.loopMainThreadUntilIdle();
            }
        });
        return titles;
    }

    private void awaitResumed(Activity activity) throws InterruptedException {
        awaitResumeAfter(activity, () -> {});
    }

    private void closeAndAwaitResume(Activity closing, Activity returning) throws InterruptedException {
        awaitResumeAfter(returning, () -> FeatureUiTestSupport.close(closing));
    }

    private void awaitResumeAfter(Activity expected, Runnable action) throws InterruptedException {
        ActivityLifecycleMonitor lifecycle = ActivityLifecycleMonitorRegistry.getInstance();
        CountDownLatch resumed = new CountDownLatch(1);
        ActivityLifecycleCallback callback = (activity, stage) -> {
            if (activity == expected && stage == Stage.RESUMED) resumed.countDown();
        };
        instrumentation.runOnMainSync(() -> lifecycle.addLifecycleCallback(callback));
        try {
            action.run();
            instrumentation.runOnMainSync(() -> {
                if (lifecycle.getLifecycleStageOf(expected) == Stage.RESUMED) resumed.countDown();
            });
            assertTrue("The destination activity must resume", resumed.await(5, TimeUnit.SECONDS));
            instrumentation.waitForIdleSync();
        } finally {
            instrumentation.runOnMainSync(() -> lifecycle.removeLifecycleCallback(callback));
        }
    }

    private List<String> profileSnapshot() {
        return Arrays.asList(MockDataRepository.getUserName(), MockDataRepository.getUserEmail(),
                MockDataRepository.getUserPhone(), MockDataRepository.getUserAddress(),
                MockDataRepository.getUserCity(), MockDataRepository.getUserAvatarUri());
    }

    private String currentUid() {
        FirebaseUser user = new FirebaseAuthGateway(context).getCurrentUser();
        return user == null ? "" : user.getUid();
    }

    private PostItem fixture(String id, String title, String status, boolean featured, int image) {
        return new PostItem(id, title, "Tin riêng cho kiểm thử trang tài khoản.", "250.000 đ", "",
                "Quận 3, TP.HCM", "Vừa xong", status, 0xFF2E7D32, image,
                PostItem.PostType.DO_CU, "0900000000", TEST_SELLER, true,
                new ArrayList<>(), 1.0f, featured, 0);
    }
}
