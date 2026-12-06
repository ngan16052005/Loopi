package com.campus.share.data;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.campus.share.model.NotificationEntry;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class NotificationCenterStore {
    private static final String PREFS = "notification_center_v1";
    private static final String SYNC_PREFS = "notification_sync_fp_v1";
    private static final String KEY_ENTRIES = "entries";
    private static final int MAX_ENTRIES = 100;
    private static final Gson GSON = new Gson();
    private static final Type LIST_TYPE = new TypeToken<ArrayList<NotificationEntry>>() {}.getType();
    private static String cachedEntriesJson;
    private static List<NotificationEntry> cachedEntries;

    private NotificationCenterStore() {}

    public static synchronized void add(Context context, String postId, String title, String body) {
        List<NotificationEntry> entries = readMutableEntries(context);
        entries.add(0, new NotificationEntry(UUID.randomUUID().toString(), postId,
                title, body, System.currentTimeMillis(), false));
        trimAndSave(context, entries);
    }

    /**
     * Upserts a deterministic cloud-synced notification only when its state fingerprint has changed
     * since the last sync, preserving read states and avoiding resurrecting dismissed entries.
     */
    public static synchronized boolean upsertSynced(@NonNull Context context,
                                                    @NonNull String ownerUid,
                                                    @NonNull String stableId,
                                                    @NonNull String fingerprint,
                                                    @NonNull String targetType,
                                                    @NonNull String targetId,
                                                    @NonNull String targetLabel,
                                                    @NonNull String title,
                                                    @NonNull String body,
                                                    long timestamp) {
        SharedPreferences fpPrefs = syncPrefs(context);
        String fpKey = "fp_" + stableId;
        String previousFp = fpPrefs.getString(fpKey, null);
        if (fingerprint.equals(previousFp)) {
            return false;
        }
        fpPrefs.edit().putString(fpKey, fingerprint).apply();

        List<NotificationEntry> entries = readMutableEntries(context);
        entries.removeIf(item -> item != null && stableId.equals(item.getId()));
        String postId = NotificationEntry.TYPE_POST.equals(targetType) ? targetId : "";
        long effectiveTime = timestamp > 0L ? timestamp : System.currentTimeMillis();
        entries.add(0, new NotificationEntry(stableId, postId, title, body, effectiveTime, false,
                targetType, targetId, targetLabel, ownerUid));
        trimAndSave(context, entries);
        return true;
    }

    public static synchronized void markSyncFlag(@NonNull Context context, @NonNull String key) {
        syncPrefs(context).edit().putBoolean("flag_" + key, true).apply();
    }

    public static synchronized boolean consumeSyncFlag(@NonNull Context context, @NonNull String key) {
        SharedPreferences prefs = syncPrefs(context);
        String flagKey = "flag_" + key;
        if (!prefs.getBoolean(flagKey, false)) return false;
        prefs.edit().remove(flagKey).apply();
        return true;
    }

    public static synchronized List<NotificationEntry> getAll(Context context) {
        String currentUid = resolveCurrentUid();
        List<NotificationEntry> raw = readCachedEntries(context);
        List<NotificationEntry> visible = new ArrayList<>(raw.size());
        for (NotificationEntry entry : raw) {
            if (entry != null && entry.visibleForUid(currentUid)) {
                visible.add(copyEntry(entry));
            }
        }
        return visible;
    }

    public static synchronized int getUnreadCount(Context context) {
        String currentUid = resolveCurrentUid();
        int count = 0;
        for (NotificationEntry entry : readCachedEntries(context)) {
            if (entry != null && !entry.isRead() && entry.visibleForUid(currentUid)) {
                count++;
            }
        }
        return count;
    }

    public static synchronized void markRead(Context context, String id) {
        setReadState(context, id, true);
    }

    public static synchronized void toggleRead(Context context, String id) {
        if (id == null || id.isEmpty()) return;
        List<NotificationEntry> entries = readMutableEntries(context);
        boolean changed = false;
        for (NotificationEntry entry : entries) {
            if (entry != null && id.equals(entry.getId())) {
                entry.setRead(!entry.isRead());
                changed = true;
                break;
            }
        }
        if (changed) trimAndSave(context, entries);
    }

    private static void setReadState(Context context, String id, boolean read) {
        if (id == null || id.isEmpty()) return;
        List<NotificationEntry> cached = readCachedEntries(context);
        boolean needsChange = false;
        for (NotificationEntry entry : cached) {
            if (entry != null && id.equals(entry.getId())) {
                needsChange = entry.isRead() != read;
                break;
            }
        }
        if (!needsChange) return;
        List<NotificationEntry> entries = copyEntries(cached);
        for (NotificationEntry entry : entries) {
            if (entry != null && id.equals(entry.getId())) {
                entry.setRead(read);
                break;
            }
        }
        trimAndSave(context, entries);
    }

    public static synchronized void markAllRead(Context context) {
        String currentUid = resolveCurrentUid();
        List<NotificationEntry> cached = readCachedEntries(context);
        boolean needsChange = false;
        for (NotificationEntry entry : cached) {
            if (entry != null && entry.visibleForUid(currentUid) && !entry.isRead()) {
                needsChange = true;
                break;
            }
        }
        if (!needsChange) return;
        List<NotificationEntry> entries = copyEntries(cached);
        for (NotificationEntry entry : entries) {
            if (entry != null && entry.visibleForUid(currentUid)) {
                entry.setRead(true);
            }
        }
        trimAndSave(context, entries);
    }

    public static synchronized void deleteEntry(Context context, String id) {
        if (id == null || id.isEmpty()) return;
        List<NotificationEntry> entries = readMutableEntries(context);
        if (entries.removeIf(entry -> entry != null && id.equals(entry.getId()))) {
            trimAndSave(context, entries);
        }
    }

    public static synchronized int clearRead(Context context) {
        String currentUid = resolveCurrentUid();
        List<NotificationEntry> entries = readMutableEntries(context);
        int before = entries.size();
        entries.removeIf(entry -> entry != null && entry.isRead() && entry.visibleForUid(currentUid));
        int removed = before - entries.size();
        if (removed > 0) {
            trimAndSave(context, entries);
        }
        return removed;
    }

    private static List<NotificationEntry> readCachedEntries(Context context) {
        String json = prefs(context).getString(KEY_ENTRIES, "[]");
        if (json == null) json = "[]";
        if (json.equals(cachedEntriesJson) && cachedEntries != null) {
            return cachedEntries;
        }
        List<NotificationEntry> parsed;
        try {
            parsed = GSON.fromJson(json, LIST_TYPE);
        } catch (RuntimeException malformed) {
            parsed = null;
        }
        cachedEntries = parsed == null ? new ArrayList<>() : parsed;
        cachedEntriesJson = json;
        return cachedEntries;
    }

    private static List<NotificationEntry> readMutableEntries(Context context) {
        return copyEntries(readCachedEntries(context));
    }

    private static List<NotificationEntry> copyEntries(List<NotificationEntry> source) {
        List<NotificationEntry> copy = new ArrayList<>(source.size());
        for (NotificationEntry entry : source) {
            if (entry != null) copy.add(copyEntry(entry));
        }
        return copy;
    }

    private static NotificationEntry copyEntry(NotificationEntry entry) {
        return new NotificationEntry(
                entry.getId(),
                entry.getPostId(),
                entry.getTitle(),
                entry.getBody(),
                entry.getCreatedAt(),
                entry.isRead(),
                entry.getTargetType(),
                entry.getTargetId(),
                entry.getTargetLabel(),
                entry.getOwnerUid()
        );
    }

    private static void trimAndSave(Context context, List<NotificationEntry> entries) {
        List<NotificationEntry> trimmed = entries.size() > MAX_ENTRIES
                ? new ArrayList<>(entries.subList(0, MAX_ENTRIES))
                : entries;
        String json = GSON.toJson(trimmed);
        prefs(context).edit().putString(KEY_ENTRIES, json).apply();
        cachedEntriesJson = json;
        cachedEntries = trimmed;
    }

    @Nullable
    private static String resolveCurrentUid() {
        try {
            FirebaseUser user = FirebaseAuth.getInstance(FirebaseApp.getInstance()).getCurrentUser();
            return user == null ? null : user.getUid();
        } catch (IllegalStateException ignored) {
            return null;
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static SharedPreferences syncPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE);
    }
}
