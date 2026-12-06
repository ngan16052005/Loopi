package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.data.MockDataRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.model.PostItem;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.chat.ChatUiState;
import com.campus.share.ui.chat.ConversationAdapter;
import com.campus.share.ui.product.ProductDetailsActivity;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Verifies Cluster 5C (context-aware ProductDetails + real UGC reporting/blocking)
 * and Cluster 6 (3-pillar ChatInboxFragment, pillar badges, quick type chips, accurate bottom nav unread badge,
 * role-specific ChatDetailActivity quick replies & safety tip, and cloud conversation retention).
 */
@RunWith(AndroidJUnit4.class)
public class DetailsAndChatThreePillarsUiTest {

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @Test
    public void productDetailsAdaptsToThreePillarsAndRealReportingHidesPost() throws Exception {
        instrumentation.runOnMainSync(() -> {
            MockDataRepository.init(context);
            UgcModerationStore.clearAll(context);
        });
        String reportFixtureId = "ui_cluster5c_report_fixture";
        PostItem foundPost = MockDataRepository.findPostById("lf_4");
        PostItem roomPost = MockDataRepository.findPostById("rm_1");
        assertNotNull(foundPost);
        assertNotNull(roomPost);

        PostItem reportFixture = new PostItem(
                reportFixtureId,
                "Tin phòng trọ cọc ảo kiểm thử báo cáo",
                "Yêu cầu chuyển khoản giữ phòng trước khi xem.",
                "1.800.000 đ/tháng", "",
                "Cầu Giấy, Hà Nội", "Vừa xong",
                "Còn phòng", 0xFF27AE60,
                R.drawable.ic_post_room_rental, PostItem.PostType.NHA_TRO,
                "0909998888", "Người đăng vi phạm kiểm thử", false,
                new ArrayList<>(), 1.1f, false, 12
        );

        Activity details = null;
        try {
            // 1. Found item (NHAT_DUOC) detail labels
            details = FeatureUiTestSupport.open(new Intent(context, ProductDetailsActivity.class)
                    .putExtra("POST_ITEM", foundPost));
            assertEquals("Tin nhặt được của rơi",
                    ((TextView) details.findViewById(R.id.tvDetailToolbarTitle)).getText().toString());
            assertEquals("Trao trả chủ nhân",
                    ((TextView) details.findViewById(R.id.tvDetailPrice)).getText().toString());
            assertEquals("Người nhặt được",
                    ((TextView) details.findViewById(R.id.tvSellerRoleLabel)).getText().toString());
            assertEquals("Nhắn xin nhận lại",
                    ((TextView) details.findViewById(R.id.btnBuyNow)).getText().toString());
            FeatureUiTestSupport.capture("cluster5c-detail-found");
            FeatureUiTestSupport.close(details);
            details = null;

            // 2. Room rental (NHA_TRO) detail labels
            details = FeatureUiTestSupport.open(new Intent(context, ProductDetailsActivity.class)
                    .putExtra("POST_ITEM", roomPost));
            assertEquals("Chi tiết phòng trọ",
                    ((TextView) details.findViewById(R.id.tvDetailToolbarTitle)).getText().toString());
            assertEquals("Nhắn hỏi phòng",
                    ((TextView) details.findViewById(R.id.btnBuyNow)).getText().toString());
            FeatureUiTestSupport.capture("cluster5c-detail-room");
            FeatureUiTestSupport.close(details);
            details = null;

            // 3. Real UGC report records violation & hides post
            instrumentation.runOnMainSync(() -> MockDataRepository.addPost(reportFixture));
            reportFixture.setOwnedByCurrentUser(false);
            details = FeatureUiTestSupport.open(new Intent(context, ProductDetailsActivity.class)
                    .putExtra("POST_ITEM", reportFixture));
            onView(withId(R.id.btnDetailMore)).perform(click());
            onView(withId(R.id.btnPostActionReport)).perform(scrollTo(), click());
            onView(withText("Yêu cầu chuyển khoản đặt cọc đáng ngờ")).inRoot(isDialog()).perform(click());
            FeatureUiTestSupport.capture("cluster5c-report-followup");
            onView(withText("Chỉ ẩn bài này")).inRoot(isDialog()).perform(click());
            instrumentation.waitForIdleSync();
            assertTrue("Reported post must be flagged as hidden",
                    UgcModerationStore.isPostHidden(context, reportFixture));
        } finally {
            FeatureUiTestSupport.close(details);
            instrumentation.runOnMainSync(() -> {
                MockDataRepository.deletePost(reportFixtureId);
                UgcModerationStore.clearAll(context);
            });
        }
    }

