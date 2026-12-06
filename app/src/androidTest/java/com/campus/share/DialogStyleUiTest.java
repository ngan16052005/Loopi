package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.runner.lifecycle.ActivityLifecycleCallback;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitor;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.model.PostItem;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.ui.profile.ProfileActivity;
import com.google.firebase.auth.FirebaseUser;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isChecked;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayingAtLeast;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** Dialog interactions with local fixtures or the isolated Firebase Emulator. */
@RunWith(AndroidJUnit4.class)
public class DialogStyleUiTest {
    private static final String POST_ID = "ui_dialog_style_owned_test";
    private static final String REPORT_ID = "ui_dialog_style_report_test";
    private static final String POST_TITLE = "Máy ảnh Nikon D7200 · kiểm thử giao diện";
    private static final String TEST_SELLER = "Người đăng kiểm thử hộp thoại Loopi";

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @Test
    public void ownedListingActionsAndDeleteCancelPreserveTheListing() throws Exception {
        try (FirebaseUiTestAccount session = FirebaseUiTestAccount.signIn()) {
            MarketplaceListingRepository listings = session.listings();
            String uid = session.uid();
            String listingId = FirebaseUiTestAccount.await(listings.createListing(fixture(POST_ID + "_" + uid, true), uid));
            Activity account = null;
            try {
                account = FeatureUiTestSupport.open(new Intent(context, MainActivity.class)
                        .putExtra("OPEN_TAB", 4));
                awaitResumed(account);
                clickVisible(R.id.shortcutMyPosts);
                AtomicReference<RecyclerView> posts = new AtomicReference<>();
                onView(withId(R.id.rvMyPosts)).inRoot(isDialog()).check((view, failure) -> {
                    if (failure != null) throw failure;
                    posts.set((RecyclerView) view);
                });
                FeatureUiTestSupport.waitForItems(posts.get(), 12000);

                openFixtureActions();
                onView(withId(R.id.tvManagePostTitle)).check(matches(withText(POST_TITLE)));
                onView(withId(R.id.btnManageViewPost)).check(matches(isDisplayed()));
                onView(withId(R.id.btnManageEditPost)).check(matches(isDisplayed()));
                FeatureUiTestSupport.capture("form-manage-actions");

                clickVisible(R.id.btnManageDeletePost);
                onView(withText("Xác nhận xóa bài đăng")).inRoot(isDialog()).check(matches(isDisplayed()));
                FeatureUiTestSupport.capture("form-delete-confirm");
                onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());

                List<PostItem> owned = FirebaseUiTestAccount.await(listings.loadOwnedListings(uid));
                assertEquals("Cancel must keep the test listing on Firestore", 1, owned.size());
                PostItem preserved = owned.get(0);
                assertEquals(listingId, preserved.getId());
                assertEquals(POST_TITLE, preserved.getTitle());
                assertEquals("Còn hàng", preserved.getStatusTag());
                assertFalse("Cancel must not promote the listing", preserved.isVipPost());

                openFixtureActions();
                clickVisible(R.id.btnCloseManagePost);
                onView(withId(R.id.tvManagePostTitle)).check(doesNotExist());
                assertEquals(uid, currentUid());
            } finally {
                try {
                    FeatureUiTestSupport.close(account);
                } finally {
                    FirebaseUiTestAccount.await(listings.deleteListing(listingId));
                }
            }
        }
    }

    @Test
    public void categoryPickerKeepsCheckedChoiceAfterRecreation() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        String originalUid = currentUid();
        AtomicReference<String> originalPendingCategory = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> originalPendingCategory.set(
                MockDataRepository.consumePendingCategoryFilter()));
        Activity explore = null;
        try {
            explore = FeatureUiTestSupport.open(new Intent(context, MainActivity.class)
                    .putExtra("OPEN_TAB", 1));
            awaitResumed(explore);
            clickVisible(R.id.btnSelectListingCategory);
            onView(withText("Chọn danh mục")).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText("Điện tử")).inRoot(isDialog()).perform(click());
            onView(withId(R.id.tvExploreTitle)).check(matches(withText("Điện tử")));

            explore = FeatureUiTestSupport.recreate(explore);
            awaitResumed(explore);
            onView(withId(R.id.tvExploreTitle)).check(matches(withText("Điện tử")));
            clickVisible(R.id.btnSelectListingCategory);
            onView(withText("Điện tử")).inRoot(isDialog()).check(matches(isChecked()));
            FeatureUiTestSupport.capture("form-category-picker");
            pressBack();
            onView(withId(R.id.tvExploreTitle)).check(matches(withText("Điện tử")));
            assertEquals(originalUid, currentUid());
        } finally {
            try {
                FeatureUiTestSupport.close(explore);
            } finally {
                instrumentation.runOnMainSync(() -> MockDataRepository.setPendingCategoryFilter(
                        originalPendingCategory.get()));
            }
        }
    }

    @Test
    public void reportReasonsCanBeReadAndCancelledWithoutSending() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        assertNull("The report preview must not refer to an existing listing",
                MockDataRepository.findPostById(REPORT_ID));
        RecentHistorySnapshot history = new RecentHistorySnapshot();
        String originalUid = currentUid();
        Activity details = null;
        try {
            details = FeatureUiTestSupport.open(new Intent(context, ProductDetailsActivity.class)
                    .putExtra("POST_ITEM", fixture(REPORT_ID, false)));
            awaitResumed(details);
            assertEquals("Bottom standalone report button must be removed",
                    0, details.getResources().getIdentifier("btnReportPost", "id", details.getPackageName()));
            FeatureUiTestSupport.capture("detail-toolbar-clean");
            clickVisible(R.id.btnDetailMore);
            instrumentation.waitForIdleSync();
            FeatureUiTestSupport.capture("detail-post-actions-sheet");
            onView(withId(R.id.btnPostActionReport)).perform(scrollTo(), click());
            onView(withText("Báo cáo bài đăng vi phạm")).inRoot(isDialog())
                    .check(matches(isDisplayed()));
            onView(withText("Thông tin hoặc hình ảnh không đúng sự thật")).inRoot(isDialog())
                    .check(matches(isDisplayed()));
            FeatureUiTestSupport.capture("form-report-confirm");
            // Do not select a reason or a positive action: this remains safe when reporting goes live.
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.btnDetailMore)).check(matches(isDisplayed()));
            assertEquals(originalUid, currentUid());
        } finally {
            try {
                FeatureUiTestSupport.close(details);
            } finally {
                history.restore();
            }
        }
    }

    @Test
    public void guestPasswordPromptCanBeCancelledWithoutStartingSignIn() throws Exception {
        assumeTrue("Do not alter or sign out an existing Firebase session", currentUid().isEmpty());
        Activity profile = null;
        try {
            profile = FeatureUiTestSupport.open(ProfileActivity.class);
            awaitResumed(profile);
            clickVisible(R.id.tvChangePassword);
            onView(withText("Đăng nhập tài khoản Loopi")).inRoot(isDialog())
                    .check(matches(isDisplayed()));
            FeatureUiTestSupport.capture("form-password-signin");
            onView(withText("Để sau")).inRoot(isDialog()).perform(click());
            onView(withId(R.id.tvChangePassword)).check(matches(isDisplayed()));
            assertTrue("Cancelling must keep the guest session", currentUid().isEmpty());
            assertFalse(profile.isFinishing());
        } finally {
            FeatureUiTestSupport.close(profile);
        }
    }

    private void openFixtureActions() {
        onView(allOf(withId(R.id.tvPostTitle), withText(POST_TITLE))).inRoot(isDialog()).perform(click());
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

    private void awaitResumed(Activity expected) throws InterruptedException {
        ActivityLifecycleMonitor lifecycle = ActivityLifecycleMonitorRegistry.getInstance();
        CountDownLatch resumed = new CountDownLatch(1);
        ActivityLifecycleCallback callback = (activity, stage) -> {
            if (activity == expected && stage == Stage.RESUMED) resumed.countDown();
        };
        instrumentation.runOnMainSync(() -> lifecycle.addLifecycleCallback(callback));
        try {
            instrumentation.runOnMainSync(() -> {
                if (lifecycle.getLifecycleStageOf(expected) == Stage.RESUMED) resumed.countDown();
            });
            assertTrue("The requested screen must resume", resumed.await(5, TimeUnit.SECONDS));
            instrumentation.waitForIdleSync();
        } finally {
            instrumentation.runOnMainSync(() -> lifecycle.removeLifecycleCallback(callback));
        }
    }

    private String currentUid() {
        FirebaseUser user = new FirebaseAuthGateway(context).getCurrentUser();
        return user == null ? "" : user.getUid();
    }

    private PostItem fixture(String id, boolean owned) {
        return new PostItem(id, POST_TITLE, "Tin riêng cho kiểm thử hộp thoại Loopi.",
                "6.500.000 đ", "", "Quận 3, TP.HCM", "Vừa xong", "Còn hàng", 0xFF2E7D32,
                R.drawable.figma_asset_17, PostItem.PostType.DO_CU, "0900000000", TEST_SELLER,
                owned, new ArrayList<>(), 1.0f, false, 0);
    }

    /** Restore the bounded recent-history list without recording extra views on real listings. */
    private final class RecentHistorySnapshot {
        private final Field recentField;
        private final List<String> originalIds;
        private final SharedPreferences preferences;
        private final boolean hadPreference;
        private final String originalPreference;

        @SuppressWarnings("unchecked")
        RecentHistorySnapshot() throws ReflectiveOperationException {
            recentField = MockDataRepository.class.getDeclaredField("recentlyViewedIds");
            recentField.setAccessible(true);
            originalIds = new ArrayList<>((List<String>) recentField.get(null));
            preferences = context.getSharedPreferences("campus_share_data_prefs_v5", Context.MODE_PRIVATE);
            hadPreference = preferences.contains("key_recent_ids");
            originalPreference = preferences.getString("key_recent_ids", "[]");
        }

        void restore() {
            instrumentation.runOnMainSync(() -> {
                try {
                    recentField.set(null, new ArrayList<>(originalIds));
                } catch (IllegalAccessException error) {
                    throw new AssertionError("Recent-history state must be restored", error);
                }
                SharedPreferences.Editor editor = preferences.edit();
                if (hadPreference) editor.putString("key_recent_ids", originalPreference);
                else editor.remove("key_recent_ids");
                assertTrue("Recent-history preference must be restored", editor.commit());
            });
        }
    }
}
