package com.campus.share.data;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.campus.share.R;
import com.campus.share.model.MarketplaceOrderEvent;
import com.campus.share.model.P2pOrderRecord;
import com.campus.share.model.PostItem;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Per-account persistent cache of P2P Marketplace orders ("Đơn mua & đơn bán"),
 * kept strictly scoped by signed-in UID (empty for Guest sessions).
 */
public final class P2pOrderStore {
    private static final String PREF_NAME = "loopi_p2p_orders_v1";
    private static final int MAX_RECORDS_PER_USER = 60;
    private static final Object CACHE_LOCK = new Object();
    private static String cachedKey;
    private static String cachedRaw;
    private static List<P2pOrderRecord> cachedRecords;

    private P2pOrderStore() {}

    @NonNull
    public static List<P2pOrderRecord> loadAll(@NonNull Context context, @Nullable String uid) {
        return new ArrayList<>(loadCached(context, uid));
    }

    @NonNull
    private static List<P2pOrderRecord> loadCached(@NonNull Context context, @Nullable String uid) {
        String key = scopeKey(uid);
        if (key == null) return Collections.emptyList();
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String raw = prefs.getString(key, "");
        if (raw == null || raw.trim().isEmpty()) return Collections.emptyList();

        synchronized (CACHE_LOCK) {
            if (key.equals(cachedKey) && raw.equals(cachedRaw) && cachedRecords != null) {
                return cachedRecords;
            }
        }

        List<P2pOrderRecord> list = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                String orderId = o.optString("orderId", "").trim();
                String postId = o.optString("postId", "").trim();
                if (orderId.isEmpty() || postId.isEmpty()) continue;

                PostItem.PostType type = PostItem.PostType.DO_CU;
                try {
                    type = PostItem.PostType.valueOf(o.optString("postType", PostItem.PostType.DO_CU.name()));
                } catch (IllegalArgumentException ignored) {}

                MarketplaceOrderEvent.Status status = MarketplaceOrderEvent.Status.PENDING;
                try {
                    status = MarketplaceOrderEvent.Status.valueOf(o.optString("status", MarketplaceOrderEvent.Status.PENDING.name()));
                } catch (IllegalArgumentException ignored) {}

                P2pOrderRecord.Role role = P2pOrderRecord.Role.BUYER;
                try {
                    role = P2pOrderRecord.Role.valueOf(o.optString("role", P2pOrderRecord.Role.BUYER.name()));
                } catch (IllegalArgumentException ignored) {}

                list.add(new P2pOrderRecord(
                        orderId,
                        o.optString("roomId", ""),
                        postId,
                        o.optString("listingTitle", ""),
                        o.optString("listingPhotoUrl", ""),
                        o.optInt("listingPhotoResId", R.drawable.ic_post_desk_lamp),
                        type,
                        o.optString("priceText", ""),
                        MarketplaceOrderEvent.DeliveryMethod.fromCode(o.optString("deliveryMethod", "")),
                        o.optString("address", ""),
                        o.optString("note", ""),
                        status,
                        role,
                        o.optString("peerName", "Người dùng"),
                        o.optString("peerUid", ""),
                        o.optString("peerPhone", ""),
                        o.optBoolean("cloudBacked", false),
                        o.optLong("updatedAt", 0L)
                ));
            }
        } catch (JSONException ignored) {
            return Collections.emptyList();
        }
        Collections.sort(list, (a, b) -> Long.compare(b.updatedAt, a.updatedAt));
        List<P2pOrderRecord> immutable = Collections.unmodifiableList(list);
        synchronized (CACHE_LOCK) {
            cachedKey = key;
            cachedRaw = raw;
            cachedRecords = immutable;
        }
        return immutable;
    }

    public static void upsert(@NonNull Context context,
                              @Nullable String uid,
                              @NonNull P2pOrderRecord record) {
        String key = scopeKey(uid);
        if (key == null) return;
        List<P2pOrderRecord> existing = loadCached(context, uid);
        List<P2pOrderRecord> updated = new ArrayList<>(Math.min(existing.size() + 1, MAX_RECORDS_PER_USER));
        updated.add(record);
        for (P2pOrderRecord item : existing) {
            if (!item.orderId.equals(record.orderId)) {
                updated.add(item);
            }
            if (updated.size() >= MAX_RECORDS_PER_USER) break;
        }
        save(context, key, updated);
    }

    public static int countActive(@NonNull Context context, @Nullable String uid) {
        int active = 0;
        for (P2pOrderRecord record : loadCached(context, uid)) {
            if (record.status.isActive()) active++;
        }
        return active;
    }

    public static int countAll(@NonNull Context context, @Nullable String uid) {
        return loadCached(context, uid).size();
    }

    public static void clearScope(@NonNull Context context, @Nullable String uid) {
        String key = scopeKey(uid);
        if (key == null) return;
        context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(key)
                .apply();
        synchronized (CACHE_LOCK) {
            if (key.equals(cachedKey)) {
                cachedKey = null;
                cachedRaw = null;
                cachedRecords = null;
            }
        }
    }

    @Nullable
    private static String scopeKey(@Nullable String uid) {
        if (uid == null || uid.trim().isEmpty()) return null;
        return "orders_" + uid.trim();
    }

    private static void save(@NonNull Context context,
                             @NonNull String key,
                             @NonNull List<P2pOrderRecord> records) {
        JSONArray array = new JSONArray();
        for (P2pOrderRecord r : records) {
            try {
                JSONObject o = new JSONObject();
                o.put("orderId", r.orderId);
                o.put("roomId", r.roomId);
                o.put("postId", r.postId);
                o.put("listingTitle", r.listingTitle);
                o.put("listingPhotoUrl", r.listingPhotoUrl);
                o.put("listingPhotoResId", r.listingPhotoResId);
                o.put("postType", r.postType.name());
                o.put("priceText", r.priceText);
                o.put("deliveryMethod", r.deliveryMethod.name());
                o.put("address", r.address);
                o.put("note", r.note);
                o.put("status", r.status.name());
                o.put("role", r.role.name());
                o.put("peerName", r.peerName);
                o.put("peerUid", r.peerUid);
                o.put("peerPhone", r.peerPhone);
                o.put("cloudBacked", r.cloudBacked);
                o.put("updatedAt", r.updatedAt);
                array.put(o);
            } catch (JSONException ignored) {}
        }
        String serialized = array.toString();
        context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(key, serialized)
                .apply();
        List<P2pOrderRecord> sorted = new ArrayList<>(records);
        Collections.sort(sorted, (a, b) -> Long.compare(b.updatedAt, a.updatedAt));
        synchronized (CACHE_LOCK) {
            cachedKey = key;
            cachedRaw = serialized;
            cachedRecords = Collections.unmodifiableList(sorted);
        }
    }
}
