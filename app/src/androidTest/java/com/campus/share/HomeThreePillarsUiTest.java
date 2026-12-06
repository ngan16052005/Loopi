package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.view.View;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.data.MockDataRepository;
import com.campus.share.model.Category;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Verifies the Facebook Android Home layout:
 * 1. Top Brand row (menu, lowercase loopi wordmark, +, search, messenger)
 * 2. Top 6-icon navigation strip (Home, Marketplace, Saved, Groups, Notifications, Profile) with bottom bar hidden
 * 3. 1-line "Bạn đang muốn bán hay trao đổi gì?" composer + photo icon
 * 4. Full-bleed edge-to-edge post slabs with ••• and ✕ actions
 */
@RunWith(AndroidJUnit4.class)
public class HomeThreePillarsUiTest {

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @Test
    public void homeDisplaysFacebookFiveLayerShellVerticalStoriesAndFullBleedFeed() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        String originalCity = MockDataRepository.getPendingCityFilter();

        List<Category> categories = MockDataRepository.getCategories();
        assertEquals(8, categories.size());
        Set<String> names = new HashSet<>();
        for (Category c : categories) names.add(c.getName());
        assertTrue(names.contains("Phòng trọ"));
        assertTrue(names.contains("Thất lạc"));
        assertTrue(names.contains("Tặng 0đ"));
        assertFalse(names.contains("Đồ khác"));

        Activity main = null;
        try {
            main = FeatureUiTestSupport.open(MainActivity.class);
            Activity host = main;

            // Layer 1 & 2: 2-row Facebook Top Shell, legacy bottom bar hidden
            assertNotNull(host.findViewById(R.id.topShellContainer));
            assertEquals(View.VISIBLE, host.findViewById(R.id.topBrandRow).getVisibility());
            assertEquals(View.VISIBLE, host.findViewById(R.id.topIconTabRow).getVisibility());
            assertEquals(View.GONE, host.findViewById(R.id.bottomBarContainer).getVisibility());

            int[] topTabs = {
                    R.id.tabHome,
                    R.id.tabWishlist,
                    R.id.tabGroupsTop,
                    R.id.tabNotificationsTop,
                    R.id.tabSetting
            };
            for (int tabId : topTabs) {
                assertNotNull("Top 5-icon bar must include tab " + tabId, host.findViewById(tabId));
            }
            assertTrue(host.findViewById(R.id.tabHome).isSelected());

            // Layer 3: 1-line composer + photo action
            View composeCard = host.findViewById(R.id.cardQuickCompose);
            assertNotNull(composeCard);
            assertEquals(View.VISIBLE, composeCard.getVisibility());
            assertNotNull(host.findViewById(R.id.btnQuickPhoto));

            // Layer 4: Full-bleed 1-column Social Feed with ••• and ✕ buttons
            RecyclerView rvFeed = host.findViewById(R.id.rvSocialFeed);
            assertNotNull(rvFeed);
            FeatureUiTestSupport.waitForItems(rvFeed, 15_000);
            assertTrue(rvFeed.getAdapter().getItemCount() > 0);
            RecyclerView.ViewHolder firstPost = rvFeed.findViewHolderForAdapterPosition(0);
            if (firstPost != null) {
                assertNotNull(firstPost.itemView.findViewById(R.id.btnFeedMore));
                assertNotNull(firstPost.itemView.findViewById(R.id.btnFeedHide));
                assertNotNull(firstPost.itemView.findViewById(R.id.btnFeedShare));
                android.widget.TextView thirdLabel = firstPost.itemView.findViewById(R.id.tvFeedThirdLabel);
                assertNotNull(thirdLabel);
                assertEquals("Chia sẻ", thirdLabel.getText().toString());
            }

            FeatureUiTestSupport.capture("facebook-home-top");

            // Top Groups and Notifications icons switch tabs in-place without hiding topIconTabRow
            View topGroupsBtn = host.findViewById(R.id.tabGroupsTop);
            instrumentation.runOnMainSync(topGroupsBtn::performClick);
            instrumentation.waitForIdleSync();
            assertEquals(View.VISIBLE, host.findViewById(R.id.topIconTabRow).getVisibility());
            assertEquals(View.VISIBLE, host.findViewById(R.id.indicatorTabGroups).getVisibility());
            assertNotNull("Top Groups icon must show GroupsFragment", host.findViewById(R.id.rvGroupsList));
            FeatureUiTestSupport.capture("top-tab-groups");

            View topNotificationsBtn = host.findViewById(R.id.tabNotificationsTop);
            instrumentation.runOnMainSync(topNotificationsBtn::performClick);
            instrumentation.waitForIdleSync();
            assertEquals(View.VISIBLE, host.findViewById(R.id.topIconTabRow).getVisibility());
            assertEquals(View.VISIBLE, host.findViewById(R.id.indicatorTabNotifications).getVisibility());
            assertNotNull("Top Notifications icon must show NotificationCenterFragment",
                    host.findViewById(R.id.chipUnreadNotifications));
            FeatureUiTestSupport.capture("top-tab-notifications");

            // Pressing system Back from secondary tab returns to Home tab cleanly
            instrumentation.runOnMainSync(() ->
                    ((MainActivity) host).getOnBackPressedDispatcher().onBackPressed());
            instrumentation.waitForIdleSync();
            assertTrue("Back from secondary tab must return to Home",
                    host.findViewById(R.id.tabHome).isSelected());
            assertEquals(View.VISIBLE, host.findViewById(R.id.topBrandRow).getVisibility());
        } finally {
            FeatureUiTestSupport.close(main);
            instrumentation.runOnMainSync(() -> MockDataRepository.setPendingCityFilter(originalCity));
        }
    }

    @Test
    public void homePullToRefreshCompletesAndRespectsScrollOffset() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        String originalCity = MockDataRepository.getPendingCityFilter();
        Activity main = null;
        try {
            main = FeatureUiTestSupport.open(MainActivity.class);
            FeatureUiTestSupport.assertPullToRefreshScrollGuardAndCycle(
                    main, R.id.appBarHome, R.id.swipeRefreshHome, R.id.rvSocialFeed);
        } finally {
            FeatureUiTestSupport.close(main);
            instrumentation.runOnMainSync(() -> MockDataRepository.setPendingCityFilter(originalCity));
        }
    }
}
