package com.campus.share.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.campus.share.R;
import com.campus.share.model.ListingPhotoRef;
import com.campus.share.model.PostItem;
import com.campus.share.utils.RelativeTimeText;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.Transaction;

import java.io.IOException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/** Firestore persistence for public community listings across Loopi's pillars. */
public final class MarketplaceListingRepository {
    private static final String COLLECTION = "listings";
    private static final int PAGE_SIZE = 50;
    public static final int STREAM_PAGE_SIZE = 12;
    public static final long MAX_PRICE_AMOUNT = 100_000_000_000L;
    public static final int MAX_LOCATION_LENGTH = 160;
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String STATUS_SOLD = "SOLD";
    public static final String STATUS_REMOVED = "REMOVED";
    public static final String TAG_REMOVED_VIOLATION = "Đã gỡ do vi phạm";
    public static final String TAG_PENDING_REVIEW = "Chờ kiểm duyệt";
    private static final int COLOR_PENDING_REVIEW = 0xFFB54708;
    private static final int COLOR_REMOVED = 0xFFC62828;
    private static final int COLOR_SOLD = 0xFF6A707C;
    private static final int COLOR_EXCHANGE = 0xFF6A3EA1;
    private static final int COLOR_LOST = 0xFFEB3030;
    private static final int COLOR_FOUND = 0xFF2F80ED;
    private static final int COLOR_ACTIVE = 0xFF27AE60;
    private static final int COLOR_GIVEAWAY = 0xFFFF6B2C;
    private static final long ACTIVE_CACHE_TTL_MS = 30_000L;
    private static final Object ACTIVE_CACHE_LOCK = new Object();
    // A named emulator/staging client must never reuse another Firebase app's snapshot.
    private static final Map<FirebaseFirestore, ActiveListingCache> ACTIVE_CACHES = new WeakHashMap<>();

    private final FirebaseFirestore firestore;
    private final FirebaseAuth auth;
    private final String projectId;

    public MarketplaceListingRepository() {
        this(FirebaseFirestore.getInstance());
    }

    public MarketplaceListingRepository(FirebaseFirestore firestore) {
        this.firestore = firestore;
        this.auth = FirebaseAuth.getInstance(firestore.getApp());
        this.projectId = firestore.getApp().getOptions().getProjectId();
    }

    public Task<List<PostItem>> loadActiveListings() {
        return loadActiveListings(false);
    }

    /** Synchronously returns cached active listings when fresh, avoiding empty flashes on rotation or tab switches. */
    @Nullable
    public List<PostItem> peekCachedActiveListings() {
        synchronized (ACTIVE_CACHE_LOCK) {
            ActiveListingCache cached = ACTIVE_CACHES.get(firestore);
            if (cached != null && System.currentTimeMillis() - cached.loadedAt < ACTIVE_CACHE_TTL_MS) {
                return withCurrentOwnership(cached.posts, currentUid());
            }
            return null;
        }
    }

    public static List<PostItem> filterApprovedForPublicFeed(@Nullable List<PostItem> posts) {
        List<PostItem> filtered = new ArrayList<>();
        if (posts == null) return filtered;
        for (PostItem post : posts) {
            if (post != null && post.isApprovedForPublicFeed()) {
                filtered.add(post);
            }
        }
        return filtered;
    }

    /** Cached results are at most 30 seconds old; explicit retries request the server. */
    public Task<List<PostItem>> loadActiveListings(boolean forceRefresh) {
        synchronized (ACTIVE_CACHE_LOCK) {
            ActiveListingCache cached = ACTIVE_CACHES.get(firestore);
            if (!forceRefresh && cached != null && System.currentTimeMillis() - cached.loadedAt < ACTIVE_CACHE_TTL_MS) {
                return Tasks.forResult(withCurrentOwnership(cached.posts, currentUid()));
            }
        }
        return listings().whereEqualTo("status", STATUS_ACTIVE)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(PAGE_SIZE)
                .get(Source.SERVER)
                .continueWith(task -> {
                    if (!task.isSuccessful()) throw taskError(task.getException());
                    List<DocumentSnapshot> docs = task.getResult().getDocuments();
                    List<PostItem> result = new ArrayList<>(docs.size());
                    String currentUid = currentUid();
                    for (DocumentSnapshot snapshot : docs) {
                        PostItem post = fromDocument(snapshot, currentUid);
                        if (post != null) result.add(post);
                    }
                    synchronized (ACTIVE_CACHE_LOCK) {
                        ACTIVE_CACHES.put(firestore, new ActiveListingCache(projectId, result));
                    }
                    return result;
                });
    }

    /** Cursor page result returned by {@link #loadActiveListingsPage(DocumentSnapshot, int)}. */
    public static final class ListingPage {
        @NonNull public final List<PostItem> posts;
        @Nullable public final DocumentSnapshot lastCursor;
        public final boolean hasMore;

        public ListingPage(@NonNull List<PostItem> posts,
                           @Nullable DocumentSnapshot lastCursor,
                           boolean hasMore) {
            this.posts = posts;
            this.lastCursor = lastCursor;
            this.hasMore = hasMore;
        }
    }

    /** Loads a single Firestore cursor page (ordered newest-first) for infinite scrolling. */
    public Task<ListingPage> loadActiveListingsPage(@Nullable DocumentSnapshot startAfter, int pageSize) {
        return loadActiveListingsPage(startAfter, pageSize, false);
    }

    /**
     * Loads a Firestore cursor page (ordered newest-first). When {@code forceRefresh} is true
     * on the first page, clears the in-memory active cache and requires a fresh server response.
     */
    public Task<ListingPage> loadActiveListingsPage(@Nullable DocumentSnapshot startAfter,
                                                    int pageSize,
                                                    boolean forceRefresh) {
        if (forceRefresh && startAfter == null) {
            invalidateActiveCache();
        }
        int safeLimit = Math.max(1, Math.min(pageSize, PAGE_SIZE));
        Query query = listings().whereEqualTo("status", STATUS_ACTIVE)
                .orderBy("createdAt", Query.Direction.DESCENDING);
        if (startAfter != null) {
            query = query.startAfter(startAfter);
        }
        return runListingPageQuery(query, startAfter, safeLimit, !forceRefresh);
    }

