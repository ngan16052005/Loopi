package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.EditText;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.NotificationCenterStore;
import com.campus.share.model.PostItem;
import com.campus.share.ui.notification.NotificationCenterActivity;
import com.campus.share.ui.post.CreatePostActivity;
import com.campus.share.ui.search.SavedPostsActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Navigation and saved-state regressions with a verified account on the local Firebase emulators. */
@RunWith(AndroidJUnit4.class)
public class LoopiUiFlowTest {
    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();
    private FirebaseUiTestAccount fixture;
    private String listingId;

    @Before
    public void signInVerifiedFixture() throws Exception {
        fixture = FirebaseUiTestAccount.signIn();
    }

    @After
    public void deleteFixture() throws Exception {
        if (fixture == null) return;
        try (FirebaseUiTestAccount account = fixture) {
            if (listingId != null) {
                FirebaseUiTestAccount.await(account.listings().deleteListing(listingId));
            }
        }
    }

    @Test
    public void homeActionsOpenTheCorrectScreens() throws Exception {
        Activity home = FeatureUiTestSupport.open(MainActivity.class);
        Activity post = null;
        try {
            RecyclerView feed = home.findViewById(R.id.rvSocialFeed);
            assertNotNull(feed);
            assertTrue(feed.getLayoutManager() instanceof LinearLayoutManager);
            FeatureUiTestSupport.capture("signed-flow-home");

            Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(
                    CreatePostActivity.class.getName(), null, false);
            try {
                onView(withId(R.id.btnQuickComposeInput)).perform(click());
                post = instrumentation.waitForMonitorWithTimeout(monitor, 8000);
                assertNotNull("Quick compose should open the signed-in posting form", post);
                onView(withId(R.id.btnSubmitPost)).check(matches(isDisplayed()));
            } finally {
                instrumentation.removeMonitor(monitor);
                FeatureUiTestSupport.close(post);
            }

            onView(withId(R.id.tabNotificationsTop)).perform(click());
            onView(withId(R.id.topIconTabRow)).check(matches(isDisplayed()));
            onView(withId(R.id.indicatorTabNotifications)).check(matches(isDisplayed()));
            onView(withId(R.id.chipUnreadNotifications)).perform(click());
            FeatureUiTestSupport.capture("signed-flow-notifications");
        } finally {
            FeatureUiTestSupport.close(home);
        }
    }

    @Test
    public void removingSavedItemUpdatesFilteredResultsImmediately() throws Exception {
        MarketplaceListingRepository listings = fixture.listings();
        String uid = fixture.uid();
        PostItem sample = new PostItem("ui_saved_" + uid, "Đèn bàn đọc sách",
                "Đèn bàn màu trắng, dùng khi đọc sách.", "250.000 đ", "", "Cầu Giấy, Hà Nội",
                "Vừa xong", "Còn hàng", 0xFF2E7D32, R.drawable.ic_cat_secondhand,
                PostItem.PostType.DO_CU, "0912345678", "Lan Anh", true);
        listingId = FirebaseUiTestAccount.await(listings.createListing(sample, uid));
        List<PostItem> visible = FirebaseUiTestAccount.await(listings.loadByIds(Collections.singletonList(listingId)));
        assertEquals(1, visible.size());
        PostItem item = visible.get(0);
        instrumentation.runOnMainSync(() -> {
            MockDataRepository.init(context);
            assertTrue(MockDataRepository.toggleSavedPost(item));
        });

        Activity saved = null;
        try {
            saved = FeatureUiTestSupport.open(SavedPostsActivity.class);
            onView(withId(R.id.tvSavedPostsTitle)).check(matches(isDisplayed()));
            onView(withId(R.id.etSearchSaved)).perform(replaceText(item.getTitle()));
            RecyclerView list = saved.findViewById(R.id.rvSavedList);
            FeatureUiTestSupport.waitForItems(list, 12000);
            assertEquals(1, list.getAdapter().getItemCount());
            onView(withId(R.id.tvPostTitle)).check(matches(withText(item.getTitle())));
            FeatureUiTestSupport.capture("signed-flow-saved");

            onView(withId(R.id.ivSavePost)).perform(click());
            assertFalse(MockDataRepository.isPostSaved(item.getId()));
            assertEquals(0, list.getAdapter().getItemCount());
            onView(withText("Chưa tìm thấy tin phù hợp")).check(matches(isDisplayed()));
            FeatureUiTestSupport.capture("signed-flow-saved-no-results");

            onView(withId(R.id.btnSavedEmptyAction)).perform(click());
            assertEquals("", ((EditText) saved.findViewById(R.id.etSearchSaved)).getText().toString());
        } finally {
            FeatureUiTestSupport.close(saved);
            instrumentation.runOnMainSync(() -> {
                if (MockDataRepository.isPostSaved(item.getId())) MockDataRepository.toggleSavedPost(item);
            });
        }
    }

    @Test
    public void unreadFilterReflectsMarkAllRead() throws Exception {
        String preferencesName = "notification_center_v1";
        SharedPreferences preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE);
        Map<String, ?> priorNotifications = preferences.getAll();
        String title = "Tin đăng đã được lưu";
        Activity notifications = null;
        try {
            FeatureUiTestSupport.restorePreferences(preferencesName, Collections.emptyMap());
            NotificationCenterStore.add(context, "", title, "Xem lại món đồ trong mục Tin đã lưu.");
            notifications = FeatureUiTestSupport.open(NotificationCenterActivity.class);
            onView(withId(R.id.chipUnreadNotifications)).perform(click());
            onView(withId(R.id.tvNotificationTitle)).check(matches(withText(title)));
            assertEquals(1, NotificationCenterStore.getUnreadCount(context));
            FeatureUiTestSupport.capture("signed-flow-notifications-unread");

            onView(withId(R.id.btnMarkAllRead)).perform(click());
            assertEquals(0, NotificationCenterStore.getUnreadCount(context));
            onView(withText("Bạn đã xem hết rồi!")).check(matches(isDisplayed()));
            FeatureUiTestSupport.capture("signed-flow-notifications-all-read");
        } finally {
            try {
                FeatureUiTestSupport.close(notifications);
            } finally {
                FeatureUiTestSupport.restorePreferences(preferencesName, priorNotifications);
            }
        }
    }
}
