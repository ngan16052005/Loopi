package com.campus.share.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Real-time Chat Room model representing a conversation between a buyer and a seller regarding a listing.
 */
public class ChatRoom implements Serializable {
    public static final String DELETED_ACCOUNT_NAME = "Tài khoản đã xóa";
    public static final String READ_ONLY_NOTICE = "Tài khoản đã xóa — chỉ xem lịch sử";
    private final String roomId;
    private final String listingId;
    private final String listingTitle;
    private final String listingPrice;
    private final String listingPhotoUrl;
    private final PostItem.PostType postType;
    private final String buyerUid;
    private final String buyerName;
    private final String sellerUid;
    private final String sellerName;
    private final List<String> participants;
    private final String lastMessage;
    private final long lastMessageTime;
    private final String lastSenderUid;
    private final String lastMessageId;
    private final boolean buyerDeleted;
    private final boolean sellerDeleted;

    public ChatRoom(@NonNull String roomId,
                    @NonNull String listingId,
                    @NonNull String listingTitle,
                    @Nullable String listingPrice,
                    @Nullable String listingPhotoUrl,
                    @NonNull PostItem.PostType postType,
                    @NonNull String buyerUid,
                    @Nullable String buyerName,
                    @NonNull String sellerUid,
                    @Nullable String sellerName,
                    @NonNull List<String> participants,
                    @Nullable String lastMessage,
                    long lastMessageTime,
                    @Nullable String lastSenderUid,
                    @Nullable String lastMessageId) {
        this(roomId, listingId, listingTitle, listingPrice, listingPhotoUrl, postType, buyerUid,
                buyerName, sellerUid, sellerName, participants, lastMessage, lastMessageTime,
                lastSenderUid, lastMessageId, false, false);
    }

    private ChatRoom(String roomId, String listingId, String listingTitle, String listingPrice,
                     String listingPhotoUrl, PostItem.PostType postType, String buyerUid,
                     String buyerName, String sellerUid, String sellerName, List<String> participants,
                     String lastMessage, long lastMessageTime, String lastSenderUid, String lastMessageId,
                     boolean buyerDeleted, boolean sellerDeleted) {
        this.roomId = roomId;
        this.listingId = listingId;
        this.listingTitle = listingTitle;
        this.listingPrice = listingPrice != null ? listingPrice : "";
        this.listingPhotoUrl = listingPhotoUrl != null ? listingPhotoUrl : "";
        this.postType = postType;
        this.buyerUid = buyerUid;
        this.buyerName = buyerName != null && !buyerName.trim().isEmpty() ? buyerName.trim() : "Người dùng";
        this.sellerUid = sellerUid;
        this.sellerName = sellerName != null && !sellerName.trim().isEmpty() ? sellerName.trim() : "Người bán";
        this.participants = Collections.unmodifiableList(new ArrayList<>(participants));
        this.lastMessage = lastMessage != null ? lastMessage : "";
        this.lastMessageTime = lastMessageTime;
        this.lastSenderUid = lastSenderUid != null ? lastSenderUid : "";
        this.lastMessageId = lastMessageId != null ? lastMessageId : "";
        this.buyerDeleted = buyerDeleted;
        this.sellerDeleted = sellerDeleted;
    }

    public static String buildRoomId(@NonNull String listingId, @NonNull String buyerUid) {
        return listingId + "_" + buyerUid;
    }

    @Nullable
    public static ChatRoom fromDocument(@NonNull DocumentSnapshot snapshot) {
        if (!snapshot.exists()) return null;
        return fromMap(snapshot.getId(), snapshot.getData());
    }

