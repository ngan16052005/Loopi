package com.campus.share.data;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.campus.share.R;
import com.campus.share.model.PublicProfile;
import com.campus.share.utils.ListingText;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Source;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Synchronizes public user avatars and cloud reputation scores via {@code publicProfiles/{uid}}.
 * Keeps avatars compact JPEG data URLs (<= 64 KiB) so they display across devices without requiring
 * separate cloud bucket provisioning.
 */
public final class PublicProfileRepository {

    private static final int AVATAR_MAX_DIM = 256;
    private static final int AVATAR_MAX_RAW_BYTES = 64 * 1024;
    private static final long AVATAR_MAX_SOURCE_BYTES = 25L * 1024 * 1024;
    private static final long CACHE_TTL_MS = 3 * 60 * 1000L;

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "loopi-public-profile");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final ConcurrentHashMap<String, CachedEntry> CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Task<PublicProfile>> IN_FLIGHT = new ConcurrentHashMap<>();

    private static final class CachedEntry {
        final PublicProfile profile;
        final long fetchedAt;

        CachedEntry(PublicProfile profile, long fetchedAt) {
            this.profile = profile;
            this.fetchedAt = fetchedAt;
        }
    }

    private PublicProfileRepository() {}

    @Nullable
    private static FirebaseFirestore defaultFirestore() {
        try {
            return FirebaseFirestore.getInstance(FirebaseApp.getInstance());
        } catch (IllegalStateException unavailable) {
            return null;
        }
    }

    @Nullable
    public static PublicProfile peekCached(@Nullable String uid) {
        if (uid == null || uid.trim().isEmpty()) return null;
        CachedEntry entry = CACHE.get(uid.trim());
        return entry == null ? null : entry.profile;
    }

    public static void invalidateCache(@Nullable String uid) {
        if (uid == null || uid.trim().isEmpty()) return;
        String cleanUid = uid.trim();
        CACHE.remove(cleanUid);
        IN_FLIGHT.remove(cleanUid);
    }

    public static Task<PublicProfile> load(@NonNull String uid, boolean forceRefresh) {
        String cleanUid = uid.trim();
        if (cleanUid.isEmpty()) {
            return Tasks.forResult(null);
        }
        CachedEntry cached = CACHE.get(cleanUid);
        if (!forceRefresh && cached != null
                && (System.currentTimeMillis() - cached.fetchedAt) < CACHE_TTL_MS) {
            return Tasks.forResult(cached.profile);
        }
        if (!forceRefresh) {
            Task<PublicProfile> existing = IN_FLIGHT.get(cleanUid);
            if (existing != null) {
                return existing;
            }
        }
        FirebaseFirestore firestore = defaultFirestore();
        if (firestore == null) return Tasks.forResult(null);
        Task<PublicProfile> request = firestore.collection("publicProfiles").document(cleanUid)
                .get(forceRefresh ? Source.SERVER : Source.DEFAULT)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) {
                        return cached != null ? cached.profile : null;
                    }
                    PublicProfile parsed = fromSnapshot(task.getResult());
                    if (parsed != null) {
                        CACHE.put(cleanUid, new CachedEntry(parsed, System.currentTimeMillis()));
                    }
                    return parsed;
                });
        if (!forceRefresh) {
            Task<PublicProfile> prior = IN_FLIGHT.putIfAbsent(cleanUid, request);
            if (prior != null) {
                return prior;
            }
            request.addOnCompleteListener(done -> IN_FLIGHT.remove(cleanUid, request));
        }
        return request;
    }

    /**
     * Binds either a cloud-synced avatar image or crisp text initials into an avatar pair.
     * ViewHolder recycling safe via tag guard on {@code imageView}.
     */
    public static void bindAvatar(@NonNull Context context,
                                  @Nullable String uid,
                                  @Nullable String fallbackName,
                                  @Nullable ImageView imageView,
                                  @Nullable TextView initialsView) {
        String safeName = fallbackName == null ? "" : fallbackName.trim();
        String init = ListingText.initials(safeName);
        String safeInitials = init.isEmpty() ? "L" : init;

        if (initialsView != null) {
            initialsView.setText(safeInitials);
            initialsView.setVisibility(View.VISIBLE);
        }
        if (imageView == null) return;

        if (isContextUsableForGlide(imageView.getContext())) {
            Glide.with(imageView).clear(imageView);
        }
        imageView.setImageDrawable(null);
        imageView.setVisibility(View.GONE);

        String cleanUid = uid == null ? "" : uid.trim();
        imageView.setTag(R.id.tag_avatar_uid, cleanUid);
        if (cleanUid.isEmpty()) return;

        PublicProfile cached = peekCached(cleanUid);
        if (cached != null) {
            if (cached.hasAvatar()) {
                applyAvatarImage(cached.getAvatarUrl(), imageView, initialsView);
            }
            return;
        }

        load(cleanUid, false).addOnSuccessListener(profile -> MAIN.post(() -> {
            if (!isContextUsableForGlide(imageView.getContext())) return;
            Object tag = imageView.getTag(R.id.tag_avatar_uid);
            if (!(tag instanceof String) || !cleanUid.equals(tag)) return;
            if (profile != null && profile.hasAvatar()) {
                applyAvatarImage(profile.getAvatarUrl(), imageView, initialsView);
            }
        }));
    }

    private static void applyAvatarImage(@NonNull String avatarUrl,
                                         @NonNull ImageView imageView,
                                         @Nullable TextView initialsView) {
        if (!isContextUsableForGlide(imageView.getContext())) return;
        imageView.setVisibility(View.VISIBLE);
        if (initialsView != null) {
            initialsView.setVisibility(View.GONE);
        }
        Glide.with(imageView)
                .load(avatarUrl)
                .centerCrop()
                .into(imageView);
    }

    private static boolean isContextUsableForGlide(@Nullable Context context) {
        Context cur = context;
        while (cur instanceof ContextWrapper) {
            if (cur instanceof Activity) {
                Activity activity = (Activity) cur;
                return !activity.isFinishing() && !activity.isDestroyed();
            }
            cur = ((ContextWrapper) cur).getBaseContext();
        }
        return cur != null;
    }

    @NonNull
    private static String normalizeDisplayName(@Nullable String raw) {
        if (raw == null) return "Thành viên Loopi";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "Thành viên Loopi";
        return trimmed.length() <= 80 ? trimmed : trimmed.substring(0, 80);
    }

    /**
     * Encodes any selected local image into a compact <=64KB JPEG data URL on a background thread
     * and publishes {@code displayName + avatarUrl} to {@code publicProfiles/{uid}}.
     */
    public static Task<PublicProfile> syncMyPublicProfile(@NonNull Context context,
                                                            @NonNull String uid,
                                                            @NonNull String displayName,
                                                            @Nullable String localOrRemoteAvatar) {
        String cleanUid = uid.trim();
        String cleanName = normalizeDisplayName(displayName);
        if (cleanUid.isEmpty()) {
            return Tasks.forException(new IllegalStateException("Chưa đăng nhập."));
        }
        FirebaseFirestore firestore = defaultFirestore();
        if (firestore == null) {
            return Tasks.forException(new IllegalStateException("Dịch vụ chưa sẵn sàng."));
        }
        try {
            FirebaseUser current = FirebaseAuth.getInstance(firestore.getApp()).getCurrentUser();
            if (current == null || !cleanUid.equals(current.getUid())) {
                return Tasks.forException(new IllegalStateException("Phiên đăng nhập không khớp."));
            }
        } catch (IllegalStateException e) {
            return Tasks.forException(e);
        }

        Context appCtx = context.getApplicationContext();
        return Tasks.call(IO, () -> resolveAvatarPayload(appCtx, cleanUid, localOrRemoteAvatar))
                .continueWithTask(encodedTask -> {
                    String avatarUrl = encodedTask.isSuccessful() && encodedTask.getResult() != null
                            ? encodedTask.getResult() : "";
                    DocumentReference ref = firestore.collection("publicProfiles").document(cleanUid);
                    return firestore.runTransaction(tx -> {
                        DocumentSnapshot snap = tx.get(ref);
                        long sum = 0L;
                        long count = 0L;
                        String effectiveAvatar = avatarUrl;
                        if (snap.exists()) {
                            Long existingSum = snap.getLong("ratingSum");
                            Long existingCount = snap.getLong("ratingCount");
                            if (existingSum != null && existingSum >= 0) sum = existingSum;
                            if (existingCount != null && existingCount >= 0) count = existingCount;
                            if (effectiveAvatar.isEmpty()) {
                                String existingUrl = snap.getString("avatarUrl");
                                if (existingUrl != null) effectiveAvatar = existingUrl;
                            }
                        }
                        Map<String, Object> payload = new HashMap<>();
                        payload.put("uid", cleanUid);
                        payload.put("displayName", cleanName);
                        payload.put("avatarUrl", effectiveAvatar);
                        payload.put("ratingSum", sum);
                        payload.put("ratingCount", count);
                        payload.put("updatedAt", FieldValue.serverTimestamp());
                        tx.set(ref, payload);
                        return new PublicProfile(cleanUid, cleanName, effectiveAvatar, sum, count);
                    });
                })
                .continueWith(task -> {
                    if (!task.isSuccessful()) {
                        Exception ex = task.getException();
                        throw ex != null ? ex : new Exception("Không thể đồng bộ hồ sơ công khai.");
                    }
                    PublicProfile result = task.getResult();
                    if (result != null) {
                        CACHE.put(cleanUid, new CachedEntry(result, System.currentTimeMillis()));
                    }
                    return result;
                });
    }

    public static Task<Integer> loadMyRatingForSeller(@NonNull String sellerUid,
                                                      @NonNull String raterUid) {
        String sUid = sellerUid.trim();
        String rUid = raterUid.trim();
        if (sUid.isEmpty() || rUid.isEmpty() || sUid.equals(rUid)) {
            return Tasks.forResult(0);
        }
        FirebaseFirestore firestore = defaultFirestore();
        if (firestore == null) return Tasks.forResult(0);
        return firestore.collection("publicProfiles").document(sUid)
                .collection("ratings").document(rUid)
                .get(Source.SERVER)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null || !task.getResult().exists()) {
                        return 0;
                    }
                    Long score = task.getResult().getLong("score");
                    return score == null ? 0 : Math.max(0, Math.min(5, score.intValue()));
                });
    }

    public static Task<PublicProfile> submitRating(@NonNull String sellerUid,
                                                   @NonNull String sellerDisplayName,
                                                   @NonNull String raterUid,
                                                   @NonNull String raterName,
                                                   int stars) {
        int clamped = Math.max(1, Math.min(5, stars));
        String sUid = sellerUid.trim();
        String rUid = raterUid.trim();
        if (sUid.isEmpty() || rUid.isEmpty() || sUid.equals(rUid)) {
            return Tasks.forException(new IllegalArgumentException("Không thể tự đánh giá chính mình."));
        }
        FirebaseFirestore firestore = defaultFirestore();
        if (firestore == null) {
            return Tasks.forException(new IllegalStateException("Dịch vụ chưa sẵn sàng."));
        }
        String cleanSellerName = normalizeDisplayName(sellerDisplayName);
        String cleanRaterName = normalizeDisplayName(raterName);

        DocumentReference profileRef = firestore.collection("publicProfiles").document(sUid);
        DocumentReference ratingRef = profileRef.collection("ratings").document(rUid);

        return firestore.runTransaction(tx -> {
            DocumentSnapshot profileSnap = tx.get(profileRef);
            DocumentSnapshot ratingSnap = tx.get(ratingRef);

            long prevScore = 0L;
            if (ratingSnap.exists()) {
                Long old = ratingSnap.getLong("score");
                if (old != null && old >= 1 && old <= 5) prevScore = old;
            }

            long oldSum = 0L;
            long oldCount = 0L;
            String avatarUrl = "";
            String resolvedSellerName = cleanSellerName;
            if (profileSnap.exists()) {
                Long s = profileSnap.getLong("ratingSum");
                Long c = profileSnap.getLong("ratingCount");
                if (s != null && s >= 0) oldSum = s;
                if (c != null && c >= 0) oldCount = c;
                String existingAvatar = profileSnap.getString("avatarUrl");
                if (existingAvatar != null) avatarUrl = existingAvatar;
                String existingName = profileSnap.getString("displayName");
                if (existingName != null && !existingName.trim().isEmpty()) {
                    resolvedSellerName = existingName.trim();
                }
            }

            long newCount = ratingSnap.exists() ? oldCount : oldCount + 1L;
            long newSum = Math.max(0L, oldSum - prevScore + clamped);

            Map<String, Object> ratingPayload = new HashMap<>();
            ratingPayload.put("raterUid", rUid);
            ratingPayload.put("raterName", cleanRaterName);
            ratingPayload.put("score", clamped);
            ratingPayload.put("updatedAt", FieldValue.serverTimestamp());

            if (!profileSnap.exists()) {
                Map<String, Object> bootstrap = new HashMap<>();
                bootstrap.put("uid", sUid);
                bootstrap.put("displayName", resolvedSellerName);
                bootstrap.put("avatarUrl", "");
                bootstrap.put("ratingSum", newSum);
                bootstrap.put("ratingCount", newCount);
                bootstrap.put("updatedAt", FieldValue.serverTimestamp());
                tx.set(profileRef, bootstrap);
            } else {
                Map<String, Object> profileUpdates = new HashMap<>();
                profileUpdates.put("ratingSum", newSum);
                profileUpdates.put("ratingCount", newCount);
                profileUpdates.put("updatedAt", FieldValue.serverTimestamp());
                tx.update(profileRef, profileUpdates);
            }
            tx.set(ratingRef, ratingPayload);
            return new PublicProfile(sUid, resolvedSellerName, avatarUrl, newSum, newCount);
        }).continueWith(task -> {
            if (!task.isSuccessful()) {
                Exception ex = task.getException();
                throw ex != null ? ex : new Exception("Chưa thể gửi đánh giá lúc này.");
            }
            PublicProfile updated = task.getResult();
            if (updated != null) {
                CACHE.put(sUid, new CachedEntry(updated, System.currentTimeMillis()));
            }
            return updated;
        });
    }

    @NonNull
    private static String resolveAvatarPayload(@NonNull Context context,
                                               @NonNull String uid,
                                               @Nullable String source) {
        if (source == null || source.trim().isEmpty()) {
            PublicProfile cached = peekCached(uid);
            return cached != null ? cached.getAvatarUrl() : "";
        }
        String trimmed = source.trim();
        if (trimmed.startsWith("data:image/jpeg;base64,") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        try (InputStream stream = context.getContentResolver().openInputStream(Uri.parse(trimmed))) {
            if (stream == null) return "";
            byte[] raw = readAll(stream);
            if (raw == null || raw.length == 0) return "";
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(raw, 0, raw.length, bounds);
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            if (maxDim <= 0) return "";
            int sample = 1;
            while (maxDim / sample > AVATAR_MAX_DIM * 2) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap decoded = null;
            Bitmap square = null;
            try {
                decoded = BitmapFactory.decodeByteArray(raw, 0, raw.length, opts);
                if (decoded == null) return "";
                square = centerCropAndScale(decoded, AVATAR_MAX_DIM);
                if (square != decoded) {
                    decoded.recycle();
                    decoded = null;
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int quality = 82;
                do {
                    out.reset();
                    square.compress(Bitmap.CompressFormat.JPEG, quality, out);
                    quality -= 10;
                } while (out.size() > AVATAR_MAX_RAW_BYTES && quality >= 32);
                if (out.size() > AVATAR_MAX_RAW_BYTES) return "";
                return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
            } finally {
                if (square != null && !square.isRecycled()) square.recycle();
                if (decoded != null && !decoded.isRecycled()) decoded.recycle();
            }
        } catch (Exception ignored) {
            return "";
        }
    }

    private static Bitmap centerCropAndScale(@NonNull Bitmap src, int targetSize) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= 0 || h <= 0) return src;
        int crop = Math.min(w, h);
        int x = (w - crop) / 2;
        int y = (h - crop) / 2;
        Bitmap cropped = Bitmap.createBitmap(src, x, y, crop, crop);
        if (crop <= targetSize) return cropped;
        Bitmap scaled = Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true);
        if (scaled != cropped) cropped.recycle();
        return scaled;
    }

    @Nullable
    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (out.size() + (long) n > AVATAR_MAX_SOURCE_BYTES) {
                return null;
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    @Nullable
    private static PublicProfile fromSnapshot(@NonNull DocumentSnapshot snap) {
        if (!snap.exists()) return null;
        String uid = snap.getString("uid");
        if (uid == null || uid.trim().isEmpty()) uid = snap.getId();
        String name = snap.getString("displayName");
        String avatar = snap.getString("avatarUrl");
        Long sum = snap.getLong("ratingSum");
        Long count = snap.getLong("ratingCount");
        return new PublicProfile(
                uid,
                name == null ? "Thành viên Loopi" : name,
                avatar == null ? "" : avatar,
                sum == null ? 0L : sum,
                count == null ? 0L : count
        );
    }
}
