package com.campus.share.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.Serializable;

public final class CommunityGroup implements Serializable {

    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_REMOVED = "REMOVED";

    private final String id;
    private String name;
    private String description;
    private String topicTag;
    private String locationScope;
    private String creatorUid;
    private String creatorName;
    private int memberCount;
    private String status;
    private boolean requireMemberApproval;
    private boolean requirePostApproval;
    private boolean joinedByMe;
    private boolean pendingJoinByMe;

    public CommunityGroup(@NonNull String id,
                          @NonNull String name,
                          @NonNull String description,
                          @NonNull String topicTag,
                          @NonNull String locationScope,
                          @NonNull String creatorUid,
                          @NonNull String creatorName,
                          int memberCount,
                          @NonNull String status,
                          boolean joinedByMe) {
        this(id, name, description, topicTag, locationScope, creatorUid, creatorName,
                memberCount, status, false, false, joinedByMe, false);
    }

    public CommunityGroup(@NonNull String id,
                          @NonNull String name,
                          @NonNull String description,
                          @NonNull String topicTag,
                          @NonNull String locationScope,
                          @NonNull String creatorUid,
                          @NonNull String creatorName,
                          int memberCount,
                          @NonNull String status,
                          boolean requireMemberApproval,
                          boolean requirePostApproval,
                          boolean joinedByMe,
                          boolean pendingJoinByMe) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.topicTag = topicTag;
        this.locationScope = locationScope;
        this.creatorUid = creatorUid;
        this.creatorName = creatorName;
        this.memberCount = Math.max(1, memberCount);
        this.status = status;
        this.requireMemberApproval = requireMemberApproval;
        this.requirePostApproval = requirePostApproval;
        this.joinedByMe = joinedByMe;
        this.pendingJoinByMe = pendingJoinByMe;
    }

    @NonNull public String getId() { return id; }
    @NonNull public String getName() { return name; }
    @NonNull public String getDescription() { return description; }
    @NonNull public String getTopicTag() { return topicTag; }
    @NonNull public String getLocationScope() { return locationScope; }
    @NonNull public String getCreatorUid() { return creatorUid; }
    @NonNull public String getCreatorName() { return creatorName; }
    public int getMemberCount() { return Math.max(1, memberCount); }
    public void setMemberCount(int memberCount) { this.memberCount = Math.max(0, memberCount); }
    @NonNull public String getStatus() { return status; }
    public void setStatus(@NonNull String status) { this.status = status; }
    public boolean isRemoved() { return STATUS_REMOVED.equals(status); }
    public boolean isRequireMemberApproval() { return requireMemberApproval; }
    public boolean isRequirePostApproval() { return requirePostApproval; }
    public boolean isJoinedByMe() { return joinedByMe; }
    public void setJoinedByMe(boolean joinedByMe) { this.joinedByMe = joinedByMe; }
    public boolean isPendingJoinByMe() { return pendingJoinByMe; }
    public void setPendingJoinByMe(boolean pendingJoinByMe) { this.pendingJoinByMe = pendingJoinByMe; }

    public boolean isOwnedBy(@Nullable String uid) {
        return uid != null && !uid.trim().isEmpty() && uid.trim().equals(creatorUid);
    }

    @NonNull
    public String formatMemberCountCompact() {
        int count = getMemberCount();
        if (count >= 1_000_000) {
            int tenths = Math.round(count / 100_000f);
            if (tenths % 10 == 0) {
                return (tenths / 10) + " Tr thành viên";
            }
            return (tenths / 10) + "," + (tenths % 10) + " Tr thành viên";
        }
        if (count >= 1_000) {
            int tenths = Math.round(count / 100f);
            if (tenths >= 10_000) {
                return "1 Tr thành viên";
            }
            if (tenths % 10 == 0) {
                return (tenths / 10) + "K thành viên";
            }
            return (tenths / 10) + "," + (tenths % 10) + "K thành viên";
        }
        return count + " thành viên";
    }

    @NonNull
    public String formatPrivacyAndMembers() {
        String privacy = requireMemberApproval ? "Nhóm Riêng tư" : "Nhóm Công khai";
        return privacy + " · " + formatMemberCountCompact();
    }

    @NonNull
    public String formatGridPrivacyAndMembers() {
        String privacy = requireMemberApproval ? "Riêng tư" : "Công khai";
        return privacy + " · " + formatMemberCountCompact();
    }

    public void updateSettings(@NonNull String name,
                               @NonNull String description,
                               @NonNull String topicTag,
                               @NonNull String locationScope,
                               boolean requireMemberApproval,
                               boolean requirePostApproval) {
        this.name = name;
        this.description = description;
        this.topicTag = topicTag;
        this.locationScope = locationScope;
        this.requireMemberApproval = requireMemberApproval;
        this.requirePostApproval = requirePostApproval;
    }

    public void updateCreator(@NonNull String creatorUid, @NonNull String creatorName) {
        this.creatorUid = creatorUid;
        this.creatorName = creatorName;
    }
}
