package com.campus.share.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public final class ModerationReport {

    public static final String STATUS_OPEN = "OPEN";
    public static final String STATUS_RESOLVED = "RESOLVED";
    public static final String STATUS_DISMISSED = "DISMISSED";

    public static final String TARGET_LISTING = "LISTING";
    public static final String TARGET_CHAT_ROOM = "CHAT_ROOM";

    private final String id;
    private final String targetType;
    private final String targetId;
    private final String listingId;
    private final String listingTitle;
    private final String sellerUid;
    private final String sellerName;
    private final String reporterUid;
    private final String reason;
    private final String status;
    private final String resolutionAction;
    private final String createdAtText;
    private final long createdAtMillis;

    public ModerationReport(@NonNull String id,
                            @NonNull String targetType,
                            @NonNull String targetId,
                            @NonNull String listingId,
                            @NonNull String listingTitle,
                            @NonNull String sellerUid,
                            @NonNull String sellerName,
                            @NonNull String reporterUid,
                            @NonNull String reason,
                            @NonNull String status,
                            @Nullable String resolutionAction,
                            @NonNull String createdAtText,
                            long createdAtMillis) {
        this.id = id;
        this.targetType = targetType;
        this.targetId = targetId;
        this.listingId = listingId;
        this.listingTitle = listingTitle;
        this.sellerUid = sellerUid;
        this.sellerName = sellerName;
        this.reporterUid = reporterUid;
        this.reason = reason;
        this.status = status;
        this.resolutionAction = resolutionAction == null ? "" : resolutionAction;
        this.createdAtText = createdAtText;
        this.createdAtMillis = createdAtMillis;
    }

    @NonNull
    public String getId() { return id; }

    @NonNull
    public String getTargetType() { return targetType; }

    @NonNull
    public String getTargetId() { return targetId; }

    @NonNull
    public String getListingId() { return listingId; }

    @NonNull
    public String getListingTitle() { return listingTitle; }

    @NonNull
    public String getSellerUid() { return sellerUid; }

    @NonNull
    public String getSellerName() { return sellerName; }

    @NonNull
    public String getReporterUid() { return reporterUid; }

    @NonNull
    public String getReason() { return reason; }

    @NonNull
    public String getStatus() { return status; }

    @NonNull
    public String getResolutionAction() { return resolutionAction; }

    @NonNull
    public String getCreatedAtText() { return createdAtText; }

    public long getCreatedAtMillis() { return createdAtMillis; }

    public boolean isOpen() {
        return STATUS_OPEN.equals(status);
    }

    @NonNull
    public String statusLabel() {
        if (STATUS_RESOLVED.equals(status)) return "Đã gỡ bài vi phạm";
        if (STATUS_DISMISSED.equals(status)) return "Đã bỏ qua báo cáo";
        return "Chờ kiểm duyệt";
    }
}
