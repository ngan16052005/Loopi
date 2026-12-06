package com.campus.share.model;

import androidx.annotation.NonNull;

/**
 * Public, non-PII profile summary stored in {@code publicProfiles/{uid}} so all users
 * see real avatars and real cloud reputation ratings across feeds, chat, and personal walls.
 */
public final class PublicProfile {
    private final String uid;
    private final String displayName;
    private final String avatarUrl;
    private final long ratingSum;
    private final long ratingCount;

    public PublicProfile(@NonNull String uid,
                         @NonNull String displayName,
                         @NonNull String avatarUrl,
                         long ratingSum,
                         long ratingCount) {
        this.uid = uid;
        this.displayName = displayName;
        this.avatarUrl = avatarUrl;
        this.ratingSum = Math.max(0L, ratingSum);
        this.ratingCount = Math.max(0L, ratingCount);
    }

    @NonNull
    public String getUid() {
        return uid;
    }

    @NonNull
    public String getDisplayName() {
        return displayName;
    }

    @NonNull
    public String getAvatarUrl() {
        return avatarUrl;
    }

    public long getRatingSum() {
        return ratingSum;
    }

    public long getRatingCount() {
        return ratingCount;
    }

    public double getAverageRating() {
        return ratingCount <= 0L ? 0.0 : ((double) ratingSum) / ratingCount;
    }

    public boolean hasAvatar() {
        return !avatarUrl.trim().isEmpty();
    }
}
