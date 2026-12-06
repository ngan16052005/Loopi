package com.campus.share.model;

import androidx.annotation.NonNull;

import java.io.Serializable;

/**
 * Member entry stored under groups/{groupId}/members/{uid}.
 */
public final class GroupMember implements Serializable {

    public static final String ROLE_OWNER = "OWNER";
    public static final String ROLE_MEMBER = "MEMBER";
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_PENDING = "PENDING";

    private final String uid;
    private final String displayName;
    private final String role;
    private final String status;

    public GroupMember(@NonNull String uid,
                       @NonNull String displayName,
                       @NonNull String role,
                       @NonNull String status) {
        this.uid = uid;
        this.displayName = displayName;
        this.role = role;
        this.status = status;
    }

    @NonNull public String getUid() { return uid; }
    @NonNull public String getDisplayName() { return displayName; }
    @NonNull public String getRole() { return role; }
    @NonNull public String getStatus() { return status; }

    public boolean isOwner() { return ROLE_OWNER.equals(role); }
    public boolean isPending() { return STATUS_PENDING.equals(status); }
}
