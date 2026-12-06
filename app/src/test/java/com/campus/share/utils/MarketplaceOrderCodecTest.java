package com.campus.share.utils;

import com.campus.share.model.ChatMessage;
import com.campus.share.model.MarketplaceOrderEvent;
import com.campus.share.model.MarketplaceOrderEvent.Action;
import com.campus.share.model.MarketplaceOrderEvent.DeliveryMethod;
import com.campus.share.model.MarketplaceOrderEvent.OrderState;
import com.campus.share.model.MarketplaceOrderEvent.Status;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MarketplaceOrderCodecTest {

    @Test
    public void encodeAndParseRoundTripSanitizesPipesAndNewlines() {
        MarketplaceOrderEvent original = new MarketplaceOrderEvent(
                Action.PROPOSE,
                "LP12345",
                "1.150.000 đ",
                DeliveryMethod.LOCAL_COD,
                "Cầu Giấy | Hà Nội",
                "Giao chiều nay\nkiểm tra máy"
        );
        String encoded = MarketplaceOrderCodec.encode(original);
        assertTrue(MarketplaceOrderCodec.isOrderMessage(encoded));
        assertTrue("Encoded order payload must stay within Firestore 1000-char limit", encoded.length() <= 900);

        MarketplaceOrderEvent parsed = MarketplaceOrderCodec.parse(encoded);
        assertNotNull(parsed);
        assertEquals(Action.PROPOSE, parsed.action);
        assertEquals("LP12345", parsed.orderId);
        assertEquals("1.150.000 đ", parsed.priceText);
        assertEquals(DeliveryMethod.LOCAL_COD, parsed.deliveryMethod);
        assertEquals("Cầu Giấy / Hà Nội", parsed.address);
        assertEquals("Giao chiều nay kiểm tra máy", parsed.note);
    }

    @Test
    public void normalChatTextIsNotTreatedAsOrderEvent() {
        assertFalse(MarketplaceOrderCodec.isOrderMessage("Món này còn không bạn?"));
        assertNull(MarketplaceOrderCodec.parse("Món này còn không bạn?"));
        assertEquals("Món này còn không bạn?",
                MarketplaceOrderCodec.toInboxPreview("Món này còn không bạn?"));
    }

    @Test
    public void inboxPreviewFormatsAllOrderLifecycleEvents() {
        String propose = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.PROPOSE, "LP10001", "650.000 đ", DeliveryMethod.DIRECT_MEETUP, "Hà Nội", ""));
        String accept = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.ACCEPT, "LP10001", "650.000 đ", DeliveryMethod.DIRECT_MEETUP, "Hà Nội", ""));
        String complete = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.COMPLETE, "LP10001", "650.000 đ", DeliveryMethod.DIRECT_MEETUP, "Hà Nội", ""));
        String decline = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.DECLINE, "LP10001", "650.000 đ", DeliveryMethod.DIRECT_MEETUP, "", ""));
        String cancel = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.CANCEL, "LP10001", "650.000 đ", DeliveryMethod.DIRECT_MEETUP, "", ""));

        assertEquals("Đề nghị đặt mua · 650.000 đ", MarketplaceOrderCodec.toInboxPreview(propose));
        assertEquals("Đã xác nhận chốt đơn · 650.000 đ", MarketplaceOrderCodec.toInboxPreview(accept));
        assertEquals("Đã hoàn tất giao dịch · 650.000 đ", MarketplaceOrderCodec.toInboxPreview(complete));
        assertEquals("Đã từ chối đề nghị đặt mua", MarketplaceOrderCodec.toInboxPreview(decline));
        assertEquals("Đã hủy đơn đặt mua", MarketplaceOrderCodec.toInboxPreview(cancel));
    }

    @Test
    public void reduceOrdersTracksValidTransitionsAndIgnoresInvalidOnes() {
        String m1 = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.PROPOSE, "LP22222", "1.200.000 đ", DeliveryMethod.DIRECT_MEETUP, "Quận 3, TP.HCM", "Gặp lúc 17h"));
        String m2 = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.ACCEPT, "LP22222", "", DeliveryMethod.DIRECT_MEETUP, "", ""));
        String m3 = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.COMPLETE, "LP22222", "", DeliveryMethod.DIRECT_MEETUP, "", ""));
        String invalidAfterComplete = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.CANCEL, "LP22222", "", DeliveryMethod.DIRECT_MEETUP, "", ""));

        List<ChatMessage> stream = Arrays.asList(
                new ChatMessage("m1", "r1", "u1", "Người mua", m1, "09:00", 1000L, true),
                new ChatMessage("m2", "r1", "u2", "Người bán", m2, "09:05", 2000L, false),
                new ChatMessage("m3", "r1", "u1", "Người mua", m3, "17:30", 3000L, true),
                new ChatMessage("m4", "r1", "u2", "Người bán", invalidAfterComplete, "17:40", 4000L, false)
        );

        OrderState latest = MarketplaceOrderCodec.reduceLatestOrder(stream);
        assertNotNull(latest);
        assertEquals("LP22222", latest.orderId);
        assertEquals(Status.COMPLETED, latest.status);
        assertEquals("1.200.000 đ", latest.priceText);
        assertEquals("Quận 3, TP.HCM", latest.address);
        assertEquals("Gặp lúc 17h", latest.note);
        assertTrue(latest.proposerSentByMe);
        assertEquals(2, latest.latestMessageIndex);
    }

    @Test
    public void declinePreventsLaterAcceptAndSupportsNewOfferId() {
        String propose1 = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.PROPOSE, "LP30001", "500.000 đ", DeliveryMethod.DIRECT_MEETUP, "Hà Nội", ""));
        String decline1 = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.DECLINE, "LP30001", "", DeliveryMethod.DIRECT_MEETUP, "", ""));
        String bogusAccept = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.ACCEPT, "LP30001", "", DeliveryMethod.DIRECT_MEETUP, "", ""));
        String propose2 = MarketplaceOrderCodec.encode(new MarketplaceOrderEvent(
                Action.PROPOSE, "LP30002", "580.000 đ", DeliveryMethod.LOCAL_COD, "Cầu Giấy", ""));

        List<ChatMessage> stream = Arrays.asList(
                new ChatMessage("m1", "r1", "u1", "A", propose1, "10:00", 100L, true),
                new ChatMessage("m2", "r1", "u2", "B", decline1, "10:02", 200L, false),
                new ChatMessage("m3", "r1", "u2", "B", bogusAccept, "10:03", 300L, false),
                new ChatMessage("m4", "r1", "u1", "A", propose2, "10:05", 400L, true)
        );

        assertEquals(Status.DECLINED, MarketplaceOrderCodec.reduceOrders(stream).get("LP30001").status);
        OrderState latest = MarketplaceOrderCodec.reduceLatestOrder(stream);
        assertNotNull(latest);
        assertEquals("LP30002", latest.orderId);
        assertEquals(Status.PENDING, latest.status);
        assertEquals(DeliveryMethod.LOCAL_COD, latest.deliveryMethod);
    }

    @Test
    public void priceParsingAndQuickOfferDiscountsWorkCleanly() {
        assertEquals(1_200_000L, MarketplaceOrderCodec.parsePriceVnd("1.200.000 đ"));
        assertEquals(650_000L, MarketplaceOrderCodec.parsePriceVnd("650000"));
        assertEquals(-1L, MarketplaceOrderCodec.parsePriceVnd("Miễn phí (0đ)"));
        assertEquals(-1L, MarketplaceOrderCodec.parsePriceVnd("Trao đổi"));
        assertEquals(1_140_000L, MarketplaceOrderCodec.discountedVnd(1_200_000L, 5));
        assertEquals(1_080_000L, MarketplaceOrderCodec.discountedVnd(1_200_000L, 10));
        assertNull(MarketplaceOrderCodec.reduceLatestOrder(Collections.emptyList()));
    }
}
