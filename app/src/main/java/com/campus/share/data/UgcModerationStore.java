package com.campus.share.data;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.campus.share.model.PostItem;
import com.campus.share.utils.ListingText;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Stores user-initiated UGC moderation actions (reported listings and blocked posters)
 * locally on the device so offending content is immediately hidden from feeds and chats.
 */
public final class UgcModerationStore {

    private static final String PREFS_NAME = "loopi_ugc_moderation";
    private static final String KEY_REPORTED_POSTS = "reported_posts";
    private static final String KEY_BLOCKED_USERS = "blocked_users";
    private static final String KEY_BLOCKED_KEYWORDS = "blocked_keywords";
    private static final String PREFIX_REASON = "report_reason_";
    private static final String PREFIX_BLOCKED_LABEL = "blocked_label_";

    public static final class BlockedEntry {
        public final String key;
        public final String displayName;

        public BlockedEntry(String key, String displayName) {
            this.key = key;
            this.displayName = displayName;
        }
    }

    private UgcModerationStore() {}

    @NonNull
    public static String userKey(@Nullable PostItem post) {
        if (post == null) return "";
        String uid = post.getSellerUid();
        if (uid != null && !uid.trim().isEmpty()) {
            return "uid:" + uid.trim();
        }
        String name = post.getContactName();
        String normalized = ListingText.normalize(name == null ? "" : name);
        return normalized.isEmpty() ? "" : "name:" + normalized;
    }

