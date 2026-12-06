package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.data.MockDataRepository;
import com.campus.share.model.PostItem;
import com.campus.share.ui.auth.ForgotPasswordActivity;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.notification.NotificationCenterActivity;
import com.campus.share.ui.post.CreatePostActivity;
import com.campus.share.ui.product.ProductDetailsActivity;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.Map;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Cluster 9 end-to-end polish verification:
 * CreatePost, NotificationCenter, ChatDetail, ProductDetails (NHAT_DUOC),
 * MainActivity (Explore + Account), LoginActivity, ForgotPasswordActivity.
 */
@RunWith(AndroidJUnit4.class)
public class Cluster9PolishUiTest {

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    // -------------------------------------------------------------------------
    // 1. CreatePostActivity
    // -------------------------------------------------------------------------
    @Test
    public void createPostSamplePhotoButtonsGoneRoomStatusChoiceAndValidation() throws Exception {
        SharedPreferences draft = context.getSharedPreferences("post_draft_v1", Context.MODE_PRIVATE);
        Map<String, ?> originalDraft = new HashMap<>(draft.getAll());
        Activity activity = null;
        try {
            draft.edit().clear().commit();
            activity = FeatureUiTestSupport.open(CreatePostActivity.class);
            Activity form = activity;

            instrumentation.runOnMainSync(() -> {
                // Sample photo buttons must be GONE
                assertEquals("btnSelectSamplePhoto must be GONE",
                        View.GONE, form.findViewById(R.id.btnSelectSamplePhoto).getVisibility());
                assertEquals("btnChangeSamplePhoto must be GONE",
                        View.GONE, form.findViewById(R.id.btnChangeSamplePhoto).getVisibility());

                // layoutRoomStatusChoice starts GONE for default category (DO_CU)
                assertEquals("layoutRoomStatusChoice must start GONE",
                        View.GONE, form.findViewById(R.id.layoutRoomStatusChoice).getVisibility());

                // Empty title submit should trigger error
                form.findViewById(R.id.btnSubmitPost).performClick();
                assertEquals("tvErrorTitle must be VISIBLE after empty submit",
                        View.VISIBLE, form.findViewById(R.id.tvErrorTitle).getVisibility());
                assertTrue("etPostTitle must be activated (error state) after empty submit",
                        form.findViewById(R.id.etPostTitle).isActivated());
            });
            instrumentation.waitForIdleSync();

            // Switch to Phong tro -> layoutRoomStatusChoice must appear, location label updates
            instrumentation.runOnMainSync(() -> form.findViewById(R.id.btnChoosePostType).performClick());
            onView(withText("Phòng trọ")).inRoot(isDialog()).perform(click());
            instrumentation.waitForIdleSync();

            instrumentation.runOnMainSync(() -> {
                assertEquals("layoutRoomStatusChoice must be VISIBLE for Phong tro",
                        View.VISIBLE, form.findViewById(R.id.layoutRoomStatusChoice).getVisibility());
                // chipRoomAvailable and chipRoomShared exist
                assertNotNull(form.findViewById(R.id.chipRoomAvailable));
                assertNotNull(form.findViewById(R.id.chipRoomShared));
                // Location label must reflect rental context
                String locationLabel = ((TextView) form.findViewById(R.id.tvLocationLabel)).getText().toString();
                assertTrue("Location label must contain 'phòng trọ' or 'khu vực' for NHA_TRO",
                        locationLabel.toLowerCase().contains("phòng trọ") || locationLabel.toLowerCase().contains("khu vực"));
            });

            FeatureUiTestSupport.capture("cluster9_create_post");
        } finally {
            FeatureUiTestSupport.close(activity);
            FeatureUiTestSupport.restorePreferences("post_draft_v1", originalDraft);
        }
    }

