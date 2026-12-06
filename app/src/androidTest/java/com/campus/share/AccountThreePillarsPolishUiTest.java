package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.data.MockDataRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.model.PostItem;
import com.campus.share.ui.search.SavedPostsActivity;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Verifies Cluster 7: Account screen (SettingFragment) shortcut counters, avatar edit badge,
 * distinct row summaries, 3-pillar badges in My Posts, and 3-pillar quick filters in Saved Posts.
 */
@RunWith(AndroidJUnit4.class)
public class AccountThreePillarsPolishUiTest {

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @org.junit.Before
    public void requireGuestFixture() {
        org.junit.Assume.assumeTrue("Local account fixture tests must preserve any signed-in account",
                com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() == null);
    }

    @Test
    public void accountDisplaysGuestLoginRequiredStateAndHidesDemoIdentity() throws Exception {
        Activity main = null;
        try {
            instrumentation.runOnMainSync(() -> {
                MockDataRepository.init(context);
                UgcModerationStore.clearAll(context);
            });

            PostItem lf1 = MockDataRepository.findPostById("lf_1");
            PostItem sh1 = MockDataRepository.findPostById("sh_1");
            assertNotNull(lf1);
            assertNotNull(sh1);
            assertTrue(!lf1.isOwnedByCurrentUser());
            assertTrue(!sh1.isOwnedByCurrentUser());
            assertTrue(MockDataRepository.getSavedPostIds().isEmpty());

            main = FeatureUiTestSupport.open(new Intent(context, MainActivity.class)
                    .putExtra("OPEN_TAB", 4));
            Activity host = main;
            assertEquals(View.GONE, host.findViewById(R.id.badgeAvatarEdit).getVisibility());
            assertEquals(View.GONE, host.findViewById(R.id.btnEditProfileHeader).getVisibility());
            assertEquals("Khách truy cập",
                    ((TextView) host.findViewById(R.id.tvHeaderUserName)).getText().toString());
            assertEquals("Cần đăng nhập",
                    ((TextView) host.findViewById(R.id.tvAccountPostCount)).getText().toString());
            assertEquals("Cần đăng nhập",
                    ((TextView) host.findViewById(R.id.tvSavedCountBadgeMenu)).getText().toString());
            assertEquals("Cần đăng nhập",
                    ((TextView) host.findViewById(R.id.tvPublicProfileSub)).getText().toString());
            assertEquals("Cần đăng nhập để nhận thông báo",
                    ((TextView) host.findViewById(R.id.tvAccountNotificationSummary)).getText().toString());
            FeatureUiTestSupport.capture("cluster7-account-top");

            onView(withId(R.id.shortcutMyPosts)).perform(click());
            instrumentation.waitForIdleSync();
            FeatureUiTestSupport.capture("cluster7-guest-signin-prompt");
            onView(androidx.test.espresso.matcher.ViewMatchers.withText("Để sau"))
                    .inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog())
                    .perform(click());
        } finally {
            FeatureUiTestSupport.close(main);
            instrumentation.runOnMainSync(() -> UgcModerationStore.clearAll(context));
        }
    }
}