    /** Accepts only a normal pair or the server's strictly redacted remaining-participant shape. */
    @Nullable
    public static ChatRoom fromMap(String roomId, Map<String, Object> data) {
        if (data == null) return null;
        String listingId = string(data, "listingId");
        String listingTitle = string(data, "listingTitle");
        String buyerUid = string(data, "buyerUid");
        String sellerUid = string(data, "sellerUid");
        if (!validId(roomId) || !validId(listingId) || listingTitle == null || !validId(buyerUid)
                || !validId(sellerUid) || buyerUid.equals(sellerUid)
                || !roomId.equals(buildRoomId(listingId, buyerUid))) {
            return null;
        }
        Object buyerFlag = data.get("buyerDeleted");
        Object sellerFlag = data.get("sellerDeleted");
        if ((buyerFlag != null && !(buyerFlag instanceof Boolean))
                || (sellerFlag != null && !(sellerFlag instanceof Boolean))) return null;
        boolean buyerDeleted = Boolean.TRUE.equals(buyerFlag);
        boolean sellerDeleted = Boolean.TRUE.equals(sellerFlag);
        String postTypeStr = string(data, "postType");
        PostItem.PostType postType = PostItem.PostType.DO_CU;
        if (postTypeStr != null) {
            try {
                postType = PostItem.PostType.valueOf(postTypeStr);
            } catch (IllegalArgumentException ignored) {
            }
        }

        String listingPrice = string(data, "listingPrice");
        String listingPhotoUrl = string(data, "listingPhotoUrl");
        String buyerName = string(data, "buyerName");
        String sellerName = string(data, "sellerName");
        String lastMessage = string(data, "lastMessage");
        String lastSenderUid = string(data, "lastSenderUid");
        String lastMessageId = string(data, "lastMessageId");

        Timestamp lastMsgTs = data.get("updatedAt") instanceof Timestamp ? (Timestamp) data.get("updatedAt") : null;
        long lastMessageTime = lastMsgTs != null ? lastMsgTs.toDate().getTime() : System.currentTimeMillis();

        Object participantValue = data.get("participants");
        if (!(participantValue instanceof List<?>)) return null;
        List<?> rawParticipants = (List<?>) participantValue;
        List<String> participants = new ArrayList<>(rawParticipants.size());
        for (Object item : rawParticipants) {
            if (!(item instanceof String)) return null;
            participants.add((String) item);
        }
        if (buyerDeleted || sellerDeleted) {
            if (buyerDeleted == sellerDeleted || participants.size() != 1
                    || !participants.get(0).equals(buyerDeleted ? sellerUid : buyerUid)
                    || !DELETED_ACCOUNT_NAME.equals(buyerDeleted ? buyerName : sellerName)
                    || !"".equals(lastMessage) || !"".equals(lastSenderUid) || !"".equals(lastMessageId)
                    || sellerDeleted && (!"Tin đăng đã xóa".equals(listingTitle)
                    || !"".equals(listingPrice) || !"".equals(listingPhotoUrl))) return null;
        } else if (participants.size() != 2
                || !participants.contains(buyerUid) || !participants.contains(sellerUid)) return null;

        return new ChatRoom(roomId, listingId, listingTitle, listingPrice, listingPhotoUrl,
                postType, buyerUid, buyerName, sellerUid, sellerName, participants,
                lastMessage, lastMessageTime, lastSenderUid, lastMessageId,
                buyerDeleted, sellerDeleted);
    }

    private static String string(Map<String, Object> data, String key) {
        return data.get(key) instanceof String ? (String) data.get(key) : null;
    }

    private static boolean validId(String id) {
        return id != null && !id.isEmpty() && id.length() <= 512 && !id.contains("/");
    }

    public boolean canReadHistory(String uid) { return uid != null && participants.contains(uid); }
    public boolean canSendMessages(String uid) {
        return canReadHistory(uid) && !buyerDeleted && !sellerDeleted && participants.size() == 2;
    }
    public boolean isBuyerDeleted() { return buyerDeleted; }
    public boolean isSellerDeleted() { return sellerDeleted; }

    public String otherParticipantName(@Nullable String myUid) {
        if (myUid != null && myUid.equals(buyerUid)) {
            return sellerName;
        }
        return buyerName;
    }

    public String otherParticipantUid(@Nullable String myUid) {
        if (myUid != null && myUid.equals(buyerUid)) {
            return sellerUid;
        }
        return buyerUid;
    }

    public String getRoomId() { return roomId; }
    public String getListingId() { return listingId; }
    public String getListingTitle() { return listingTitle; }
    public String getListingPrice() { return listingPrice; }
    public String getListingPhotoUrl() { return listingPhotoUrl; }
    public PostItem.PostType getPostType() { return postType; }
    public String getBuyerUid() { return buyerUid; }
    public String getBuyerName() { return buyerName; }
    public String getSellerUid() { return sellerUid; }
    public String getSellerName() { return sellerName; }
    public List<String> getParticipants() { return participants; }
    public String getLastMessage() { return lastMessage; }
    public long getLastMessageTime() { return lastMessageTime; }
    public String getLastSenderUid() { return lastSenderUid; }
    public String getLastMessageId() { return lastMessageId; }
}
