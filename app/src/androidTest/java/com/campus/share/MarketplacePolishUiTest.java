package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.EditText;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.viewpager2.widget.ViewPager2;

import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.MockDataRepository;
import com.campus.share.model.PostItem;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.google.android.material.button.MaterialButton;
import com.google.firebase.auth.FirebaseUser;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Verifies Store-ready polish on Home, Explore (WishlistFragment), and ProductDetailsActivity.
 */
@RunWith(AndroidJUnit4.class)
public class MarketplacePolishUiTest {

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @Test
    public void homeBannerHasVietnameseAccessibilityLabelAndExploreEmptyResetUsesLoopiButton() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        String originalUid = currentUid();
        String originalCity = MockDataRepository.getPendingCityFilter();
        Activity main = null;
        try {
            main = FeatureUiTestSupport.open(MainActivity.class);
            View quickPhoto = main.findViewById(R.id.btnQuickPhoto);
            assertNotNull("Home composer photo action must be present", quickPhoto);
            CharSequence photoDesc = quickPhoto.getContentDescription();
            assertNotNull("Home composer photo action must expose a Vietnamese contentDescription", photoDesc);
            assertTrue(photoDesc.toString().contains("Đăng bài"));

            MainActivity host = (MainActivity) main;
            instrumentation.runOnMainSync(() -> host.selectTab(1));
            instrumentation.waitForIdleSync();
            FeatureUiTestSupport.capture("cluster3-explore-list");

            Activity exploreHost = main;
            instrumentation.runOnMainSync(() ->
                    ((EditText) exploreHost.findViewById(R.id.etSearchWishlist))
                            .setText("tu_khoa_khong_ton_tai_999"));
            instrumentation.waitForIdleSync();
            FeatureUiTestSupport.capture("cluster3-explore-empty");

            View resetButton = main.findViewById(R.id.btnResetFilters);
            assertTrue("Explore empty-state CTA must use MaterialButton",
                    resetButton instanceof MaterialButton);
            assertTrue(resetButton.isShown());
            instrumentation.runOnMainSync(resetButton::performClick);
            instrumentation.waitForIdleSync();
            assertEquals("", ((EditText) main.findViewById(R.id.etSearchWishlist)).getText().toString());
            assertEquals(originalUid, currentUid());
        } finally {
            FeatureUiTestSupport.close(main);
            instrumentation.runOnMainSync(() -> MockDataRepository.setPendingCityFilter(originalCity));
        }
    }

    @Test
    public void productDetailsAppliesEdgeToEdgeInsetsAndHidesEmptyBottomBarOnCloudListing() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        String originalUid = currentUid();
        SharedPreferences dataPrefs = context.getSharedPreferences("campus_share_data_prefs_v5", Context.MODE_PRIVATE);
        Map<String, ?> originalDataPrefs = new HashMap<>(dataPrefs.getAll());
        PostItem localPost = new PostItem(
                "ui_cluster3_local_detail",
                "Bàn làm việc gỗ sồi 1m2 còn mới",
                "Mặt bàn dày dặn, chân sắt sơn tĩnh điện tháo lắp gọn nhẹ.",
                "450.000 đ",
                "750.000 đ",
                "Cầu Giấy, Hà Nội",
                "Vừa xong",
                "Còn hàng",
                0xFF2E7D32,
                R.drawable.figma_asset_17,
                PostItem.PostType.DO_CU,
                "0900000000",
                "Minh Anh",
                false,
                new ArrayList<>(),
                1.0f,
                true,
                12
        );
        PostItem cloudPost = new PostItem(
                "ui_cluster3_cloud_detail",
                "Tai nghe chụp tai không dây chống ồn",
                "Pin dùng tốt khoảng 20 giờ, kèm túi đựng và cáp sạc.",
                "650.000 đ",
                "",
                "Quận 1, TP.HCM",
                "10 phút trước",
                "Còn hàng",
                0xFF2E7D32,
                R.drawable.figma_asset_08,
                PostItem.PostType.DO_CU,
                "",
                "Thanh Tùng",
                false,
                new ArrayList<>(),
                0f,
                false,
                5
        );
        cloudPost.markCloudBacked("seller_uid_preview_only");

        PostItem closedCloudPost = new PostItem(
                "ui_cluster3_cloud_closed_detail",
                "Đèn bàn học chống cận đã bán",
                "Tin đã đóng không cho mở phòng trò chuyện mới.",
                "150.000 đ",
                "",
                "Cầu Giấy, Hà Nội",
                "1 giờ trước",
                "Đã bán / Đã pass",
                0xFF6A707C,
                R.drawable.figma_asset_08,
                PostItem.PostType.DO_CU,
                "",
                "Thanh Tùng",
                false,
                new ArrayList<>(),
                0f,
                false,
                3
        );
        closedCloudPost.markCloudBacked("seller_uid_preview_only");

        Activity localDetail = null;
        Activity cloudDetail = null;
        Activity closedCloudDetail = null;
        try {
            localDetail = FeatureUiTestSupport.open(new Intent(context, ProductDetailsActivity.class)
                    .putExtra("POST_ITEM", localPost));
            FeatureUiTestSupport.capture("cluster3-detail-local");
            View localToolbar = localDetail.findViewById(R.id.detailToolbar);
            View localBottomBar = localDetail.findViewById(R.id.detailBottomBar);
            assertNotNull("ProductDetailsActivity must expose detailToolbar", localToolbar);
            assertNotNull("ProductDetailsActivity must expose detailBottomBar", localBottomBar);
            assertTrue("Toolbar must absorb top status-bar inset", localToolbar.getPaddingTop() > 0);
            assertEquals(View.VISIBLE, localBottomBar.getVisibility());
            assertEquals(View.VISIBLE, localDetail.findViewById(R.id.btnGoToCart).getVisibility());
            assertEquals(View.VISIBLE, localDetail.findViewById(R.id.btnBuyNow).getVisibility());
            FeatureUiTestSupport.close(localDetail);
            localDetail = null;

            cloudDetail = FeatureUiTestSupport.open(new Intent(context, ProductDetailsActivity.class)
                    .putExtra("POST_ITEM", cloudPost));
            FeatureUiTestSupport.capture("cluster3-detail-cloud");
            View cloudBottomBar = cloudDetail.findViewById(R.id.detailBottomBar);
            assertEquals("Active cloud listing for non-owner must expose in-app chat CTA",
                    View.VISIBLE, cloudBottomBar.getVisibility());
            assertEquals("Cloud listing must hide public phone call button",
                    View.GONE, cloudDetail.findViewById(R.id.btnGoToCart).getVisibility());
            assertEquals("Cloud listing must hide call/chat spacer when call is hidden",
                    View.GONE, cloudDetail.findViewById(R.id.spaceBottomBarGap).getVisibility());
            assertEquals(View.VISIBLE, cloudDetail.findViewById(R.id.btnBuyNow).getVisibility());
            if (originalUid.isEmpty()) {
                onView(withText("Nhắn hỏi mua")).perform(click());
                onView(withText("Đăng nhập để nhắn tin")).inRoot(isDialog()).check(matches(isDisplayed()));
                onView(withText("Để sau")).inRoot(isDialog()).perform(click());
            }
            FeatureUiTestSupport.close(cloudDetail);
            cloudDetail = null;

            closedCloudDetail = FeatureUiTestSupport.open(new Intent(context, ProductDetailsActivity.class)
                    .putExtra("POST_ITEM", closedCloudPost));
            assertEquals("Closed cloud listing without direct phone/chat actions must hide empty bottom bar",
                    View.GONE, closedCloudDetail.findViewById(R.id.detailBottomBar).getVisibility());
            assertEquals(originalUid, currentUid());
        } finally {
            FeatureUiTestSupport.close(closedCloudDetail);
            FeatureUiTestSupport.close(cloudDetail);
            FeatureUiTestSupport.close(localDetail);
            FeatureUiTestSupport.restorePreferences("campus_share_data_prefs_v5", originalDataPrefs);
            instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        }
    }

    private String currentUid() {
        FirebaseUser user = new FirebaseAuthGateway(context).getCurrentUser();
        return user == null ? "" : user.getUid();
    }
}