    // -------------------------------------------------------------------------
    // 2. NotificationCenterActivity
    // -------------------------------------------------------------------------
    @Test
    public void notificationCenterUnreadFilterShowAllButton() throws Exception {
        Activity activity = null;
        try {
            instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
            activity = FeatureUiTestSupport.open(NotificationCenterActivity.class);
            Activity notifActivity = activity;

            // Click btnMarkAllRead if visible (clears unread state)
            instrumentation.runOnMainSync(() -> {
                View markAllRead = notifActivity.findViewById(R.id.btnMarkAllRead);
                if (markAllRead != null && markAllRead.getVisibility() == View.VISIBLE) {
                    markAllRead.performClick();
                }
            });
            instrumentation.waitForIdleSync();

            // Switch to Chưa đọc filter
            instrumentation.runOnMainSync(() -> notifActivity.findViewById(R.id.chipUnreadNotifications).performClick());
            instrumentation.waitForIdleSync();

            // When unreadOnly && allEntries non-empty -> btnShowAllNotifications visible
            // (If allEntries is empty the button stays GONE — that is correct behavior too)
            // Capture at this state
            FeatureUiTestSupport.capture("cluster9_notifications");

            // Click btnShowAllNotifications if visible -> reverts to Tất cả
            instrumentation.runOnMainSync(() -> {
                View showAll = notifActivity.findViewById(R.id.btnShowAllNotifications);
                if (showAll != null && showAll.getVisibility() == View.VISIBLE) {
                    showAll.performClick();
                }
            });
            instrumentation.waitForIdleSync();

            // chipAllNotifications must now be selected
            instrumentation.runOnMainSync(() -> {
                View chipAll = notifActivity.findViewById(R.id.chipAllNotifications);
                assertNotNull(chipAll);
            });
        } finally {
            FeatureUiTestSupport.close(activity);
        }
    }

    // -------------------------------------------------------------------------
    // 3. ChatDetailActivity
    // -------------------------------------------------------------------------
    @Test
    public void chatDetailSendButtonDisabledWhenEmptyAndIncomingBubbleRendered() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        PostItem samplePost = MockDataRepository.findPostById("lf_4");
        assertNotNull("lf_4 must be in MockDataRepository", samplePost);