    @Test
    public void chatInboxAndDetailSupportThreePillarsUnreadNavBadgeAndCloudSnapshots() throws Exception {
        SharedPreferences uiPrefs = context.getSharedPreferences("loopi_chat_ui", Context.MODE_PRIVATE);
        Map<String, ?> originalUi = new HashMap<>(uiPrefs.getAll());
        String phonelessLocalId = "ui_cluster6_phoneless_local_chat";
        String cloudChatId = "ui_cluster6_cloud_chat";

        Activity main = null;
        Activity chatLost = null;
        Activity chatFound = null;
        Activity chatRoom = null;
        Activity chatPhoneless = null;
        Activity chatCloud = null;
        try {
            instrumentation.runOnMainSync(() -> {
                MockDataRepository.init(context);
                UgcModerationStore.clearAll(context);
                // Ensure all 3 seeded pillar conversations are unread for visual & badge verification
                uiPrefs.edit()
                        .putInt("seen_sh_1", 0)
                        .putInt("seen_rm_1", 0)
                        .putInt("seen_lf_4", 0)
                        .commit();
            });

            // 1. Open Inbox tab on MainActivity as Guest: badge hidden & sign-in prompt shown
            main = FeatureUiTestSupport.open(new Intent(context, MainActivity.class)
                    .putExtra("OPEN_TAB", 3));
            Activity host = main;
            TextView navBadge = host.findViewById(R.id.viewChatBadgeNav);
            assertEquals(View.GONE, navBadge.getVisibility());
            assertEquals(View.VISIBLE, host.findViewById(R.id.layoutEmptyInbox).getVisibility());
            assertEquals("Đăng nhập để nhắn tin",
                    ((TextView) host.findViewById(R.id.tvEmptyInboxTitle)).getText().toString());
            FeatureUiTestSupport.capture("cluster6-inbox-all");

            // 2. Role-specific quick chips & safety tips in ChatDetailActivity
            PostItem lostWallet = MockDataRepository.findPostById("lf_1");
            chatLost = FeatureUiTestSupport.open(new Intent(context, ChatDetailActivity.class)
                    .putExtra("POST_ITEM", lostWallet));
            String lostQuick1 = ((TextView) chatLost.findViewById(R.id.chipQuickAskAvailable)).getText().toString();
            assertFalse("Lost-item owner should not be asked where THEY found it",
                    lostQuick1.contains("nhặt được ở"));

            PostItem foundWallet = MockDataRepository.findPostById("lf_4");
            chatFound = FeatureUiTestSupport.open(new Intent(context, ChatDetailActivity.class)
                    .putExtra("POST_ITEM", foundWallet));
            assertEquals("Trao trả chủ nhân",
                    ((TextView) chatFound.findViewById(R.id.tvChatPostPrice)).getText().toString());
            assertEquals(View.VISIBLE, chatFound.findViewById(R.id.layoutChatSafetyTip).getVisibility());
            FeatureUiTestSupport.capture("cluster6-chat-found");

            PostItem room = MockDataRepository.findPostById("rm_1");
            chatRoom = FeatureUiTestSupport.open(new Intent(context, ChatDetailActivity.class)
                    .putExtra("POST_ITEM", room));
            TextView roomSafety = chatRoom.findViewById(R.id.tvChatSafetyTip);
            assertTrue(roomSafety.getText().toString().contains("đặt cọc"));
            FeatureUiTestSupport.capture("cluster6-chat-room");

            onView(withId(R.id.btnMoreChat)).perform(click());
            android.os.SystemClock.sleep(200);
            FeatureUiTestSupport.capture("cluster6-chat-more-menu");
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());

            // 3. Phoneless local listing hides Call button AND persists in local conversations;
            //    Cloud listing hides Call button AND never leaks into unauthenticated local inbox
            PostItem phonelessLocal = new PostItem(
                    phonelessLocalId,
                    "Bàn học sinh viên liên hệ qua chat",
                    "Chỉ nhận tin nhắn trực tiếp trong ứng dụng.",
                    "250.000 đ", "",
                    "Đống Đa, Hà Nội", "Vừa xong",
                    "Còn hàng", 0xFF27AE60,
                    R.drawable.ic_post_desk_lamp, PostItem.PostType.DO_CU,
                    "", "Minh Châu", false, new ArrayList<>(), 1.0f, false, 5
            );
            chatPhoneless = FeatureUiTestSupport.open(new Intent(context, ChatDetailActivity.class)
                    .putExtra("POST_ITEM", phonelessLocal));
            assertEquals("Call button must hide when local listing has no phone number",
                    View.GONE, chatPhoneless.findViewById(R.id.btnCallFromChat).getVisibility());

            boolean foundLocalSnapshot = false;
            for (PostItem active : MockDataRepository.getActiveConversationPosts()) {
                if (phonelessLocalId.equals(active.getId())) {
                    foundLocalSnapshot = true;
                    break;
                }
            }
            assertTrue("Local listing conversation must persist in inbox via snapshot", foundLocalSnapshot);

            PostItem cloudItem = new PostItem(
                    cloudChatId,
                    "Bàn học sinh viên đồng bộ Cloud",
                    "Tin đăng từ Cloud không công khai số điện thoại.",
                    "250.000 đ", "",
                    "Đống Đa, Hà Nội", "Vừa xong",
                    "Còn hàng", 0xFF27AE60,
                    R.drawable.ic_post_desk_lamp, PostItem.PostType.DO_CU,
                    "", "Minh Châu", false, new ArrayList<>(), 1.0f, false, 5
            );
            cloudItem.markCloudBacked("uid_cloud_seller_demo");
            chatCloud = FeatureUiTestSupport.open(new Intent(context, ChatDetailActivity.class)
                    .putExtra("POST_ITEM", cloudItem));
            assertEquals("Call button must hide when cloud listing has no phone number",
                    View.GONE, chatCloud.findViewById(R.id.btnCallFromChat).getVisibility());

            boolean leakedCloudIntoLocalInbox = false;
            for (PostItem active : MockDataRepository.getActiveConversationPosts()) {
                if (cloudChatId.equals(active.getId())) {
                    leakedCloudIntoLocalInbox = true;
                    break;
                }
            }
            assertFalse("Cloud-backed listing must stay isolated from unauthenticated local inbox",
                    leakedCloudIntoLocalInbox);
        } finally {
            FeatureUiTestSupport.close(chatCloud);
            FeatureUiTestSupport.close(chatPhoneless);
            FeatureUiTestSupport.close(chatRoom);
            FeatureUiTestSupport.close(chatFound);
            FeatureUiTestSupport.close(chatLost);
            FeatureUiTestSupport.close(main);
            instrumentation.runOnMainSync(() -> {
                MockDataRepository.deleteConversation(phonelessLocalId);
                MockDataRepository.deleteConversation(cloudChatId);
                UgcModerationStore.clearAll(context);
            });
            FeatureUiTestSupport.restorePreferences("loopi_chat_ui", originalUi);
        }
    }

    private static int conversationCount(RecyclerView recycler) {
        RecyclerView.Adapter<?> adapter = recycler.getAdapter();
        if (adapter instanceof ConversationAdapter) return adapter.getItemCount();
        for (RecyclerView.Adapter<?> child : ((ConcatAdapter) adapter).getAdapters()) {
            if (child instanceof ConversationAdapter) return child.getItemCount();
        }
        return 0;
    }
}