    /**
     * Loads an indexed cursor page scoped to a single community group
     * ({@code groupId + status + createdAt}), falling back to active-page scan if index is building.
     */
    public Task<ListingPage> loadListingsByGroupPage(@NonNull String groupId,
                                                     @Nullable DocumentSnapshot startAfter,
                                                     int pageSize) {
        return loadListingsByGroupPage(groupId, startAfter, pageSize, false);
    }

    public Task<ListingPage> loadListingsByGroupPage(@NonNull String groupId,
                                                     @Nullable DocumentSnapshot startAfter,
                                                     int pageSize,
                                                     boolean forceRefresh) {
        String cleanGroupId = groupId.trim();
        if (cleanGroupId.isEmpty()) {
            return Tasks.forResult(new ListingPage(new ArrayList<>(), startAfter, false));
        }
        if (forceRefresh && startAfter == null) {
            invalidateActiveCache();
        }
        int safeLimit = Math.max(1, Math.min(pageSize, PAGE_SIZE));
        Query query = listings()
                .whereEqualTo("groupId", cleanGroupId)
                .whereEqualTo("status", STATUS_ACTIVE)
                .orderBy("createdAt", Query.Direction.DESCENDING);
        if (startAfter != null) {
            query = query.startAfter(startAfter);
        }
        return runListingPageQuery(query, startAfter, safeLimit, !forceRefresh)
                .continueWithTask(task -> {
                    if (task.isSuccessful()) return task;
                    if (isMissingIndexError(task.getException())) {
                        return loadActiveListingsPage(startAfter, safeLimit, forceRefresh).continueWith(fallback -> {
                            if (!fallback.isSuccessful() || fallback.getResult() == null) {
                                throw taskError(fallback.getException());
                            }
                            ListingPage raw = fallback.getResult();
                            List<PostItem> filtered = new ArrayList<>();
                            for (PostItem p : raw.posts) {
                                if (p != null && cleanGroupId.equals(p.getGroupId())) {
                                    filtered.add(p);
                                }
                            }
                            return new ListingPage(filtered, raw.lastCursor, raw.hasMore);
                        });
                    }
                    return task;
                });
    }

    /**
     * Loads an indexed cursor page for a member's public wall
     * ({@code sellerUid + status + createdAt}), falling back cleanly if index is absent.
     */
    public Task<ListingPage> loadListingsBySellerPage(@NonNull String sellerUid,
                                                      @Nullable DocumentSnapshot startAfter,
                                                      int pageSize) {
        return loadListingsBySellerPage(sellerUid, startAfter, pageSize, false);
    }

    public Task<ListingPage> loadListingsBySellerPage(@NonNull String sellerUid,
                                                      @Nullable DocumentSnapshot startAfter,
                                                      int pageSize,
                                                      boolean forceRefresh) {
        String cleanUid = sellerUid.trim();
        if (cleanUid.isEmpty()) {
            return Tasks.forResult(new ListingPage(new ArrayList<>(), startAfter, false));
        }
        if (forceRefresh && startAfter == null) {
            invalidateActiveCache();
        }
        int safeLimit = Math.max(1, Math.min(pageSize, PAGE_SIZE));
        Query query = listings()
                .whereEqualTo("sellerUid", cleanUid)
                .whereEqualTo("status", STATUS_ACTIVE)
                .orderBy("createdAt", Query.Direction.DESCENDING);
        if (startAfter != null) {
            query = query.startAfter(startAfter);
        }
        return runListingPageQuery(query, startAfter, safeLimit, !forceRefresh)
                .continueWithTask(task -> {
                    if (task.isSuccessful()) return task;
                    if (isMissingIndexError(task.getException())) {
                        return loadOwnedListings(cleanUid).continueWith(fallback -> {
                            if (!fallback.isSuccessful() || fallback.getResult() == null) {
                                throw taskError(fallback.getException());
                            }
                            List<PostItem> active = new ArrayList<>();
                            for (PostItem p : fallback.getResult()) {
                                if (p != null && !TAG_REMOVED_VIOLATION.equals(p.getStatusTag())
                                        && p.isGroupApprovedForPublicFeed()) {
                                    active.add(p);
                                }
                            }
                            return new ListingPage(active, null, false);
                        });
                    }
                    return task;
                });
    }

    private Task<ListingPage> runListingPageQuery(@NonNull Query query,
                                                  @Nullable DocumentSnapshot startAfter,
                                                  int safeLimit,
                                                  boolean allowCacheFallback) {
        return query.limit(safeLimit)
                .get(Source.SERVER)
                .continueWithTask(task -> {
                    if (task.isSuccessful() && task.getResult() != null) {
                        return Tasks.forResult(buildListingPage(
                                task.getResult().getDocuments(), startAfter, safeLimit));
                    }
                    Exception serverError = taskError(task.getException());
                    if (!allowCacheFallback || !isUnavailableError(serverError)) {
                        return Tasks.forException(serverError);
                    }
                    return query.limit(safeLimit)
                            .get(Source.CACHE)
                            .continueWith(cacheTask -> {
                                if (cacheTask.isSuccessful() && cacheTask.getResult() != null
                                        && !cacheTask.getResult().isEmpty()) {
                                    return buildListingPage(
                                            cacheTask.getResult().getDocuments(), startAfter, safeLimit);
                                }
                                throw serverError;
                            });
                });
    }

    private ListingPage buildListingPage(@NonNull List<DocumentSnapshot> docs,
                                         @Nullable DocumentSnapshot startAfter,
                                         int safeLimit) {
        List<PostItem> parsed = new ArrayList<>(docs.size());
        String currentUid = currentUid();
        for (DocumentSnapshot snapshot : docs) {
            PostItem post = fromDocument(snapshot, currentUid);
            if (post != null) parsed.add(post);
        }
        DocumentSnapshot cursor = docs.isEmpty() ? startAfter : docs.get(docs.size() - 1);
        boolean hasMore = docs.size() >= safeLimit && cursor != null;
        return new ListingPage(parsed, cursor, hasMore);
    }