    public static boolean shouldHidePost(@Nullable PostItem post,
                                         @Nullable Set<String> reportedPostIds,
                                         @Nullable Set<String> blockedUserKeys,
                                         @Nullable Set<String> blockedKeywords) {
        if (post == null || post.isOwnedByCurrentUser()) return false;
        if (reportedPostIds != null && post.getId() != null && reportedPostIds.contains(post.getId())) {
            return true;
        }
        String key = userKey(post);
        if (!key.isEmpty() && blockedUserKeys != null && blockedUserKeys.contains(key)) {
            return true;
        }
        if (blockedKeywords != null && !blockedKeywords.isEmpty()) {
            String title = post.getTitle() == null ? "" : post.getTitle();
            String description = post.getDescription() == null ? "" : post.getDescription();
            String hay = " " + ListingText.normalize(title + " " + description) + " ";
            for (String kw : blockedKeywords) {
                if (kw != null && !kw.isEmpty() && hay.contains(kw)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean shouldHidePost(@Nullable PostItem post,
                                         @Nullable Set<String> reportedPostIds,
                                         @Nullable Set<String> blockedUserKeys) {
        return shouldHidePost(post, reportedPostIds, blockedUserKeys, null);
    }

    public static boolean shouldHideConversation(@Nullable PostItem post,
                                                 @Nullable Set<String> blockedUserKeys) {
        if (post == null) return false;
        String key = userKey(post);
        return !key.isEmpty() && blockedUserKeys != null && blockedUserKeys.contains(key);
    }

    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    @NonNull
    private static Set<String> readStringSet(@NonNull SharedPreferences sp, @NonNull String key) {
        Set<String> set = sp.getStringSet(key, null);
        return set == null ? Collections.emptySet() : set;
    }

    public static void reportPost(@NonNull Context context, @NonNull PostItem post, @NonNull String reason) {
        if (post.getId() == null || post.getId().isEmpty()) return;
        SharedPreferences sp = prefs(context);
        Set<String> reported = new HashSet<>(readStringSet(sp, KEY_REPORTED_POSTS));
        reported.add(post.getId());
        sp.edit()
                .putStringSet(KEY_REPORTED_POSTS, reported)
                .putString(PREFIX_REASON + post.getId(), reason)
                .apply();
    }

    public static void hidePost(@NonNull Context context, @NonNull PostItem post) {
        reportPost(context, post, "Ẩn khỏi bảng tin");
    }

    public static void unhidePost(@NonNull Context context, @Nullable String postId) {
        if (postId == null || postId.isEmpty()) return;
        SharedPreferences sp = prefs(context);
        Set<String> existing = readStringSet(sp, KEY_REPORTED_POSTS);
        String reasonKey = PREFIX_REASON + postId;
        if (!existing.contains(postId) && !sp.contains(reasonKey)) return;
        Set<String> reported = new HashSet<>(existing);
        reported.remove(postId);
        sp.edit()
                .putStringSet(KEY_REPORTED_POSTS, reported)
                .remove(reasonKey)
                .apply();
    }

    public static void blockUser(@NonNull Context context, @NonNull PostItem post) {
        String key = userKey(post);
        if (key.isEmpty()) return;
        SharedPreferences sp = prefs(context);
        Set<String> blocked = new HashSet<>(readStringSet(sp, KEY_BLOCKED_USERS));
        blocked.add(key);
        String label = post.getContactName();
        if (label == null || label.trim().isEmpty()) label = "Người đăng";
        sp.edit()
                .putStringSet(KEY_BLOCKED_USERS, blocked)
                .putString(PREFIX_BLOCKED_LABEL + key, label.trim())
                .apply();
    }

    /** Chat may be opened by the seller, so the target must be the other room participant. */
    public static void blockUserUid(@NonNull Context context, @NonNull String uid, @NonNull String displayName) {
        if (uid == null || uid.trim().isEmpty()) return;
        String key = "uid:" + uid;
        SharedPreferences sp = prefs(context);
        Set<String> blocked = new HashSet<>(readStringSet(sp, KEY_BLOCKED_USERS));
        blocked.add(key);
        String cleanName = displayName == null ? "" : displayName.trim();
        sp.edit().putStringSet(KEY_BLOCKED_USERS, blocked)
                .putString(PREFIX_BLOCKED_LABEL + key, cleanName).apply();
    }

    public static boolean isUserUidBlocked(@NonNull Context context, @NonNull String uid) {
        if (uid == null || uid.isEmpty()) return false;
        return readStringSet(prefs(context), KEY_BLOCKED_USERS).contains("uid:" + uid);
    }

    public static void unblockUser(@NonNull Context context, @NonNull String userKey) {
        if (userKey == null || userKey.isEmpty()) return;
        SharedPreferences sp = prefs(context);
        Set<String> existing = readStringSet(sp, KEY_BLOCKED_USERS);
        String labelKey = PREFIX_BLOCKED_LABEL + userKey;
        if (!existing.contains(userKey) && !sp.contains(labelKey)) return;
        Set<String> blocked = new HashSet<>(existing);
        blocked.remove(userKey);
        sp.edit()
                .putStringSet(KEY_BLOCKED_USERS, blocked)
                .remove(labelKey)
                .apply();
    }

    public static void restoreReportedPosts(@NonNull Context context) {
        SharedPreferences sp = prefs(context);
        Set<String> existing = readStringSet(sp, KEY_REPORTED_POSTS);
        if (existing.isEmpty() && !sp.contains(KEY_REPORTED_POSTS)) return;
        Set<String> reported = new HashSet<>(existing);
        SharedPreferences.Editor editor = sp.edit().remove(KEY_REPORTED_POSTS);
        for (String id : reported) {
            editor.remove(PREFIX_REASON + id);
        }
        editor.apply();
    }

    public static int reportedCount(@NonNull Context context) {
        return readStringSet(prefs(context), KEY_REPORTED_POSTS).size();
    }

    @NonNull
    public static List<BlockedEntry> blockedUsers(@NonNull Context context) {
        SharedPreferences sp = prefs(context);
        Set<String> keys = readStringSet(sp, KEY_BLOCKED_USERS);
        List<BlockedEntry> list = new ArrayList<>(keys.size());
        for (String key : keys) {
            String label = sp.getString(PREFIX_BLOCKED_LABEL + key, "Người đăng đã chặn");
            list.add(new BlockedEntry(key, label));
        }
        return list;
    }

    public static void addBlockedKeyword(@NonNull Context context, @Nullable String rawKeyword) {
        String norm = ListingText.normalize(rawKeyword);
        if (norm.length() < 2) return;
        SharedPreferences sp = prefs(context);
        Set<String> existing = readStringSet(sp, KEY_BLOCKED_KEYWORDS);
        if (existing.contains(norm)) return;
        Set<String> keywords = new HashSet<>(existing);
        keywords.add(norm);
        sp.edit().putStringSet(KEY_BLOCKED_KEYWORDS, keywords).apply();
    }

    public static void removeBlockedKeyword(@NonNull Context context, @Nullable String keyword) {
        String norm = ListingText.normalize(keyword);
        if (norm.isEmpty()) return;
        SharedPreferences sp = prefs(context);
        Set<String> existing = readStringSet(sp, KEY_BLOCKED_KEYWORDS);
        if (!existing.contains(norm)) return;
        Set<String> keywords = new HashSet<>(existing);
        keywords.remove(norm);
        sp.edit().putStringSet(KEY_BLOCKED_KEYWORDS, keywords).apply();
    }

    @NonNull
    public static List<String> blockedKeywords(@NonNull Context context) {
        Set<String> set = readStringSet(prefs(context), KEY_BLOCKED_KEYWORDS);
        List<String> list = new ArrayList<>(set);
        Collections.sort(list);
        return list;
    }

    public static boolean isPostHidden(@NonNull Context context, @Nullable PostItem post) {
        SharedPreferences sp = prefs(context);
        Set<String> reported = readStringSet(sp, KEY_REPORTED_POSTS);
        Set<String> blocked = readStringSet(sp, KEY_BLOCKED_USERS);
        Set<String> keywords = readStringSet(sp, KEY_BLOCKED_KEYWORDS);
        return shouldHidePost(post, reported, blocked, keywords);
    }

    public static boolean isConversationHidden(@NonNull Context context, @Nullable PostItem post) {
        SharedPreferences sp = prefs(context);
        Set<String> blocked = readStringSet(sp, KEY_BLOCKED_USERS);
        return shouldHideConversation(post, blocked);
    }

    @NonNull
    public static List<PostItem> filterVisiblePosts(@NonNull Context context, @Nullable List<PostItem> input) {
        if (input == null || input.isEmpty()) return new ArrayList<>();
        SharedPreferences sp = prefs(context);
        Set<String> reported = readStringSet(sp, KEY_REPORTED_POSTS);
        Set<String> blocked = readStringSet(sp, KEY_BLOCKED_USERS);
        Set<String> keywords = readStringSet(sp, KEY_BLOCKED_KEYWORDS);
        if (reported.isEmpty() && blocked.isEmpty() && keywords.isEmpty()) return new ArrayList<>(input);
        List<PostItem> visible = new ArrayList<>(input.size());
        for (PostItem item : input) {
            if (!shouldHidePost(item, reported, blocked, keywords)) {
                visible.add(item);
            }
        }
        return visible;
    }

    public static void clearAll(@NonNull Context context) {
        prefs(context).edit().clear().commit();
    }
}
