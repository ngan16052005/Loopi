package com.campus.share.model;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class ChatRoomTest {
    private static final String ROOM = "listing-one_buyer-one";

    @Test public void normalRoomRemainsReadableAndSendableForBothParticipants() {
        ChatRoom room = ChatRoom.fromMap(ROOM, normal());
        assertNotNull(room);
        assertTrue(room.canReadHistory("buyer-one"));
        assertTrue(room.canReadHistory("seller-one"));
        assertTrue(room.canSendMessages("buyer-one"));
        assertTrue(room.canSendMessages("seller-one"));
        assertFalse(room.canReadHistory("stranger"));
        assertFalse(room.canSendMessages("stranger"));
    }

    @Test public void deletedBuyerKeepsOriginalUidPairAndSellerHistoryReadOnly() {
        ChatRoom room = ChatRoom.fromMap(ROOM, deleted(true));
        assertNotNull(room);
        assertEquals("buyer-one", room.getBuyerUid());
        assertEquals("seller-one", room.getSellerUid());
        assertEquals(Collections.singletonList("seller-one"), room.getParticipants());
        assertEquals(ChatRoom.DELETED_ACCOUNT_NAME, room.otherParticipantName("seller-one"));
        assertTrue(room.isBuyerDeleted());
        assertTrue(room.canReadHistory("seller-one"));
        assertFalse(room.canReadHistory("buyer-one"));
        assertFalse(room.canSendMessages("seller-one"));
    }

    @Test public void deletedSellerKeepsBuyerHistoryWithRedactedListingAndReadOnlyAccess() {
        ChatRoom room = ChatRoom.fromMap(ROOM, deleted(false));
        assertNotNull(room);
        assertEquals("Tin đăng đã xóa", room.getListingTitle());
        assertEquals("", room.getListingPhotoUrl());
        assertEquals(ChatRoom.DELETED_ACCOUNT_NAME, room.otherParticipantName("buyer-one"));
        assertTrue(room.isSellerDeleted());
        assertTrue(room.canReadHistory("buyer-one"));
        assertFalse(room.canReadHistory("seller-one"));
        assertFalse(room.canSendMessages("buyer-one"));
    }

    @Test public void malformedParticipantAndDeletionShapesFailClosed() {
        ArrayList<Map<String, Object>> bad = new ArrayList<>();
        Map<String, Object> missingFlag = normal(); missingFlag.put("participants", Collections.singletonList("seller-one")); bad.add(missingFlag);
        Map<String, Object> unredacted = deleted(true); unredacted.put("buyerName", "Old real name"); bad.add(unredacted);
        Map<String, Object> extraUid = deleted(true); extraUid.put("participants", Arrays.asList("seller-one", "buyer-one")); bad.add(extraUid);
        Map<String, Object> wrongUid = deleted(true); wrongUid.put("participants", Collections.singletonList("buyer-one")); bad.add(wrongUid);
        Map<String, Object> typedFlag = deleted(true); typedFlag.put("buyerDeleted", "true"); bad.add(typedFlag);
        Map<String, Object> bothDeleted = deleted(true); bothDeleted.put("sellerDeleted", true); bad.add(bothDeleted);
        Map<String, Object> duplicate = normal(); duplicate.put("participants", Arrays.asList("buyer-one", "buyer-one")); bad.add(duplicate);
        Map<String, Object> badType = normal(); badType.put("participants", Arrays.asList("buyer-one", "seller-one", 1)); bad.add(badType);
        Map<String, Object> oldSummary = deleted(true); oldSummary.put("lastMessage", "Deleted user's old text"); bad.add(oldSummary);
        Map<String, Object> oldPhoto = deleted(false); oldPhoto.put("listingPhotoUrl", "https://old.example/photo"); bad.add(oldPhoto);
        for (Map<String, Object> values : bad) assertNull(ChatRoom.fromMap(ROOM, values));
        assertNull(ChatRoom.fromMap("wrong-room-id", normal()));
    }

    private static Map<String, Object> normal() {
        Map<String, Object> room = new HashMap<>();
        room.put("listingId", "listing-one"); room.put("listingTitle", "A used chair");
        room.put("listingPrice", "100000"); room.put("listingPhotoUrl", "");
        room.put("postType", "DO_CU"); room.put("buyerUid", "buyer-one"); room.put("buyerName", "Buyer");
        room.put("sellerUid", "seller-one"); room.put("sellerName", "Seller");
        room.put("participants", Arrays.asList("buyer-one", "seller-one"));
        room.put("lastMessage", ""); room.put("lastMessageId", ""); room.put("lastSenderUid", "");
        return room;
    }

    private static Map<String, Object> deleted(boolean buyer) {
        Map<String, Object> room = normal();
        room.put(buyer ? "buyerDeleted" : "sellerDeleted", true);
        room.put(buyer ? "buyerName" : "sellerName", ChatRoom.DELETED_ACCOUNT_NAME);
        room.put("participants", Collections.singletonList(buyer ? "seller-one" : "buyer-one"));
        if (!buyer) { room.put("listingTitle", "Tin đăng đã xóa"); room.put("listingPrice", ""); }
        return room;
    }
}