    private static boolean isUnavailableError(@Nullable Throwable error) {
        Throwable cur = error;
        for (int i = 0; cur != null && i < 10; i++, cur = cur.getCause()) {
            if (cur instanceof FirebaseFirestoreException) {
                FirebaseFirestoreException.Code code = ((FirebaseFirestoreException) cur).getCode();
                return code == FirebaseFirestoreException.Code.UNAVAILABLE
                        || code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED;
            }
            if (cur instanceof UnknownHostException || cur instanceof IOException) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMissingIndexError(@Nullable Exception error) {
        Throwable cur = error;
        for (int i = 0; cur != null && i < 10; i++, cur = cur.getCause()) {
            if (cur instanceof FirebaseFirestoreException) {
                return ((FirebaseFirestoreException) cur).getCode()
                        == FirebaseFirestoreException.Code.FAILED_PRECONDITION;
            }
        }
        return false;
    }

    /** Appends newly loaded posts into {@code existing} while preserving order and deduplicating IDs. */
    public static List<PostItem> mergePagePosts(@Nullable List<PostItem> existing,
                                              @Nullable List<PostItem> nextPage) {
        Map<String, PostItem> merged = new LinkedHashMap<>();
        if (existing != null) {
            for (PostItem p : existing) {
                if (p != null && p.getId() != null) merged.put(p.getId(), p);
            }
        }
        if (nextPage != null) {
            for (PostItem p : nextPage) {
                if (p != null && p.getId() != null) merged.put(p.getId(), p);
            }
        }
        return new ArrayList<>(merged.values());
    }

    /** Counts listings present in {@code latest} that were absent in {@code previous}. */
    public static int countNewlyAddedListings(@Nullable List<PostItem> previous,
                                              @Nullable List<PostItem> latest) {
        if (latest == null || latest.isEmpty()) return 0;
        HashSet<String> seen = new HashSet<>();
        if (previous != null) {
            for (PostItem p : previous) {
                if (p != null && !isBlank(p.getId())) seen.add(p.getId());
            }
        }
        int added = 0;
        for (PostItem p : latest) {
            if (p != null && !isBlank(p.getId()) && seen.add(p.getId())) {
                added++;
            }
        }
        return added;
    }

    /** Returns true when the top-most listing ID differs between {@code previous} and {@code latest}. */
    public static boolean didTopListingChange(@Nullable List<PostItem> previous,
                                              @Nullable List<PostItem> latest) {
        String prevTop = firstListingId(previous);
        String nextTop = firstListingId(latest);
        if (nextTop.isEmpty()) return false;
        return !nextTop.equals(prevTop);
    }

    private static String firstListingId(@Nullable List<PostItem> posts) {
        if (posts == null) return "";
        for (PostItem p : posts) {
            if (p != null && !isBlank(p.getId())) return p.getId();
        }
        return "";
    }

    public Task<List<PostItem>> loadOwnedListings(@NonNull String uid) {
        if (uid.trim().isEmpty()) return Tasks.forException(new IllegalArgumentException("Missing user ID."));
        return listings().whereEqualTo("sellerUid", uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(PAGE_SIZE)
                .get(Source.SERVER)
                .continueWith(task -> {
                    if (!task.isSuccessful()) throw taskError(task.getException());
                    List<PostItem> result = new ArrayList<>();
                    for (DocumentSnapshot snapshot : task.getResult().getDocuments()) {
                        PostItem post = fromDocument(snapshot, uid);
                        if (post != null) result.add(post);
                    }
                    return result;
                });
    }

    /** Loads currently public listings for local saved-ID hydration. */
    public Task<List<PostItem>> loadByIds(@NonNull List<String> ids) {
        Set<String> uniqueIds = new LinkedHashSet<>(ids.size());
        for (String id : ids) {
            if (id != null && !id.trim().isEmpty()) uniqueIds.add(id);
        }
        if (uniqueIds.isEmpty()) return Tasks.forResult(new ArrayList<>());

        List<Task<DocumentSnapshot>> reads = new ArrayList<>(uniqueIds.size());
        for (String id : uniqueIds) reads.add(listings().document(id).get(Source.SERVER));
        return Tasks.whenAllComplete(reads).continueWith(task -> {
            if (!task.isSuccessful()) throw taskError(task.getException());
            List<PostItem> result = new ArrayList<>();
            String currentUid = currentUid();
            for (Task<DocumentSnapshot> read : reads) {
                if (!read.isSuccessful()) {
                    if (isPermissionDenied(read.getException())) continue;
                    throw taskError(read.getException());
                }
                DocumentSnapshot snapshot = read.getResult();
                if (!STATUS_ACTIVE.equals(snapshot.getString("status"))) continue;
                PostItem post = fromDocument(snapshot, currentUid);
                if (post != null && post.isGroupApprovedForPublicFeed()) result.add(post);
            }
            return result;
        });
    }

    private static boolean isPermissionDenied(Exception error) {
        return error instanceof FirebaseFirestoreException
                && ((FirebaseFirestoreException) error).getCode()
                == FirebaseFirestoreException.Code.PERMISSION_DENIED;
    }

    public Task<String> createListing(@NonNull PostItem post, @NonNull String uid) {
        if (!isSupportedCloudType(post.getPostType())) {
            return Tasks.forException(new IllegalArgumentException("Unsupported listing post type."));
        }
        if (uid.trim().isEmpty()) return Tasks.forException(new IllegalArgumentException("Sign in to publish a listing."));
        if (isBlank(post.getId())) return Tasks.forException(new IllegalArgumentException("Missing listing ID."));

        DocumentReference reference = listings().document(post.getId());
        Map<String, Object> data;
        try {
            data = publicDocument(post, uid, projectId);
        } catch (IllegalArgumentException error) {
            return Tasks.forException(error);
        }
        // Reuse the draft ID after a lost response. Only its owner may retry,
        // and a sold listing is never reopened by the create flow.
        Task<String> createTask = runOnlineTransaction(reference, transaction -> {
            DocumentSnapshot existing = transaction.get(reference);
            List<ListingPhotoRef> currentPhotos = existing.exists()
                    ? providerPhotos(existing, uid, post.getId()) : new ArrayList<>();
            List<ListingPhotoRef> requestedPhotos = post.hasCloudPhotos()
                    ? post.getCloudPhotos() : currentPhotos;
            Map<String, DocumentSnapshot> photoAssets = readPhotoAssets(
                    transaction, currentPhotos, requestedPhotos);
            if (existing.exists()) {
                String existingOwner = existing.getString("sellerUid");
                if (!uid.equals(existingOwner)) {
                    throw new IllegalStateException("Listing ID already belongs to another seller.");
                }
                if (!STATUS_ACTIVE.equals(existing.getString("status"))) {
                    throw new IllegalStateException("This listing is no longer active.");
                }
                validateAndApplyPhotoAssetTransitions(transaction, uid, post.getId(),
                        currentPhotos, requestedPhotos, photoAssets);
                Map<String, Object> updates = editableFields(post, uid, projectId);
                if (!hasSameEditableFields(existing, updates)) {
                    updates.put("updatedAt", FieldValue.serverTimestamp());
                    transaction.update(reference, updates);
                }
                return reference.getId();
            }
            validateAndApplyPhotoAssetTransitions(transaction, uid, post.getId(),
                    currentPhotos, requestedPhotos, photoAssets);
            transaction.set(reference, data);
            return reference.getId();
        });
        return invalidateAfterSuccessfulWrite(createTask);
    }

    private static boolean hasSameEditableFields(DocumentSnapshot existing, Map<String, Object> editable) {
        for (Map.Entry<String, Object> field : editable.entrySet()) {
            String key = field.getKey();
            Object stored = existing.contains(key) ? existing.get(key) : missingEditableFieldDefault(key);
            if (!field.getValue().equals(stored)) return false;
        }
        return true;
    }

    private static Object missingEditableFieldDefault(String key) {
        // Older listings omit the same defaults used by the Firestore rules.
        switch (key) {
            case "groupId":
            case "groupName":
                return "";
            case "groupApprovalStatus":
                return PostItem.GROUP_APPROVAL_APPROVED;
            case "commentsLocked":
                return false;
            default:
                return null;
        }
    }

    public Task<Void> updateListing(@NonNull PostItem post) {
        if (!post.isCloudBacked() || isBlank(post.getSellerUid()) || isBlank(post.getId())) {
            return Tasks.forException(new IllegalArgumentException("Listing is not a cloud listing."));
        }
        if (!isSupportedCloudType(post.getPostType())) {
            return Tasks.forException(new IllegalArgumentException("Unsupported listing post type."));
        }
        Map<String, Object> updates;
        try {
            updates = editableFields(post, post.getSellerUid(), projectId);
        } catch (IllegalArgumentException error) {
            return Tasks.forException(error);
        }
        updates.put("updatedAt", FieldValue.serverTimestamp());
        DocumentReference reference = listings().document(post.getId());
        Task<Void> updateTask = runOnlineTransaction(reference, transaction -> {
            DocumentSnapshot current = transaction.get(reference);
            if (!current.exists() || !post.getSellerUid().equals(current.getString("sellerUid"))) {
                throw new IllegalStateException("Tin đăng không còn thuộc tài khoản này.");
            }
            List<ListingPhotoRef> currentPhotos = providerPhotos(current, post.getSellerUid(), post.getId());
            List<ListingPhotoRef> requestedPhotos = post.hasCloudPhotos()
                    ? post.getCloudPhotos() : currentPhotos;
            Map<String, DocumentSnapshot> photoAssets = readPhotoAssets(
                    transaction, currentPhotos, requestedPhotos);
            validateAndApplyPhotoAssetTransitions(transaction, post.getSellerUid(), post.getId(),
                    currentPhotos, requestedPhotos, photoAssets);
            transaction.update(reference, updates);
            return null;
        });
        return invalidateAfterSuccessfulWrite(updateTask);
    }

    public Task<Void> updateStatus(@NonNull String id, @NonNull String status) {
        if (isBlank(id) || !(STATUS_ACTIVE.equals(status) || STATUS_SOLD.equals(status))) {
            return Tasks.forException(new IllegalArgumentException("Unsupported listing status."));
        }
        Map<String, Object> updates = new HashMap<>();
        updates.put("status", status);
        updates.put("updatedAt", FieldValue.serverTimestamp());
        Task<Void> updateTask = updateWithServerRead(listings().document(id), updates);
        return invalidateAfterSuccessfulWrite(updateTask);
    }

    public Task<Void> deleteListing(@NonNull String id) {
        if (isBlank(id)) return Tasks.forException(new IllegalArgumentException("Missing listing ID."));
        DocumentReference reference = listings().document(id);
        Task<Void> deleteTask = runOnlineTransaction(reference, transaction -> {
            DocumentSnapshot current = transaction.get(reference);
            if (!current.exists()) return null;
            String ownerUid = current.getString("sellerUid");
            if (isBlank(ownerUid)) return null;
            List<ListingPhotoRef> currentPhotos = providerPhotos(current, ownerUid, id);
            List<ListingPhotoRef> noPhotos = Collections.emptyList();
            Map<String, DocumentSnapshot> photoAssets = readPhotoAssets(transaction, currentPhotos, noPhotos);
            validateAndApplyPhotoAssetTransitions(transaction, ownerUid, id,
                    currentPhotos, noPhotos, photoAssets);
            transaction.delete(reference);
            return null;
        });
        return invalidateAfterSuccessfulWrite(deleteTask);
    }

    // Transactions fail offline instead of silently queueing an edit/delete that
    // could take effect after the UI has reported a failed attempt. Rules still
    // authorize the commit; reading an ACTIVE listing does not grant write access.
    private Task<Void> updateWithServerRead(DocumentReference reference, Map<String, Object> updates) {
        return runOnlineTransaction(reference, transaction -> {
            transaction.get(reference);
            transaction.update(reference, updates);
            return null;
        });
    }

    private <T> Task<T> runOnlineTransaction(DocumentReference reference, Transaction.Function<T> action) {
        // Transaction RPCs can bypass disableNetwork() in the SDK. Require a server
        // read first so explicit offline mode also prevents mutations. The transaction
        // still rereads the document to protect against concurrent changes.
        return reference.get(Source.SERVER).continueWithTask(task -> {
            if (!task.isSuccessful()) return Tasks.forException(taskError(task.getException()));
            return firestore.runTransaction(action);
        });
    }

    private Map<String, DocumentSnapshot> readPhotoAssets(Transaction transaction,
                                                           List<ListingPhotoRef> current,
                                                           List<ListingPhotoRef> requested)
            throws FirebaseFirestoreException {
        LinkedHashMap<String, DocumentReference> references = new LinkedHashMap<>();
        for (ListingPhotoRef photo : current) addPhotoAssetReference(references, photo);
        for (ListingPhotoRef photo : requested) addPhotoAssetReference(references, photo);
        Map<String, DocumentSnapshot> snapshots = new HashMap<>();
        for (Map.Entry<String, DocumentReference> entry : references.entrySet()) {
            snapshots.put(entry.getKey(), transaction.get(entry.getValue()));
        }
        return snapshots;
    }

    private void addPhotoAssetReference(Map<String, DocumentReference> references, ListingPhotoRef photo) {
        if (photo == null || !ListingPhotoRef.CLOUDINARY.equals(photo.getProvider())) return;
        String key = photo.assetKey();
        references.put(key, firestore.collection("photoAssets").document(key));
    }

    private static void validateAndApplyPhotoAssetTransitions(Transaction transaction, String uid,
                                                               String listingId,
                                                               List<ListingPhotoRef> current,
                                                               List<ListingPhotoRef> requested,
                                                               Map<String, DocumentSnapshot> assets)
            throws FirebaseFirestoreException {
        LinkedHashMap<String, ListingPhotoRef> currentCloud = cloudPhotos(current);
        LinkedHashMap<String, ListingPhotoRef> requestedCloud = cloudPhotos(requested);
        for (Map.Entry<String, ListingPhotoRef> entry : requestedCloud.entrySet()) {
            DocumentSnapshot asset = assets.get(entry.getKey());
            // Pre-registry photos may only be retained on the listing that already owns them.
            if ((asset == null || !asset.exists()) && currentCloud.containsKey(entry.getKey())) continue;
            requirePhotoAsset(asset, entry.getValue(), uid, listingId);
            String state = asset.getString("state");
            if (!"PENDING".equals(state) && !"ACTIVE".equals(state)) {
                throw new IllegalStateException("Ảnh đã được xóa. Hãy chọn lại ảnh từ thư viện.");
            }
        }
        for (Map.Entry<String, ListingPhotoRef> entry : currentCloud.entrySet()) {
            DocumentSnapshot asset = assets.get(entry.getKey());
            if (asset == null || !asset.exists()) continue;
            requirePhotoAsset(asset, entry.getValue(), uid, listingId);
            if (!"ACTIVE".equals(asset.getString("state")) && !"PENDING".equals(asset.getString("state"))) {
                throw new IllegalStateException("Tin đăng đang đồng bộ ảnh. Hãy tải lại rồi thử lại.");
            }
        }

        for (Map.Entry<String, ListingPhotoRef> entry : requestedCloud.entrySet()) {
            DocumentSnapshot asset = assets.get(entry.getKey());
            if (asset != null && asset.exists() && "PENDING".equals(asset.getString("state"))) {
                transaction.update(asset.getReference(), "state", "ACTIVE");
            }
        }
        for (Map.Entry<String, ListingPhotoRef> entry : currentCloud.entrySet()) {
            DocumentSnapshot asset = assets.get(entry.getKey());
            if (!requestedCloud.containsKey(entry.getKey()) && asset != null && asset.exists()
                    && "ACTIVE".equals(asset.getString("state"))) {
                transaction.update(asset.getReference(), "state", "RETIRED");
            }
        }
    }

    private static void requirePhotoAsset(DocumentSnapshot asset, ListingPhotoRef photo,
                                          String uid, String listingId) {
        Long version = asset == null ? null : asset.getLong("version");
        if (asset == null || !asset.exists()
                || !uid.equals(asset.getString("ownerUid"))
                || !listingId.equals(asset.getString("listingId"))
                || !photo.getPublicId().equals(asset.getString("publicId"))
                || !photoHash(photo).equals(asset.getString("hash"))
                || version == null || version != photo.getVersion()) {
            throw new IllegalStateException("Chưa xác nhận được trạng thái ảnh. Hãy thử lại.");
        }
    }

    private static String photoHash(ListingPhotoRef photo) {
        String[] parts = photo.getPublicId().split("/", -1);
        return parts.length == 6 ? parts[5] : "";
    }

    private static LinkedHashMap<String, ListingPhotoRef> cloudPhotos(List<ListingPhotoRef> photos) {
        LinkedHashMap<String, ListingPhotoRef> result = new LinkedHashMap<>();
        for (ListingPhotoRef photo : photos) {
            if (photo != null && ListingPhotoRef.CLOUDINARY.equals(photo.getProvider())) {
                result.put(photo.assetKey(), photo);
            }
        }
        return result;
    }

    private List<ListingPhotoRef> providerPhotos(DocumentSnapshot snapshot, String uid, String listingId) {
        List<ListingPhotoRef> photos = new ArrayList<>();
        Object raw = snapshot.get("photos");
        if (!(raw instanceof List<?>)) return photos;
        for (Object entry : (List<?>) raw) {
            ListingPhotoRef photo = ListingPhotoRef.fromMap(entry);
            if (photo != null && photo.isValidFor(uid, listingId, projectId)) photos.add(photo);
        }
        return photos;
    }

    /** Merges a partial or cached cloud result while retaining local/offline records. */
    public static List<PostItem> mergeWithLocal(List<PostItem> local, List<PostItem> remote) {
        return merge(local, remote, true);
    }

    /**
     * Uses a successful cloud result as the visible cloud snapshot. Unmatched local-only
     * samples stay visible, while omitted cloud-backed copies remain stored for offline use.
     * Do not use for a partial page of the seller's listing history.
     */
    public static List<PostItem> mergeCloudSnapshotWithLocal(List<PostItem> local, List<PostItem> remote) {
        return merge(local, remote, false);
    }

    /**
     * Returns only cloud-backed listings from {@code remote}, preserving the signed-in owner's
     * private local contact fields while excluding all local-only demo/sample posts.
     */
    public static List<PostItem> mergeCloudListingsOnly(List<PostItem> local, List<PostItem> remote) {
        LinkedHashMap<String, PostItem> localCloudById = new LinkedHashMap<>();
        if (local != null) {
            for (PostItem post : local) {
                if (post != null && post.isCloudBacked() && !isBlank(post.getId())) {
                    localCloudById.put(post.getId(), post);
                }
            }
        }
        List<PostItem> merged = new ArrayList<>();
        if (remote != null) {
            for (PostItem cloudPost : remote) {
                if (cloudPost == null || isBlank(cloudPost.getId())) continue;
                PostItem localPost = localCloudById.remove(cloudPost.getId());
                if (localPost != null
                        && localPost.isOwnedByCurrentUser()
                        && cloudPost.isOwnedByCurrentUser()
                        && cloudPost.getSellerUid() != null
                        && cloudPost.getSellerUid().equals(localPost.getSellerUid())) {
                    merged.add(mergeOwnerCopy(localPost, cloudPost));
                } else {
                    merged.add(cloudPost);
                }
            }
        }
        return merged;
    }

    /**
     * Resolves the visible feed for Home/Explore: uses cloud listings whenever a user is
     * signed in or cloud results are present, falling back to local non-cloud sample listings
     * only for unauthenticated Guest browsing when the cloud feed is unavailable or empty.
     */
    public static List<PostItem> mergeFeedForSession(boolean signedIn,
                                                     List<PostItem> localMyPosts,
                                                     List<PostItem> guestFallbackPosts,
                                                     List<PostItem> remote) {
        if (signedIn || (remote != null && !remote.isEmpty())) {
            return mergeCloudListingsOnly(localMyPosts, remote);
        }
        List<PostItem> samplesOnly = new ArrayList<>();
        if (guestFallbackPosts != null) {
            for (PostItem post : guestFallbackPosts) {
                if (post != null && !isBlank(post.getId()) && !post.isCloudBacked()) {
                    samplesOnly.add(post);
                }
            }
        }
        return samplesOnly;
    }

    private static List<PostItem> merge(List<PostItem> local, List<PostItem> remote,
                                        boolean retainUnmatchedCloudCopies) {
        LinkedHashMap<String, PostItem> localById = new LinkedHashMap<>();
        if (local != null) {
            for (PostItem post : local) {
                if (post != null && !isBlank(post.getId())) localById.put(post.getId(), post);
            }
        }

        List<PostItem> merged = new ArrayList<>();
        if (remote != null) {
            for (PostItem cloudPost : remote) {
                if (cloudPost == null || isBlank(cloudPost.getId())) continue;
                PostItem localPost = localById.remove(cloudPost.getId());
                if (localPost != null && localPost.isCloudBacked()
                        && localPost.isOwnedByCurrentUser()
                        && cloudPost.isOwnedByCurrentUser()
                        && cloudPost.getSellerUid() != null
                        && cloudPost.getSellerUid().equals(localPost.getSellerUid())) {
                    merged.add(mergeOwnerCopy(localPost, cloudPost));
                } else {
                    merged.add(cloudPost);
                }
            }
        }
        for (PostItem localPost : localById.values()) {
            if (retainUnmatchedCloudCopies || !localPost.isCloudBacked()) merged.add(localPost);
        }
        return merged;
    }

    private static PostItem mergeOwnerCopy(PostItem local, PostItem remote) {
        // Firestore is authoritative for the public listing; keep only private
        // device data that has no representation in the public document.
        String localPhone = local.getContactPhone();
        PostItem.PostType previousType = local.getPostType();
        int imageResId = previousType == remote.getPostType()
                ? local.getImageResId() : remote.getImageResId();
        List<String> imageUris = new ArrayList<>((remote.hasCloudPhotos() || remote.hasCloudImagePaths())
                ? remote.getImageUris() : local.getImageUris());
        local.updateListing(remote.getTitle(), remote.getDescription(), remote.getPrice(),
                remote.getOldPrice(), remote.getLocation(), remote.getPostType(), localPhone,
                remote.getContactName(), imageResId, imageUris);
        if (remote.hasCloudImagePaths()) local.setCloudImagePaths(remote.getCloudImagePaths());
        if (remote.hasCloudPhotos()) local.setCloudPhotos(remote.getCloudPhotos());
        else if (remote.hasCloudImagePaths()) local.clearCloudPhotosPresence();
        local.setStatus(remote.getStatusTag(), remote.getStatusColor());
        local.setTimeAgo(remote.getTimeAgo());
        local.setOwnedByCurrentUser(remote.isOwnedByCurrentUser());
        local.markCloudBacked(remote.getSellerUid());
        local.setGroupContext(remote.getGroupId(), remote.getGroupName());
        local.setGroupApprovalStatus(remote.getGroupApprovalStatus());
        local.setCommentsLocked(remote.isCommentsLocked());
        local.setLikeCount(remote.getLikeCount());
        local.setCommentCount(remote.getCommentCount());
        local.setLikedByMe(remote.isLikedByMe());
        return local;
    }

    static Map<String, Object> publicDocument(PostItem post, String uid) {
        return publicDocument(post, uid, null);
    }

    static Map<String, Object> publicDocument(PostItem post, String uid, String projectId) {
        Map<String, Object> data = editableFields(post, uid, projectId);
        data.put("sellerUid", uid);
        data.put("status", STATUS_ACTIVE);
        data.put("likeCount", 0L);
        data.put("commentCount", 0L);
        data.put("createdAt", FieldValue.serverTimestamp());
        data.put("updatedAt", FieldValue.serverTimestamp());
        return data;
    }

    private static Map<String, Object> editableFields(PostItem post, String uid, String projectId) {
        if (!isSupportedCloudType(post.getPostType())) {
            throw new IllegalArgumentException("Unsupported listing post type.");
        }
        Map<String, Object> data = new HashMap<>();
        data.put("title", safe(post.getTitle()));
        data.put("description", safe(post.getDescription()));
        data.put("sellerName", safe(post.getContactName()));
        data.put("priceAmount", parsePriceAmount(post.getPrice()));
        data.put("priceText", safe(post.getPrice()));
        data.put("location", safe(post.getLocation()));
        data.put("postType", post.getPostType().name());
        data.put("subStatus", cloudSubStatus(post));
        String groupId = safe(post.getGroupId());
        String groupName = groupId.isEmpty() ? "" : safe(post.getGroupName());
        if (!groupId.isEmpty()) {
            data.put("groupId", groupId);
            data.put("groupName", groupName);
            if (!PostItem.GROUP_APPROVAL_APPROVED.equals(post.getGroupApprovalStatus())) {
                data.put("groupApprovalStatus", post.getGroupApprovalStatus());
            } else if (post.isCloudBacked()) {
                data.put("groupApprovalStatus", PostItem.GROUP_APPROVAL_APPROVED);
            }
        } else if (post.isCloudBacked()) {
            data.put("groupId", "");
            data.put("groupName", "");
            data.put("groupApprovalStatus", PostItem.GROUP_APPROVAL_APPROVED);
        }
        if (post.isCommentsLocked()) {
            data.put("commentsLocked", true);
        } else if (post.isCloudBacked()) {
            data.put("commentsLocked", false);
        }
        if (post.isPendingAdminReview()) {
            data.put("moderationStatus", PostItem.MODERATION_PENDING_REVIEW);
            String reason = safe(post.getModerationReason());
            if (reason.length() > 200) reason = reason.substring(0, 200);
            data.put("moderationReason", reason);
        }
        if (post.hasCloudImagePaths()) {
            List<String> paths = post.getCloudImagePaths();
            if (paths.size() > ListingPhotoPolicy.MAX_PHOTOS
                    || new HashSet<>(paths).size() != paths.size()) {
                throw new IllegalArgumentException("A listing supports up to five distinct photos.");
            }
            for (String path : paths) {
                if (!ListingPhotoPolicy.isValidPath(path, uid, post.getId())) {
                    throw new IllegalArgumentException("The photo does not belong to this listing.");
                }
            }
            data.put("imagePaths", paths);
        }
        if (post.hasCloudPhotos()) {
            List<Map<String, Object>> photos = new ArrayList<>();
            HashSet<String> identities = new HashSet<>();
            List<ListingPhotoRef> references = post.getCloudPhotos();
            if (references.size() > ListingPhotoPolicy.MAX_PHOTOS) {
                throw new IllegalArgumentException("A listing supports up to five distinct photos.");
            }
            for (ListingPhotoRef photo : references) {
                if (photo == null || !photo.isValidFor(uid, post.getId(), projectId)
                        || !identities.add(photo.identityKey())) {
                    throw new IllegalArgumentException("The photo does not belong to this listing.");
                }
                photos.add(photo.toMap());
            }
            data.put("photos", photos);
            // The provider-aware gallery supersedes the legacy Firebase-only field.
            // Explicitly clear it on updates so a removed legacy photo cannot reappear.
            data.put("imagePaths", new ArrayList<String>());
        }
        return data;
    }

    public static long parsePriceAmount(String priceText) {
        if (priceText == null) return 0L;
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < priceText.length(); i++) {
            char c = priceText.charAt(i);
            if (c >= '0' && c <= '9') digits.append(c);
        }
        if (digits.length() == 0) return 0L;
        try {
            return Long.parseLong(digits.toString());
        } catch (NumberFormatException ignored) {
            return Long.MAX_VALUE;
        }
    }

    public static boolean isValidLocation(String location) {
        if (location == null) return false;
        String normalized = location.trim();
        return !normalized.isEmpty() && normalized.length() <= MAX_LOCATION_LENGTH;
    }

    static PostItem fromDocument(DocumentSnapshot snapshot, String currentUid) {
        if (snapshot == null || !snapshot.exists()) return null;
        String sellerUid = snapshot.getString("sellerUid");
        String status = snapshot.getString("status");
        if (isBlank(sellerUid)
                || !(STATUS_ACTIVE.equals(status) || STATUS_SOLD.equals(status) || STATUS_REMOVED.equals(status))) {
            return null;
        }

        String sellerName = safe(snapshot.getString("sellerName"));
        String title = safe(snapshot.getString("title"));
        String description = safe(snapshot.getString("description"));
        String priceText = safe(snapshot.getString("priceText"));
        String location = safe(snapshot.getString("location"));
        if (title.isEmpty() || location.isEmpty()) return null;

        Timestamp createdAt = snapshot.getTimestamp("createdAt");
        PostItem.PostType postType = parsePostType(snapshot.getString("postType"));
        String subStatus = safe(snapshot.getString("subStatus"));
        String statusTag = resolveStatusTag(postType, status, subStatus);
        int statusColor = resolveStatusColor(postType, status, statusTag);
        int placeholderRes = defaultImageResId(postType, subStatus);
        String fallbackContact = postType == PostItem.PostType.DO_CU
                ? "Người bán Loopi" : "Người dùng Loopi";
        boolean owned = currentUid != null && currentUid.equals(sellerUid);
        PostItem post = new PostItem(snapshot.getId(), title, description, priceText, "", location,
                relativeTime(createdAt), statusTag, statusColor,
                placeholderRes, postType, "",
                sellerName.isEmpty() ? fallbackContact : sellerName, owned);
        post.markCloudBacked(sellerUid);
        post.setGroupContext(safe(snapshot.getString("groupId")), safe(snapshot.getString("groupName")));
        post.setGroupApprovalStatus(safe(snapshot.getString("groupApprovalStatus")));
        post.setModerationStatus(safe(snapshot.getString("moderationStatus")));
        post.setModerationReason(safe(snapshot.getString("moderationReason")));
        Long reportCount = snapshot.getLong("reportCount");
        if (reportCount != null) post.setReportCount(Math.max(0, reportCount.intValue()));
        if (!STATUS_REMOVED.equals(status) && post.isPendingAdminReview()) {
            post.setStatus(TAG_PENDING_REVIEW, COLOR_PENDING_REVIEW);
        }
        post.setCommentsLocked(Boolean.TRUE.equals(snapshot.getBoolean("commentsLocked")));
        Long likeCount = snapshot.getLong("likeCount");
        if (likeCount != null) post.setLikeCount(Math.max(0, likeCount.intValue()));
        Long commentCount = snapshot.getLong("commentCount");
        if (commentCount != null) post.setCommentCount(Math.max(0, commentCount.intValue()));
        if (snapshot.contains("photos")) {
            List<ListingPhotoRef> photos = new ArrayList<>();
            List<String> imageUris = new ArrayList<>();
            Object rawPhotos = snapshot.get("photos");
            HashSet<String> identities = new HashSet<>();
            FirebaseApp app = snapshot.getReference().getFirestore().getApp();
            String photoProjectId = app.getOptions().getProjectId();
            if (rawPhotos instanceof List<?> && ((List<?>) rawPhotos).size() <= ListingPhotoPolicy.MAX_PHOTOS) {
                for (Object rawPhoto : (List<?>) rawPhotos) {
                    ListingPhotoRef photo = ListingPhotoRef.fromMap(rawPhoto);
                    if (photo == null || !photo.isValidFor(sellerUid, snapshot.getId(), photoProjectId)
                            || !identities.add(photo.identityKey())) continue;
                    photos.add(photo);
                    imageUris.add(ListingPhotoRef.CLOUDINARY.equals(photo.getProvider())
                            ? photo.cloudinaryUrl()
                            : ListingPhotoRepository.publicImageUrl(app, photo.getPath()));
                }
            }
            post.setCloudPhotos(photos);
            post.setImageUris(imageUris);
        } else if (snapshot.contains("imagePaths")) {
            Object rawPaths = snapshot.get("imagePaths");
            List<String> paths = new ArrayList<>();
            List<String> imageUris = new ArrayList<>();
            if (rawPaths instanceof List<?> && ((List<?>) rawPaths).size() <= ListingPhotoPolicy.MAX_PHOTOS) {
                FirebaseApp app = snapshot.getReference().getFirestore().getApp();
                for (Object rawPath : (List<?>) rawPaths) {
                    if (!(rawPath instanceof String)
                            || !ListingPhotoPolicy.isValidPath((String) rawPath, sellerUid, snapshot.getId())
                            || paths.contains(rawPath)) continue;
                    String path = (String) rawPath;
                    paths.add(path);
                    imageUris.add(ListingPhotoRepository.publicImageUrl(app, path));
                }
            }
            post.setCloudImagePaths(paths);
            post.setImageUris(imageUris);
        }
        return post;
    }

    private static String relativeTime(Timestamp timestamp) {
        if (timestamp == null) return "Vừa đăng";
        return RelativeTimeText.format(timestamp.toDate().getTime(), System.currentTimeMillis());
    }

    private CollectionReference listings() {
        return firestore.collection(COLLECTION);
    }

    private String currentUid() {
        try {
            FirebaseUser user = auth.getCurrentUser();
            return user == null ? null : user.getUid();
        } catch (IllegalStateException ignored) {
            return null;
        }
    }

    private static List<PostItem> withCurrentOwnership(List<PostItem> posts, String uid) {
        List<PostItem> result = new ArrayList<>(posts.size());
        for (PostItem post : posts) {
            post.setOwnedByCurrentUser(uid != null && uid.equals(post.getSellerUid()));
            result.add(post);
        }
        return result;
    }

    public void invalidateActiveCache() {
        invalidateActiveCacheForProject(projectId);
    }

    static void invalidateActiveCacheForProject(@Nullable String targetProjectId) {
        synchronized (ACTIVE_CACHE_LOCK) {
            ACTIVE_CACHES.entrySet().removeIf(entry ->
                    Objects.equals(targetProjectId, entry.getValue().projectId));
        }
    }

    @Nullable
    public static PostItem fromAdminSnapshot(@Nullable DocumentSnapshot snapshot, @Nullable String currentUid) {
        return fromDocument(snapshot, currentUid);
    }

    private <T> Task<T> invalidateAfterSuccessfulWrite(Task<T> write) {
        // Callers may reload as soon as this returned Task succeeds. Invalidation must
        // finish first, rather than race a separate success listener on the main thread.
        return write.continueWith(task -> {
            if (!task.isSuccessful()) throw taskError(task.getException());
            invalidateActiveCache();
            return task.getResult();
        });
    }

    private static final class ActiveListingCache {
        final String projectId;
        final List<PostItem> posts;
        final long loadedAt;

        ActiveListingCache(String projectId, List<PostItem> posts) {
            this.projectId = projectId;
            this.posts = new ArrayList<>(posts);
            this.loadedAt = System.currentTimeMillis();
        }
    }

    private static Exception taskError(Exception error) {
        return error != null ? error : new Exception("The Firebase request failed.");
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    public static boolean isSupportedCloudType(PostItem.PostType type) {
        return type != null && type != PostItem.PostType.DICH_VU;
    }

    private static String cloudSubStatus(PostItem post) {
        if (post.getPostType() != PostItem.PostType.NHA_TRO) return "";
        return "Tìm ở ghép".equals(post.getStatusTag()) ? "Tìm ở ghép" : "Còn phòng";
    }

    private static PostItem.PostType parsePostType(String raw) {
        if (isBlank(raw)) return PostItem.PostType.DO_CU;
        try {
            PostItem.PostType parsed = PostItem.PostType.valueOf(raw.trim());
            return isSupportedCloudType(parsed) ? parsed : PostItem.PostType.DO_CU;
        } catch (IllegalArgumentException ignored) {
            return PostItem.PostType.DO_CU;
        }
    }

    private static String resolveStatusTag(PostItem.PostType type, String status, String subStatus) {
        if (STATUS_REMOVED.equals(status)) {
            return TAG_REMOVED_VIOLATION;
        }
        if (STATUS_SOLD.equals(status)) {
            switch (type) {
                case THAT_LAC:
                case NHAT_DUOC: return "Đã tìm thấy";
                case NHA_TRO: return "Đã cho thuê";
                case TANG_DO: return "Đã tặng xong";
                case TRAO_DOI: return "Đã trao đổi";
                case DO_CU:
                default: return "Đã bán / Đã pass";
            }
        }
        switch (type) {
            case TRAO_DOI: return "Nhận trao đổi";
            case THAT_LAC: return "Cần tìm đồ thất lạc";
            case NHAT_DUOC: return "Nhặt được của rơi";
            case NHA_TRO: return "Tìm ở ghép".equals(subStatus) ? "Tìm ở ghép" : "Còn phòng";
            case TANG_DO: return "Miễn phí 0đ";
            case DO_CU:
            default: return "Còn hàng";
        }
    }

    private static int resolveStatusColor(PostItem.PostType type, String status, String statusTag) {
        if (STATUS_REMOVED.equals(status)) return COLOR_REMOVED;
        if (STATUS_SOLD.equals(status)) return COLOR_SOLD;
        switch (type) {
            case TRAO_DOI: return COLOR_EXCHANGE;
            case THAT_LAC: return COLOR_LOST;
            case NHAT_DUOC: return COLOR_FOUND;
            case NHA_TRO:
                return "Tìm ở ghép".equals(statusTag) ? COLOR_FOUND : COLOR_ACTIVE;
            case TANG_DO: return COLOR_GIVEAWAY;
            case DO_CU:
            default: return COLOR_ACTIVE;
        }
    }

    private static int defaultImageResId(PostItem.PostType type, String subStatus) {
        switch (type) {
            case THAT_LAC: return R.drawable.ic_post_wallet_id;
            case NHAT_DUOC: return R.drawable.ic_post_wallet_found;
            case NHA_TRO:
                return "Tìm ở ghép".equals(subStatus)
                        ? R.drawable.ic_post_room_shared : R.drawable.ic_post_room_rental;
            case TANG_DO: return R.drawable.ic_post_books;
            case DO_CU:
            default: return R.drawable.ic_cat_secondhand;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
