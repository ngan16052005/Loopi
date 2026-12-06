package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import androidx.test.espresso.Espresso;
import androidx.test.espresso.action.ViewActions;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.MockDataRepository;
import com.campus.share.model.MarketplaceOrderEvent;
import com.campus.share.model.PostItem;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.utils.MarketplaceOrderCodec;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * End-to-end UI verification for Phương án 1: Facebook Marketplace-style P2P Order / Offer Flow
 * across ProductDetailsActivity, MarketplaceOrderBottomSheet, ChatDetailActivity (buyer & seller),
 * and SettingFragment ("Đơn mua & đơn bán").
 */
@RunWith(AndroidJUnit4.class)
public class P2pOrderFlowUiTest {

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @Before
    public void setUp() {
        MockDataRepository.init(context);
    }

    @Test
    public void productDetailsShowsMakeOfferForSecondHandAndGiveawayOnly() throws Exception {
        PostItem secondHand = new PostItem(
                "p2p_ui_docu",
                "Tai nghe Sony WH-1000XM4 fullbox",
                "Dùng giữ kỹ, pin trâu, còn đầy đủ hộp và dây.",
                "3.200.000 đ",
                "4.500.000 đ",
                "Cầu Giấy, Hà Nội",
                "1 giờ trước",
                "Còn hàng",
                0xFF1877F2,
                R.drawable.figma_asset_17,
                PostItem.PostType.DO_CU,
                "0901234567",
                "Minh Khoa"
        );
        PostItem giveaway = new PostItem(
                "p2p_ui_tangdo",
                "Tặng giá sách gỗ nhỏ gọn 3 tầng",
                "Mình chuyển trọ nên tặng lại cho bạn nào cần.",
                "Miễn phí 0đ",
                "",
                "Thanh Xuân, Hà Nội",
                "2 giờ trước",
                "Đang tặng",
                0xFF1877F2,
                R.drawable.ic_post_desk_lamp,
                PostItem.PostType.TANG_DO,
                "0912345678",
                "Lan Anh"
        );
        PostItem roomPost = new PostItem(
                "p2p_ui_nhatro",
                "Phòng trọ ban công thoáng gần ĐHQG",
                "Phòng 25m2 có điều hòa, nóng lạnh, giờ giấc tự do.",
                "3.500.000 đ/tháng",
                "",
                "Cầu Giấy, Hà Nội",
                "3 giờ trước",
                "Còn phòng",
                0xFF1877F2,
                R.drawable.ic_post_desk_lamp,
                PostItem.PostType.NHA_TRO,
                "0988777666",
                "Chú Hùng"
        );

        Activity docuActivity = null;
        Activity giveawayActivity = null;
        Activity roomActivity = null;
        try {
            docuActivity = FeatureUiTestSupport.open(
                    new Intent(context, ProductDetailsActivity.class).putExtra("POST_ITEM", secondHand));
            Activity a1 = docuActivity;
            instrumentation.runOnMainSync(() -> {
                View btnMakeOffer = a1.findViewById(R.id.btnMakeOffer);
                assertNotNull(btnMakeOffer);
                assertEquals(View.VISIBLE, btnMakeOffer.getVisibility());
                assertEquals("Đặt mua", ((TextView) btnMakeOffer).getText().toString());
                assertEquals(View.VISIBLE, a1.findViewById(R.id.btnBuyNow).getVisibility());
                assertEquals("Nhắn hỏi mua", ((TextView) a1.findViewById(R.id.btnBuyNow)).getText().toString());
            });
            SystemClock.sleep(300);
            FeatureUiTestSupport.capture("p2p-detail-bar");

            // Guest click on Đặt mua should open sign-in prompt when not signed in
            if (new FirebaseAuthGateway(context).getCurrentUser() == null) {
                onView(withId(R.id.btnMakeOffer)).perform(click());
                instrumentation.waitForIdleSync();
                onView(withText("Đăng nhập để đặt mua")).inRoot(isDialog()).check(matches(isDisplayed()));
                onView(withText("Để sau")).inRoot(isDialog()).perform(click());
                instrumentation.waitForIdleSync();
            }
            FeatureUiTestSupport.close(docuActivity);
            docuActivity = null;

            giveawayActivity = FeatureUiTestSupport.open(
                    new Intent(context, ProductDetailsActivity.class).putExtra("POST_ITEM", giveaway));
            Activity a2 = giveawayActivity;
            instrumentation.runOnMainSync(() -> {
                View btnMakeOffer = a2.findViewById(R.id.btnMakeOffer);
                assertEquals(View.VISIBLE, btnMakeOffer.getVisibility());
                assertEquals("Xin nhận", ((TextView) btnMakeOffer).getText().toString());
            });
            FeatureUiTestSupport.close(giveawayActivity);
            giveawayActivity = null;

            roomActivity = FeatureUiTestSupport.open(
                    new Intent(context, ProductDetailsActivity.class).putExtra("POST_ITEM", roomPost));
            Activity a3 = roomActivity;
            instrumentation.runOnMainSync(() -> assertEquals(
                    "NHA_TRO must not show Đặt mua button",
                    View.GONE, a3.findViewById(R.id.btnMakeOffer).getVisibility()));
        } finally {
            FeatureUiTestSupport.close(roomActivity);
            FeatureUiTestSupport.close(giveawayActivity);
            FeatureUiTestSupport.close(docuActivity);
        }
    }