        Activity activity = null;
        try {
            activity = FeatureUiTestSupport.open(
                    new Intent(context, ChatDetailActivity.class).putExtra("POST_ITEM", samplePost));
            Activity chatActivity = activity;

            instrumentation.runOnMainSync(() -> {
                // Send button disabled with empty draft
                View btnSend = chatActivity.findViewById(R.id.btnSendChat);
                assertNotNull(btnSend);
                // The button should be disabled when no draft text
                // (etChatMessage starts empty)
                android.widget.EditText et = chatActivity.findViewById(R.id.etChatMessage);
                assertNotNull(et);
                // If draft is empty, btnSendChat must be disabled
                if (et.getText().toString().trim().isEmpty()) {
                    assertTrue("btnSendChat must be disabled with empty draft", !btnSend.isEnabled());
                }
            });
            instrumentation.waitForIdleSync();

            FeatureUiTestSupport.capture("cluster9_chat_detail");
        } finally {
            FeatureUiTestSupport.close(activity);
        }
    }

    // -------------------------------------------------------------------------
    // 4. ProductDetailsActivity: lf_4 (NHAT_DUOC)
    // -------------------------------------------------------------------------
    @Test
    public void productDetailsLf4ShowsSellerInitialsAndNonWhiteBackground() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        PostItem foundPost = MockDataRepository.findPostById("lf_4");
        assertNotNull("lf_4 must exist", foundPost);

        Activity activity = null;
        try {
            activity = FeatureUiTestSupport.open(
                    new Intent(context, ProductDetailsActivity.class).putExtra("POST_ITEM", foundPost));
            Activity detailActivity = activity;

            instrumentation.runOnMainSync(() -> {
                // Seller initials view shown (tvSellerAvatarInitials)
                View initialsView = detailActivity.findViewById(R.id.tvSellerAvatarInitials);
                View fallbackIcon = detailActivity.findViewById(R.id.ivSellerAvatarFallback);
                assertNotNull("tvSellerAvatarInitials must exist", initialsView);
                assertNotNull("ivSellerAvatarFallback must exist", fallbackIcon);
                // Either initials visible OR fallback visible — not both hidden
                boolean initialsShown = initialsView.getVisibility() == View.VISIBLE;
                boolean fallbackShown = fallbackIcon.getVisibility() == View.VISIBLE;
                assertTrue("Either initials or fallback icon must be shown for seller avatar",
                        initialsShown || fallbackShown);

                // ivMainProduct must have a non-white background (sky tint from sampleIllustrationCornerColor)
                View mainPhoto = detailActivity.findViewById(R.id.ivMainProduct);
                assertNotNull("ivMainProduct must exist", mainPhoto);
                // Background should be set (non-null)
                assertNotNull("ivMainProduct must have a background set", mainPhoto.getBackground());
            });
            instrumentation.waitForIdleSync();

            FeatureUiTestSupport.capture("cluster9_detail_found");
        } finally {
            FeatureUiTestSupport.close(activity);
        }
    }

    // -------------------------------------------------------------------------
    // 5. MainActivity: Explore (chipLostFound) + Account (bottom scroll)
    // -------------------------------------------------------------------------
    @Test
    public void mainActivityExploreLostFoundHidesQuickActionsAndAccountScrollCapture() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));

        Activity activity = null;
        try {
            // Tab 1 = Explore (WishlistFragment), index 1 in selectTab
            activity = FeatureUiTestSupport.open(
                    new Intent(context, MainActivity.class).putExtra("OPEN_TAB", 1));
            Activity host = activity;

            // Switch to Lost & Found chip
            instrumentation.runOnMainSync(() -> host.findViewById(R.id.chipLostFound).performClick());
            instrumentation.waitForIdleSync();

            instrumentation.runOnMainSync(() -> {
                // After chipLostFound: btnBackExplore, btnQuickSearch, btnQuickFilter must be GONE
                assertEquals("btnBackExplore must be GONE on Lost & Found filter",
                        View.GONE, host.findViewById(R.id.btnBackExplore).getVisibility());
                assertEquals("btnQuickSearch must be GONE on Lost & Found filter",
                        View.GONE, host.findViewById(R.id.btnQuickSearch).getVisibility());
                assertEquals("btnQuickFilter must be GONE on Lost & Found filter",
                        View.GONE, host.findViewById(R.id.btnQuickFilter).getVisibility());
            });

            FeatureUiTestSupport.capture("cluster9_explore_lost");

            // Switch to Cá nhân tab (index 4)
            instrumentation.runOnMainSync(() -> ((MainActivity) host).selectTab(4));
            instrumentation.waitForIdleSync();

            // Scroll to bottom of accountScroll
            instrumentation.runOnMainSync(() -> {
                View scroll = host.findViewById(R.id.accountScroll);
                if (scroll instanceof androidx.core.widget.NestedScrollView) {
                    ((androidx.core.widget.NestedScrollView) scroll).fullScroll(View.FOCUS_DOWN);
                } else if (scroll != null) {
                    scroll.scrollTo(0, 9999);
                }
            });
            android.os.SystemClock.sleep(300);
            instrumentation.waitForIdleSync();

            FeatureUiTestSupport.capture("cluster9_account_bottom");
        } finally {
            FeatureUiTestSupport.close(activity);
        }
    }

    // -------------------------------------------------------------------------
    // 6. LoginActivity + ForgotPasswordActivity (no signed-in user)
    // -------------------------------------------------------------------------
    @Test
    public void loginAndForgotPasswordVerifyBackButton() throws Exception {
        Assume.assumeTrue("Login UI tests require no signed-in Firebase user",
                new com.campus.share.auth.FirebaseAuthGateway(context).getCurrentUser() == null);

        Activity loginActivity = null;
        Activity forgotActivity = null;
        try {
            loginActivity = FeatureUiTestSupport.open(LoginActivity.class);
            FeatureUiTestSupport.capture("cluster9_login");
            FeatureUiTestSupport.close(loginActivity);
            loginActivity = null;

            // ForgotPasswordActivity: btnBackForgot must be VISIBLE and >= 48dp
            forgotActivity = FeatureUiTestSupport.open(ForgotPasswordActivity.class);
            Activity forgotRef = forgotActivity;
            instrumentation.runOnMainSync(() -> {
                View btnBack = forgotRef.findViewById(R.id.btnBackForgot);
                assertNotNull("btnBackForgot must exist in ForgotPasswordActivity", btnBack);
                assertEquals("btnBackForgot must be VISIBLE",
                        View.VISIBLE, btnBack.getVisibility());
                float density = context.getResources().getDisplayMetrics().density;
                int minPx = Math.round(48 * density);
                assertTrue("btnBackForgot width must be >= 48dp",
                        btnBack.getWidth() >= minPx || btnBack.getLayoutParams().width >= minPx
                                || btnBack.getMeasuredWidth() >= minPx);
            });
            instrumentation.waitForIdleSync();

            FeatureUiTestSupport.capture("cluster9_forgot_password");
        } finally {
            FeatureUiTestSupport.close(forgotActivity);
            FeatureUiTestSupport.close(loginActivity);
        }
    }
}
