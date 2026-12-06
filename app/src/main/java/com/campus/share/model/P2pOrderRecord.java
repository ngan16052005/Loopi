package com.campus.share.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.Serializable;

/**
 * Summary record of a P2P Marketplace order stored per signed-in user for
 * the "Đơn mua & đơn bán" tracking sheet in Account.
 */
public final class P2pOrderRecord implements Serializable {

    public enum Role {
        BUYER,
        SELLER
    }

    @NonNull public final String orderId;
    @NonNull public final String roomId;
    @NonNull public final String postId;
    @NonNull public final String listingTitle;
    @NonNull public final String listingPhotoUrl;
    public final int listingPhotoResId;
    @NonNull public final PostItem.PostType postType;
    @NonNull public final String priceText;
    @NonNull public final MarketplaceOrderEvent.DeliveryMethod deliveryMethod;
    @NonNull public final String address;
    @NonNull public final String note;
    @NonNull public final MarketplaceOrderEvent.Status status;
    @NonNull public final Role role;
    @NonNull public final String peerName;
    @NonNull public final String peerUid;
    @NonNull public final String peerPhone;
    public final boolean cloudBacked;
    public final long updatedAt;

    public P2pOrderRecord(@NonNull String orderId,
                          @Nullable String roomId,
                          @NonNull String postId,
                          @Nullable String listingTitle,
                          @Nullable String listingPhotoUrl,
                          int listingPhotoResId,
                          @Nullable PostItem.PostType postType,
                          @Nullable String priceText,
                          @Nullable MarketplaceOrderEvent.DeliveryMethod deliveryMethod,
                          @Nullable String address,
                          @Nullable String note,
                          @Nullable MarketplaceOrderEvent.Status status,
                          @Nullable Role role,
                          @Nullable String peerName,
                          @Nullable String peerUid,
                          @Nullable String peerPhone,
                          boolean cloudBacked,
                          long updatedAt) {
        this.orderId = orderId;
        this.roomId = roomId == null ? "" : roomId;
        this.postId = postId;
        this.listingTitle = listingTitle == null ? "" : listingTitle;
        this.listingPhotoUrl = listingPhotoUrl == null ? "" : listingPhotoUrl;
        this.listingPhotoResId = listingPhotoResId;
        this.postType = postType == null ? PostItem.PostType.DO_CU : postType;
        this.priceText = priceText == null ? "" : priceText;
        this.deliveryMethod = deliveryMethod == null ? MarketplaceOrderEvent.DeliveryMethod.DIRECT_MEETUP : deliveryMethod;
        this.address = address == null ? "" : address;
        this.note = note == null ? "" : note;
        this.status = status == null ? MarketplaceOrderEvent.Status.PENDING : status;
        this.role = role == null ? Role.BUYER : role;
        this.peerName = peerName == null ? "Người dùng" : peerName;
        this.peerUid = peerUid == null ? "" : peerUid;
        this.peerPhone = peerPhone == null ? "" : peerPhone;
        this.cloudBacked = cloudBacked;
        this.updatedAt = updatedAt;
    }
}