    @Test
    public void chatDetailBuyerOfferSheetAndCancelFlow() throws Exception {
        String uniqueId = "p2p_buyer_" + System.currentTimeMillis();
        PostItem post = new PostItem(
                uniqueId,
                "Giày sneaker cổ cao size 41 ít đi",
                "Đế còn nguyên, mới đi 2 lần.",
                "650.000 đ",
                "950.000 đ",
                "Cầu Giấy, Hà Nội",
                "3 giờ trước",
                "Còn hàng",
                0xFF1877F2,
                R.drawable.figma_asset_24,
                PostItem.PostType.DO_CU,
                "0909888777",
                "Hoàng Nam"
        );

        Activity chat = null;
        try {
            chat = FeatureUiTestSupport.open(
                    new Intent(context, ChatDetailActivity.class).putExtra("POST_ITEM", post));
            Activity c = chat;
            instrumentation.runOnMainSync(() -> {
                View btnOffer = c.findViewById(R.id.btnChatMakeOffer);
                assertEquals(View.VISIBLE, btnOffer.getVisibility());
                assertEquals("Đặt mua", ((TextView) btnOffer).getText().toString());
                assertEquals(View.GONE, c.findViewById(R.id.cardActiveOrderBanner).getVisibility());
            });

            // Open Facebook Marketplace Offer BottomSheet
            onView(withId(R.id.btnChatMakeOffer)).perform(click());
            instrumentation.waitForIdleSync();
            SystemClock.sleep(350);

            onView(withId(R.id.tvOfferSheetTitle)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withId(R.id.chipOfferMinus5)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.chipDeliveryCod)).inRoot(isDialog()).perform(click());
            SystemClock.sleep(250);
            FeatureUiTestSupport.capture("p2p-offer-sheet");

            // Submit offer -> Order Card + Live Banner appear in Chat
            onView(withId(R.id.btnSubmitOffer)).inRoot(isDialog()).perform(click());
            instrumentation.waitForIdleSync();
            SystemClock.sleep(400);

            instrumentation.runOnMainSync(() -> {
                assertEquals("Active order banner must be visible",
                        View.VISIBLE, c.findViewById(R.id.cardActiveOrderBanner).getVisibility());
                assertEquals("Inline Đặt mua pill hides while active order exists",
                        View.GONE, c.findViewById(R.id.btnChatMakeOffer).getVisibility());
            });
            onView(withText("Bạn đã gửi đề nghị đặt mua")).check(matches(isDisplayed()));
            onView(withText("Hủy đề nghị")).check(matches(isDisplayed()));
            FeatureUiTestSupport.capture("p2p-chat-order-buyer");

            // Cancel offer -> Transitions to Đã hủy and restores Gửi đề nghị mới
            onView(withText("Hủy đề nghị")).perform(click());
            instrumentation.waitForIdleSync();
            onView(withText("Xác nhận hủy")).inRoot(isDialog()).perform(click());
            instrumentation.waitForIdleSync();
            SystemClock.sleep(300);

            onView(withText("Gửi đề nghị mới")).check(matches(isDisplayed()));
            instrumentation.runOnMainSync(() ->
                    assertEquals(View.VISIBLE, c.findViewById(R.id.btnChatMakeOffer).getVisibility()));
        } finally {
            FeatureUiTestSupport.close(chat);
        }
    }

    @Test
    public void chatDetailSellerAcceptAndCompleteOrderFlow() throws Exception {
        String uniqueId = "p2p_seller_" + System.currentTimeMillis();
        PostItem ownedPost = new PostItem(
                uniqueId,
                "Bàn làm việc gỗ sồi 1m2 kèm đèn học",
                "Còn mới 95%, chắc chắn.",
                "480.000 đ",
                "750.000 đ",
                "Thanh Xuân, Hà Nội",
                "2 giờ trước",
                "Còn hàng",
                0xFF1877F2,
                R.drawable.ic_post_desk_lamp,
                PostItem.PostType.DO_CU,
                "0911222333",
                "Khách mua Minh Anh",
                true
        );

        String proposePayload = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                MarketplaceOrderEvent.Action.PROPOSE,
                "LP88412",
                "460.000 đ",
                MarketplaceOrderEvent.DeliveryMethod.DIRECT_MEETUP,
                "Thanh Xuân, Hà Nội",
                "Chiều 17h mình qua xem và lấy trực tiếp nhé"
        ));

        Activity chat = null;
        try {
            Intent intent = new Intent(context, ChatDetailActivity.class)
                    .putExtra("POST_ITEM", ownedPost)
                    .putExtra(ChatDetailActivity.EXTRA_PENDING_ORDER_PAYLOAD, proposePayload);
            chat = FeatureUiTestSupport.open(intent);
            SystemClock.sleep(400);

            // Seller sees Accept + Decline on card and Chốt đơn on banner
            onView(withText("Xác nhận chốt đơn")).check(matches(isDisplayed()));
            onView(withText("Từ chối")).check(matches(isDisplayed()));
            onView(withText("Chốt đơn")).check(matches(isDisplayed()));
            FeatureUiTestSupport.capture("p2p-chat-order-seller");

            // Seller clicks Accept -> dismiss optional mark-sold dialog -> Hoàn tất giao dịch appears
            onView(withText("Xác nhận chốt đơn")).perform(click());
            instrumentation.waitForIdleSync();
            SystemClock.sleep(250);
            onView(withText("Giữ nguyên tin")).inRoot(isDialog()).perform(click());
            instrumentation.waitForIdleSync();
            SystemClock.sleep(350);

            onView(withText("Hoàn tất giao dịch")).check(matches(isDisplayed()));

            // Seller clicks Hoàn tất giao dịch -> confirm -> dismiss mark-sold -> Đánh giá uy tín appears
            onView(withText("Hoàn tất giao dịch")).perform(click());
            instrumentation.waitForIdleSync();
            onView(withText("Hoàn tất")).inRoot(isDialog()).perform(click());
            instrumentation.waitForIdleSync();
            SystemClock.sleep(250);
            onView(withText("Giữ nguyên tin")).inRoot(isDialog()).perform(click());
            instrumentation.waitForIdleSync();
            SystemClock.sleep(350);

            onView(withText("Đánh giá uy tín")).check(matches(isDisplayed()));
            FeatureUiTestSupport.capture("p2p-chat-order-completed");
        } finally {
            FeatureUiTestSupport.close(chat);
        }
    }

    @Test
    public void accountShowsMyOrdersRowAndGuestGate() throws Exception {
        Activity main = null;
        try {
            main = FeatureUiTestSupport.open(new Intent(context, MainActivity.class)
                    .putExtra("OPEN_TAB", 4));
            SystemClock.sleep(500);

            onView(withId(R.id.menuMyOrders)).perform(scrollTo());
            onView(withText("Đơn mua & đơn bán")).check(matches(isDisplayed()));
            SystemClock.sleep(250);
            FeatureUiTestSupport.capture("p2p-account-orders");

            if (new FirebaseAuthGateway(context).getCurrentUser() == null) {
                onView(withId(R.id.menuMyOrders)).perform(click());
                instrumentation.waitForIdleSync();
                onView(withText("Đăng nhập để xem đơn hàng")).inRoot(isDialog()).check(matches(isDisplayed()));
                Espresso.pressBack();
            }
        } finally {
            FeatureUiTestSupport.close(main);
        }
    }
}
