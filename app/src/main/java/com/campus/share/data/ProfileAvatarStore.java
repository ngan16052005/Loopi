package com.campus.share.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Device-only avatars isolated from the demo profile and every other account. */
public final class ProfileAvatarStore {
    private static final String PREFERENCES = "account_avatars_v1";
    private static final Pattern PRIVATE_AVATAR_FILE = Pattern.compile("avatar_[A-Za-z0-9-]+\\.jpg");
    private ProfileAvatarStore() {}

    public static String get(Context context) {
        try {
            return get(context, FirebaseApp.getInstance());
        } catch (IllegalStateException unconfigured) {
            return "";
        }
    }

    public static String get(Context context, FirebaseApp app) {
        String key = currentKey(app);
        return key == null ? "" : context.getApplicationContext()
                .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(key, "");
    }

    public static void save(Context context, String localUri) {
        try {
            save(context, FirebaseApp.getInstance(), localUri);
        } catch (IllegalStateException unconfigured) {
            // No configured account can own an avatar yet.
        }
    }

    public static void save(Context context, FirebaseApp app, String localUri) {
        String key = currentKey(app);
        if (key == null) return;
        Context appContext = context.getApplicationContext();
        SharedPreferences prefs = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        String next = localUri == null ? "" : localUri;
        String previous = prefs.getString(key, "");
        prefs.edit().putString(key, next).apply();
        if (previous != null && !previous.isEmpty() && !previous.equals(next)) {
            deleteSupersededPrivateAvatar(appContext, prefs, previous);
        }
    }

    private static void deleteSupersededPrivateAvatar(Context appContext, SharedPreferences prefs, String previousUri) {
        try {
            Uri uri = Uri.parse(previousUri);
            if (!"file".equals(uri.getScheme()) || (uri.getAuthority() != null && !uri.getAuthority().isEmpty())
                    || uri.getQuery() != null || uri.getFragment() != null) return;
            String path = uri.getPath();
            if (path == null) return;
            File candidate = new File(path).getCanonicalFile();
            File privateFiles = appContext.getFilesDir().getCanonicalFile();
            if (!privateFiles.equals(candidate.getParentFile()) || !candidate.isFile()) return;
            String filename = candidate.getName();
            if (!PRIVATE_AVATAR_FILE.matcher(filename).matches()) return;
            for (Object value : prefs.getAll().values()) {
                if (value instanceof String && ((String) value).contains(filename)) return;
            }
            String guestAvatar = MockDataRepository.getUserAvatarUri();
            if (guestAvatar != null && guestAvatar.contains(filename)) return;
            candidate.delete();
        } catch (IOException | RuntimeException ignored) {
            // Best-effort cleanup only for verified unreferenced app-private avatar files.
        }
    }

    public static void clear(Context context, FirebaseApp app, String uid) {
        clearAndGetPrevious(context, app, uid);
    }

    /** Returns only this account's former reference for conservative app-private file cleanup. */
    public static String clearAndGetPrevious(Context context, FirebaseApp app, String uid) {
        String key = keyForUid(app, uid);
        if (key == null) return "";
        SharedPreferences preferences = context.getApplicationContext()
                .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        Object previous = preferences.getAll().get(key);
        boolean removed = preferences.edit().remove(key).commit();
        return removed && previous instanceof String ? (String) previous : "";
    }

    private static String currentKey(FirebaseApp app) {
        try {
            FirebaseUser user = FirebaseAuth.getInstance(app).getCurrentUser();
            if (user == null) return null;
            return keyForUid(app, user.getUid());
        } catch (IllegalStateException unconfigured) {
            return null;
        }
    }

    private static String keyForUid(FirebaseApp app, String uid) {
        if (app == null || uid == null || uid.isEmpty()) return null;
        String projectId = app.getOptions().getProjectId();
        if (projectId == null || projectId.isEmpty()) return null;
        String identity = projectId + "\n" + uid;
        return Base64.encodeToString(identity.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP | Base64.URL_SAFE);
    }
}
