package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.data.MockDataRepository;
import com.campus.share.model.Category;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Verifies Cluster 5B: Explore screen (WishlistFragment) supports all 3 community pillars
 * with visible status badges on 2-column grid cards, contextual sub-filters for Lost & Found / Room Rental / Secondhand,
 * rotation persistence, and populated listings across all 8 Home categories.
 */
@RunWith(AndroidJUnit4.class)
public class ExploreThreePillarsUiTest {

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @Test
    public void exploreDisplaysGridStatusBadgesContextualSubFiltersAndPopulatesAllCategories() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        String originalCity = MockDataRepository.getPendingCityFilter();
        Activity main = null;
        try {
            main = FeatureUiTestSupport.open(new Intent(context, MainActivity.class)
                    .putExtra("OPEN_TAB", 1));
            Activity host = main;

            assertEquals("Khám phá tin đăng",
                    ((TextView) host.findViewById(R.id.tvExploreTitle)).getText().toString());

            RecyclerView grid = host.findViewById(R.id.rvWishlistGrid);
            assertNotNull(grid);
            FeatureUiTestSupport.waitForItems(grid, 15_000);
            assertTrue(grid.getAdapter().getItemCount() > 0);
            RecyclerView.ViewHolder firstHolder = grid.findViewHolderForAdapterPosition(0);
            assertNotNull("First Explore grid card must be laid out", firstHolder);
            View statusBadge = firstHolder.itemView.findViewById(R.id.tvStatusTag);
            assertEquals("2-column Explore grid cards must display status badges",
                    View.VISIBLE, statusBadge.getVisibility());
            assertEquals("Grid cards must keep VIP badge hidden to avoid crowding",
                    View.GONE, firstHolder.itemView.findViewById(R.id.tvVipBadge).getVisibility());

            FeatureUiTestSupport.capture("cluster5b-explore-all");

            // 1. Switch to Thất lạc: sub-filter bar appears, price filter hides
            instrumentation.runOnMainSync(() -> host.findViewById(R.id.chipLostFound).performClick());
            instrumentation.waitForIdleSync();
            View subBar = host.findViewById(R.id.scrollExploreSubFilters);
            assertEquals(View.VISIBLE, subBar.getVisibility());
            assertEquals("Price filter should hide for Lost & Found",
                    View.GONE, host.findViewById(R.id.btnFilterWishlist).getVisibility());

            int allLostCount = grid.getAdapter().getItemCount();
            assertTrue(allLostCount >= 2);
            RecyclerView.ViewHolder secondLostHolder = grid.findViewHolderForAdapterPosition(1);
            if (secondLostHolder != null) {
                TextView foundPriceView = secondLostHolder.itemView.findViewById(R.id.tvPostPrice);
                assertTrue("Found item card should not read as a giveaway",
                        !foundPriceView.getText().toString().contains("Miễn phí"));
            }
            FeatureUiTestSupport.capture("cluster5b-explore-lost");

            LinearLayout subContainer = host.findViewById(R.id.layoutExploreSubFilters);
            assertTrue("Lost & Found sub-filter bar must expose 3 options", subContainer.getChildCount() == 3);
            instrumentation.runOnMainSync(() -> subContainer.getChildAt(1).performClick()); // Cần tìm đồ
            instrumentation.waitForIdleSync();
            int lostOnlyCount = grid.getAdapter().getItemCount();
            assertTrue(lostOnlyCount > 0 && lostOnlyCount < allLostCount);

            // Survives rotation
            main = FeatureUiTestSupport.recreate(host);
            Activity recreated = main;
            RecyclerView recreatedGrid = recreated.findViewById(R.id.rvWishlistGrid);
            assertEquals(lostOnlyCount, recreatedGrid.getAdapter().getItemCount());
            assertEquals(View.VISIBLE, recreatedGrid.getVisibility());
            LinearLayout restoredSubFilters = recreated.findViewById(R.id.layoutExploreSubFilters);
            assertTrue(restoredSubFilters.getChildAt(1).isSelected());

            // 2. Switch to Phòng trọ: sub-filter bar shows Còn phòng / Tìm ở ghép, price label says Giá thuê
            instrumentation.runOnMainSync(() -> recreated.findViewById(R.id.chipRoom).performClick());
            instrumentation.waitForIdleSync();
            assertEquals(View.VISIBLE, recreated.findViewById(R.id.scrollExploreSubFilters).getVisibility());
            assertEquals(View.VISIBLE, recreated.findViewById(R.id.btnFilterWishlist).getVisibility());
            assertEquals("Giá thuê",
                    ((TextView) recreated.findViewById(R.id.tvPriceFilterLabel)).getText().toString());
            FeatureUiTestSupport.capture("cluster5b-explore-room");

            LinearLayout roomSubs = recreated.findViewById(R.id.layoutExploreSubFilters);
            int allRoomCount = recreatedGrid.getAdapter().getItemCount();
            instrumentation.runOnMainSync(() -> roomSubs.getChildAt(2).performClick()); // Tìm ở ghép
            instrumentation.waitForIdleSync();
            int sharedRoomCount = recreatedGrid.getAdapter().getItemCount();
            assertTrue(sharedRoomCount > 0 && sharedRoomCount < allRoomCount);

            // 3. Verify all 8 Home categories yield >= 1 matching listing in Explore
            for (Category cat : MockDataRepository.getCategories()) {
                instrumentation.runOnMainSync(() -> {
                    MockDataRepository.setPendingCategoryFilter(cat.getName());
                    ((MainActivity) recreated).selectTab(0);
                });
                instrumentation.waitForIdleSync();
                instrumentation.runOnMainSync(() -> ((MainActivity) recreated).selectTab(1));
                instrumentation.waitForIdleSync();
                assertTrue("Category '" + cat.getName() + "' must have at least 1 listing",
                        recreatedGrid.getAdapter().getItemCount() >= 1);
            }
        } finally {
            FeatureUiTestSupport.close(main);
            instrumentation.runOnMainSync(() -> MockDataRepository.setPendingCityFilter(originalCity));
        }
    }

    @Test
    public void explorePullToRefreshCompletesAndRespectsScrollOffset() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        String originalCity = MockDataRepository.getPendingCityFilter();
        Activity main = null;
        try {
            main = FeatureUiTestSupport.open(new Intent(context, MainActivity.class)
                    .putExtra("OPEN_TAB", 1));
            FeatureUiTestSupport.assertPullToRefreshScrollGuardAndCycle(
                    main, 0, R.id.swipeRefreshExplore, R.id.rvWishlistGrid);
        } finally {
            FeatureUiTestSupport.close(main);
            instrumentation.runOnMainSync(() -> MockDataRepository.setPendingCityFilter(originalCity));
        }
    }
}
