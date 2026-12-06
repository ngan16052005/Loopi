package com.campus.share.model;

import androidx.annotation.NonNull;

public final class PostComment {
    private final String id;
    private final String authorUid;
    private final String authorName;
    private final String text;
    private final String timeAgo;
    private final long createdAtMillis;

    public PostComment(@NonNull String id,
                       @NonNull String authorUid,
                       @NonNull String authorName,
                       @NonNull String text,
                       @NonNull String timeAgo,
                       long createdAtMillis) {
        this.id = id;
        this.authorUid = authorUid;
        this.authorName = authorName;
        this.text = text;
        this.timeAgo = timeAgo;
        this.createdAtMillis = createdAtMillis;
    }

    @NonNull public String getId() { return id; }
    @NonNull public String getAuthorUid() { return authorUid; }
    @NonNull public String getAuthorName() { return authorName; }
    @NonNull public String getText() { return text; }
    @NonNull public String getTimeAgo() { return timeAgo; }
    public long getCreatedAtMillis() { return createdAtMillis; }
}
