package com.campus.share.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public class NotificationEntry {
    public static final String TYPE_POST = "POST";
    public static final String TYPE_CHAT = "CHAT";
    public static final String TYPE_GROUP = "GROUP";
    public static final String TYPE_GROUP_MOD = "GROUP_MOD";

    private String id;
    private String postId;
    private String title;
    private String body;
    private long createdAt;
    private boolean read;
    private String targetType;
    private String targetId;
    private String targetLabel;
    private String ownerUid;

    public NotificationEntry(String id, String postId, String title, String body, long createdAt, boolean read) {
        this(id, postId, title, body, createdAt, read, TYPE_POST, postId, "", "");
    }

    public NotificationEntry(String id,
                             String postId,
                             String title,
                             String body,
                             long createdAt,
                             boolean read,
                             String targetType,
                             String targetId,
                             String targetLabel,
                             String ownerUid) {
        this.id = id;
        this.postId = postId;
        this.title = title;
        this.body = body;
        this.createdAt = createdAt;
        this.read = read;
        this.targetType = targetType;
        this.targetId = targetId;
        this.targetLabel = targetLabel;
        this.ownerUid = ownerUid;
    }

    public String getId() { return id; }
    public String getPostId() { return postId == null ? "" : postId; }
    public String getTitle() { return title == null ? "" : title; }
    public String getBody() { return body == null ? "" : body; }
    public long getCreatedAt() { return createdAt; }
    public boolean isRead() { return read; }
    public void setRead(boolean read) { this.read = read; }

    @NonNull
    public String getTargetType() {
        return targetType == null || targetType.trim().isEmpty() ? TYPE_POST : targetType;
    }

    @NonNull
    public String getTargetId() {
        if (targetId != null && !targetId.trim().isEmpty()) return targetId;
        return getPostId();
    }

    @NonNull
    public String getTargetLabel() {
        return targetLabel == null ? "" : targetLabel;
    }

    @NonNull
    public String getOwnerUid() {
        return ownerUid == null ? "" : ownerUid;
    }

    public boolean visibleForUid(@Nullable String currentUid) {
        String entryOwner = getOwnerUid();
        if (entryOwner.isEmpty()) return true;
        return currentUid != null && entryOwner.equals(currentUid);
    }
}
