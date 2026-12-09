package com.campus.share.auth;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;

import com.campus.share.data.ProfileAvatarStore;
import com.campus.share.ui.chat.ChatUiState;
import com.campus.share.ui.groups.GroupMemberPreferences;
import com.google.firebase.FirebaseApp;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Runs only after confirmed Auth deletion. Shared/legacy caches have no owner and are retained. */
final class AccountLocalDataCleaner {
    private static final Pattern PRIVATE_MEDIA_FILE =
            Pattern.compile("(?:avatar_[A-Za-z0-9-]+\\.jpg|post_img_[A-Za-z0-9-]+\\.img)");

    private AccountLocalDataCleaner() {}

    static synchronized void clear(Context context, FirebaseApp app, String uid) {
        try { clearSafely(context, app, uid); }
        catch (RuntimeException unavailableLocalStorage) {
            // Auth deletion already succeeded. Never misreport it or touch a different account.
        }
    }

    private static void clearSafely(Context context, FirebaseApp app, String uid) {
        if (context == null || app == null || uid == null || uid.isEmpty()) return;
        final String project;
        try { project = app.getOptions().getProjectId(); }
        catch (IllegalStateException unavailable) { return; }
        if (project == null || project.isEmpty()) return;
        Context target = context.getApplicationContext();
        String draft = "post_draft_v1_" + Base64.encodeToString((project + ":" + uid)
                .getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP | Base64.URL_SAFE);
        Set<String> ownedPrefs = new HashSet<>();
        ownedPrefs.add(draft);
        File preferencesDirectory = new File(target.getApplicationInfo().dataDir, "shared_prefs");
        File[] preferenceFiles = preferencesDirectory.listFiles();
        if (preferenceFiles != null) {
            for (File file : preferenceFiles) {
                String name = file.getName();
                if (name.startsWith("post_edit_draft_") && name.endsWith("_" + draft + ".xml")) {
                    ownedPrefs.add(name.substring(0, name.length() - 4));
                }
            }
        }
        Set<File> candidates = new HashSet<>();
        boolean preferencesCleared = true;
        addCandidate(target, candidates, ProfileAvatarStore.clearAndGetPrevious(target, app, uid));
        for (String preferences : ownedPrefs) {
            SharedPreferences prefs = target.getSharedPreferences(preferences, Context.MODE_PRIVATE);
            Object images = prefs.getAll().get("images");
            if (images instanceof String) {
                try {
                    JsonElement values = JsonParser.parseString((String) images);
                    if (values.isJsonArray()) for (JsonElement image : values.getAsJsonArray()) {
                        if (image.isJsonPrimitive() && image.getAsJsonPrimitive().isString()) {
                            addCandidate(target, candidates, image.getAsString());
                        }
                    }
                } catch (RuntimeException invalidDraft) { /* Never broaden file cleanup on malformed data. */ }
            }
            preferencesCleared &= prefs.edit().clear().commit();
        }
        ChatUiState.clearAccountState(target, project, uid);
        GroupMemberPreferences.clearAccountState(target, project, uid);
        SavedAccountsStore.removeByUid(target, app, uid);
        target.getSharedPreferences("email_verification_resend_v1", Context.MODE_PRIVATE)
                .edit().remove("sent_at_" + uid).commit();
        // Files are UUIDs in a shared directory. Keep anything referenced by any other preferences,
        // including legacy JSON caches. Never sweep the directory or delete provider/content URIs.
        for (File candidate : candidates) {
            if (!preferencesCleared) break;
            if (!isReferenced(target, preferencesDirectory, candidate.getName())) candidate.delete();
        }
    }

    private static void addCandidate(Context context, Set<File> candidates, String source) {
        if (source == null || source.isEmpty()) return;
        try {
            Uri uri = Uri.parse(source);
            if (!"file".equals(uri.getScheme()) || uri.getAuthority() != null
                    && !uri.getAuthority().isEmpty() || uri.getQuery() != null || uri.getFragment() != null) return;
            String path = uri.getPath();
            if (path == null) return;
            File file = new File(path).getCanonicalFile();
            File privateFiles = context.getFilesDir().getCanonicalFile();
            if (!privateFiles.equals(file.getParentFile()) || !file.isFile()) return;
            if (!PRIVATE_MEDIA_FILE.matcher(file.getName()).matches()) return;
            candidates.add(file);
        } catch (IOException | RuntimeException unsafe) { /* A reference is not permission to delete elsewhere. */ }
    }

    private static boolean isReferenced(Context context, File preferencesDirectory, String filename) {
        File[] files = preferencesDirectory.listFiles();
        if (files == null) return true;
        for (File file : files) {
            String name = file.getName();
            if (!name.endsWith(".xml")) continue;
            try {
                SharedPreferences prefs = context.getSharedPreferences(name.substring(0, name.length() - 4),
                        Context.MODE_PRIVATE);
                for (Object value : prefs.getAll().values()) {
                    if (value instanceof String && ((String) value).contains(filename)) return true;
                    if (value instanceof Set<?>) for (Object entry : (Set<?>) value) {
                        if (entry instanceof String && ((String) entry).contains(filename)) return true;
                    }
                }
            } catch (RuntimeException unreadable) { return true; }
        }
        return false;
    }
}
