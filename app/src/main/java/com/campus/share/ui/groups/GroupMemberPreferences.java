package com.campus.share.ui.groups;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

/**
 * Per-account group membership preferences (feed follow state and notification level).
 */
public final class GroupMemberPreferences {

    private static final String PREFS_NAME = "loopi_group_member_prefs";
    private static final String PREFIX_UNFOLLOWED = "unfollowed_";
    private static final String PREFIX_NOTIF = "notif_";
    private static final String PREFIX_PINNED = "pinned_";

    public enum NotificationLevel {
        ALL_POSTS("Tất cả bài viết"),
        HIGHLIGHTS("Tin nổi bật"),
        OFF("Tắt thông báo");

        @NonNull
        public final String shortLabel;

        NotificationLevel(@NonNull String shortLabel) {
            this.shortLabel = shortLabel;
        }
    }

    private GroupMemberPreferences() {}

    @NonNull
    private static SharedPreferences prefs(@NonNull Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    @Nullable
    private static String currentAccountScope() {
        try {
            FirebaseApp app = FirebaseApp.getInstance();
            FirebaseUser user = FirebaseAuth.getInstance(app).getCurrentUser();
            if (user == null || user.getUid().isEmpty()) return null;
            String project = app.getOptions().getProjectId();
            if (project == null || project.isEmpty()) return null;
            return project + ":" + user.getUid();
        } catch (IllegalStateException unavailable) {
            return null;
        }
    }

    @Nullable
    private static String scopedGroupKey(@Nullable String groupId) {
        if (groupId == null || groupId.trim().isEmpty()) return null;
        String scope = currentAccountScope();
        if (scope == null) return null;
        return scope + ":" + groupId.trim();
    }

    public static boolean isFollowing(@NonNull Context context, @Nullable String groupId) {
        String key = scopedGroupKey(groupId);
        if (key == null) return true;
        return !prefs(context).getBoolean(PREFIX_UNFOLLOWED + key, false);
    }

    public static void setFollowing(@NonNull Context context, @Nullable String groupId, boolean following) {
        String key = scopedGroupKey(groupId);
        if (key == null) return;
        SharedPreferences.Editor editor = prefs(context).edit();
        if (following) {
            editor.remove(PREFIX_UNFOLLOWED + key);
        } else {
            editor.putBoolean(PREFIX_UNFOLLOWED + key, true);
        }
        editor.apply();
    }

    @NonNull
    public static NotificationLevel getNotificationLevel(@NonNull Context context, @Nullable String groupId) {
        String key = scopedGroupKey(groupId);
        if (key == null) return NotificationLevel.HIGHLIGHTS;
        String raw = prefs(context).getString(PREFIX_NOTIF + key, NotificationLevel.HIGHLIGHTS.name());
        try {
            return NotificationLevel.valueOf(raw);
        } catch (IllegalArgumentException ignored) {
            return NotificationLevel.HIGHLIGHTS;
        }
    }

    public static void setNotificationLevel(@NonNull Context context,
                                            @Nullable String groupId,
                                            @NonNull NotificationLevel level) {
        String key = scopedGroupKey(groupId);
        if (key == null) return;
        prefs(context).edit().putString(PREFIX_NOTIF + key, level.name()).apply();
    }

    public static boolean isPinned(@NonNull Context context, @Nullable String groupId) {
        String key = scopedGroupKey(groupId);
        if (key == null) return false;
        return prefs(context).getBoolean(PREFIX_PINNED + key, false);
    }

    public static boolean togglePinned(@NonNull Context context, @Nullable String groupId) {
        String key = scopedGroupKey(groupId);
        if (key == null) return false;
        SharedPreferences sp = prefs(context);
        boolean next = !sp.getBoolean(PREFIX_PINNED + key, false);
        if (next) {
            sp.edit().putBoolean(PREFIX_PINNED + key, true).apply();
        } else {
            sp.edit().remove(PREFIX_PINNED + key).apply();
        }
        return next;
    }

    public static void clearGroupState(@NonNull Context context, @Nullable String groupId) {
        String key = scopedGroupKey(groupId);
        if (key == null) return;
        prefs(context).edit()
                .remove(PREFIX_UNFOLLOWED + key)
                .remove(PREFIX_NOTIF + key)
                .remove(PREFIX_PINNED + key)
                .apply();
    }

    public static synchronized void clearAccountState(@NonNull Context context,
                                                      @Nullable String projectId,
                                                      @Nullable String uid) {
        if (projectId == null || projectId.isEmpty() || uid == null || uid.isEmpty()) return;
        String ownerPrefix = projectId + ":" + uid + ":";
        SharedPreferences sp = prefs(context);
        SharedPreferences.Editor editor = sp.edit();
        for (String key : sp.getAll().keySet()) {
            if (key.startsWith(PREFIX_UNFOLLOWED + ownerPrefix)
                    || key.startsWith(PREFIX_NOTIF + ownerPrefix)
                    || key.startsWith(PREFIX_PINNED + ownerPrefix)) {
                editor.remove(key);
            }
        }
        editor.commit();
    }
}
