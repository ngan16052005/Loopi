package com.campus.share.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.Serializable;

/**
 * Structured P2P order / offer event transmitted inside standard Loopi chat messages
 * so buyer and seller stay synchronized in real time across both cloud and local rooms.
 */
public final class MarketplaceOrderEvent implements Serializable {

    public enum Action {
        PROPOSE,
        ACCEPT,
        DECLINE,
        COMPLETE,
        CANCEL
    }

    public enum DeliveryMethod {
        DIRECT_MEETUP("Gặp trực tiếp"),
        LOCAL_COD("Giao nội thành (COD)");

        private final String label;

        DeliveryMethod(String label) {
            this.label = label;
        }

        @NonNull
        public String getLabel() {
            return label;
        }

        @NonNull
        public static DeliveryMethod fromCode(@Nullable String code) {
            if ("LOCAL_COD".equalsIgnoreCase(code)) return LOCAL_COD;
            return DIRECT_MEETUP;
        }
    }

    public enum Status {
        PENDING("Chờ xác nhận"),
        ACCEPTED("Đã chốt đơn"),
        DECLINED("Đã từ chối"),
        COMPLETED("Hoàn tất"),
        CANCELLED("Đã hủy");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        @NonNull
        public String getLabel() {
            return label;
        }

        public boolean isActive() {
            return this == PENDING || this == ACCEPTED;
        }
    }

    public static final class OrderState implements Serializable {
        @NonNull public final String orderId;
        @NonNull public final Status status;
        @NonNull public final String priceText;
        @NonNull public final DeliveryMethod deliveryMethod;
        @NonNull public final String address;
        @NonNull public final String note;
        public final boolean proposerSentByMe;
        public final int latestMessageIndex;
        public final long updatedAt;

        public OrderState(@NonNull String orderId,
                          @NonNull Status status,
                          @NonNull String priceText,
                          @NonNull DeliveryMethod deliveryMethod,
                          @NonNull String address,
                          @NonNull String note,
                          boolean proposerSentByMe,
                          int latestMessageIndex,
                          long updatedAt) {
            this.orderId = orderId;
            this.status = status;
            this.priceText = priceText;
            this.deliveryMethod = deliveryMethod;
            this.address = address;
            this.note = note;
            this.proposerSentByMe = proposerSentByMe;
            this.latestMessageIndex = latestMessageIndex;
            this.updatedAt = updatedAt;
        }
    }

    @NonNull public final Action action;
    @NonNull public final String orderId;
    @NonNull public final String priceText;
    @NonNull public final DeliveryMethod deliveryMethod;
    @NonNull public final String address;
    @NonNull public final String note;

    public MarketplaceOrderEvent(@NonNull Action action,
                                 @NonNull String orderId,
                                 @Nullable String priceText,
                                 @Nullable DeliveryMethod deliveryMethod,
                                 @Nullable String address,
                                 @Nullable String note) {
        this.action = action;
        this.orderId = orderId.trim();
        this.priceText = priceText == null ? "" : priceText.trim();
        this.deliveryMethod = deliveryMethod == null ? DeliveryMethod.DIRECT_MEETUP : deliveryMethod;
        this.address = address == null ? "" : address.trim();
        this.note = note == null ? "" : note.trim();
    }
}
