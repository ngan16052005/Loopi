package com.campus.share.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.campus.share.model.ChatRoom;
import com.campus.share.model.ModerationReport;
import com.campus.share.model.PostItem;
import com.campus.share.utils.RelativeTimeText;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.WriteBatch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Cloud UGC report submission and Admin moderation actions backed by Firestore Security Rules.
 */
public final class AdminModerationRepository {

    private static final String ADMINS_COLLECTION = "admins";
    private static final String REPORTS_COLLECTION = "moderationReports";
    private static final String LISTINGS_COLLECTION = "listings";
    private static final int PAGE_LIMIT = 100;
    private static final long ADMIN_ROLE_TTL_MS = 60_000L;

    private static final Object ROLE_CACHE_LOCK = new Object();
    private static String cachedRoleProjectId = "";
    private static String cachedRoleUid = "";
    private static boolean cachedIsAdmin;
    private static long cachedRoleCheckedAt;

    public static final class DashboardSnapshot {
        public final List<ModerationReport> reports;
        public final List<PostItem> allListings;
        public final int openReportCount;
        public final int activeListingCount;
        public final int removedListingCount;

        public DashboardSnapshot(@NonNull List<ModerationReport> reports,
                                 @NonNull List<PostItem> allListings,
                                 int openReportCount,
                                 int activeListingCount,
                                 int removedListingCount) {
            this.reports = reports;
            this.allListings = allListings;
            this.openReportCount = openReportCount;
            this.activeListingCount = activeListingCount;
            this.removedListingCount = removedListingCount;
        }
    }

    private final FirebaseFirestore firestore;
    private final FirebaseAuth auth;
    private final String projectId;

    public AdminModerationRepository() {
        this(FirebaseFirestore.getInstance());
    }

    public AdminModerationRepository(@NonNull FirebaseFirestore firestore) {
        this.firestore = firestore;
        this.auth = FirebaseAuth.getInstance(firestore.getApp());
        this.projectId = firestore.getApp().getOptions().getProjectId();
    }

    public Task<Boolean> isCurrentUserAdmin(boolean forceRefresh) {
        FirebaseUser user = currentUser();
        if (user == null) return Tasks.forResult(false);
        String uid = user.getUid();
        synchronized (ROLE_CACHE_LOCK) {
            if (!forceRefresh
                    && Objects.equals(projectId, cachedRoleProjectId)
                    && uid.equals(cachedRoleUid)
                    && System.currentTimeMillis() - cachedRoleCheckedAt < ADMIN_ROLE_TTL_MS) {
                return Tasks.forResult(cachedIsAdmin);
            }
        }
        return user.getIdToken(forceRefresh).continueWithTask(tokenTask -> {
            if (tokenTask.isSuccessful() && tokenTask.getResult() != null) {
                Object claim = tokenTask.getResult().getClaims().get("admin");
                if (Boolean.TRUE.equals(claim)) {
                    cacheAdminRole(uid, true);
                    return Tasks.forResult(true);
                }
            }
            return firestore.collection(ADMINS_COLLECTION).document(uid).get(Source.SERVER)
                    .continueWith(docTask -> {
                        boolean isAdmin = docTask.isSuccessful()
                                && docTask.getResult() != null
                                && docTask.getResult().exists();
                        cacheAdminRole(uid, isAdmin);
                        return isAdmin;
                    });
        });
    }

    private void cacheAdminRole(String uid, boolean isAdmin) {
        synchronized (ROLE_CACHE_LOCK) {
            cachedRoleProjectId = projectId;
            cachedRoleUid = uid;
            cachedIsAdmin = isAdmin;
            cachedRoleCheckedAt = System.currentTimeMillis();
        }
    }

    public static void clearRoleCache() {
        synchronized (ROLE_CACHE_LOCK) {
            cachedRoleProjectId = "";
            cachedRoleUid = "";
            cachedIsAdmin = false;
            cachedRoleCheckedAt = 0L;
        }
    }

    public static boolean peekCachedIsAdmin(@Nullable String uid) {
        if (uid == null || uid.trim().isEmpty()) return false;
        synchronized (ROLE_CACHE_LOCK) {
            return cachedIsAdmin && uid.equals(cachedRoleUid);
        }
    }

    /**
     * Submits a Cloud UGC report when signed in and reporting another user's Cloud listing.
     * Safe to invoke alongside local UgcModerationStore hiding.
     */
    public Task<Void> submitListingReport(@Nullable PostItem post, @Nullable String reason) {
        FirebaseUser user = currentUser();
        if (user == null || post == null || !post.isCloudBacked()) {
            return Tasks.forResult(null);
        }
        String reporterUid = user.getUid();
        String listingId = safeTrim(post.getId(), 128);
        String sellerUid = safeTrim(post.getSellerUid(), 128);
        if (listingId.isEmpty() || sellerUid.isEmpty() || reporterUid.equals(sellerUid)) {
            return Tasks.forResult(null);
        }
        String listingTitle = safeTrim(post.getTitle(), 160);
        if (listingTitle.isEmpty()) listingTitle = "Bài đăng Loopi";
        String sellerName = safeTrim(post.getContactName(), 80);
        String cleanReason = safeTrim(reason, 200);
        if (cleanReason.isEmpty()) cleanReason = "Báo cáo vi phạm nội dung";

        return writeDeterministicReport(
                ModerationReport.TARGET_LISTING,
                listingId,
                listingId,
                listingTitle,
                sellerUid,
                sellerName,
                reporterUid,
                cleanReason
        );
    }

    /**
     * Submits a Cloud UGC report for a 1-1 chat conversation associated with a Cloud listing.
     */
    public Task<Void> submitChatRoomReport(@Nullable ChatRoom room, @Nullable String reason) {
        FirebaseUser user = currentUser();
        if (user == null || room == null) {
            return Tasks.forResult(null);
        }
        String reporterUid = user.getUid();
        String listingId = safeTrim(room.getListingId(), 128);
        String sellerUid = safeTrim(room.getSellerUid(), 128);
        String roomId = safeTrim(room.getRoomId(), 260);
        if (listingId.isEmpty() || sellerUid.isEmpty() || roomId.isEmpty() || reporterUid.equals(sellerUid)) {
            return Tasks.forResult(null);
        }
        String listingTitle = safeTrim(room.getListingTitle(), 160);
        if (listingTitle.isEmpty()) listingTitle = "Hội thoại Loopi";
        String sellerName = safeTrim(room.getSellerName(), 80);
        String cleanReason = safeTrim(reason, 200);
        if (cleanReason.isEmpty()) cleanReason = "Báo cáo cuộc trò chuyện vi phạm";

        return writeDeterministicReport(
                ModerationReport.TARGET_CHAT_ROOM,
                roomId,
                listingId,
                listingTitle,
                sellerUid,
                sellerName,
                reporterUid,
                cleanReason
        );
    }

    private Task<Void> writeDeterministicReport(String targetType,
                                                String targetId,
                                                String listingId,
                                                String listingTitle,
                                                String sellerUid,
                                                String sellerName,
                                                String reporterUid,
                                                String reason) {
        String reportId = targetType + "_" + targetId + "_" + reporterUid;
        DocumentReference reportRef = firestore.collection(REPORTS_COLLECTION).document(reportId);
        if (!ModerationReport.TARGET_LISTING.equals(targetType)) {
            return reportRef.get(Source.SERVER).continueWithTask(getTask -> {
                if (getTask.isSuccessful() && getTask.getResult() != null && getTask.getResult().exists()) {
                    return Tasks.forResult(null);
                }
                return reportRef.set(buildReportPayload(targetType, targetId, listingId, listingTitle,
                        sellerUid, sellerName, reporterUid, reason));
            });
        }
        DocumentReference listingRef = firestore.collection(LISTINGS_COLLECTION).document(listingId);
        return firestore.runTransaction(tx -> {
            DocumentSnapshot reportSnap = tx.get(reportRef);
            if (reportSnap.exists()) return null;
            DocumentSnapshot listingSnap = tx.get(listingRef);
            tx.set(reportRef, buildReportPayload(targetType, targetId, listingId, listingTitle,
                    sellerUid, sellerName, reporterUid, reason));
            if (listingSnap.exists() && "ACTIVE".equals(listingSnap.getString("status"))) {
                Long oldCountRaw = listingSnap.getLong("reportCount");
                long nextCount = (oldCountRaw != null ? Math.max(0L, oldCountRaw) : 0L) + 1L;
                Map<String, Object> listingUpdates = new HashMap<>();
                listingUpdates.put("reportCount", nextCount);
                listingUpdates.put("updatedAt", FieldValue.serverTimestamp());
                if (nextCount >= 3L) {
                    listingUpdates.put("moderationStatus", PostItem.MODERATION_PENDING_REVIEW);
                    listingUpdates.put("moderationReason",
                            "Tạm ẩn tự động sau " + nextCount + " báo cáo từ cộng đồng");
                } else {
                    String existingMod = listingSnap.getString("moderationStatus");
                    String existingReason = listingSnap.getString("moderationReason");
                    listingUpdates.put("moderationStatus",
                            existingMod == null ? PostItem.MODERATION_APPROVED : existingMod);
                    listingUpdates.put("moderationReason", existingReason == null ? "" : existingReason);
                }
                tx.update(listingRef, listingUpdates);
            }
            return null;
        });
    }

    private static Map<String, Object> buildReportPayload(String targetType,
                                                          String targetId,
                                                          String listingId,
                                                          String listingTitle,
                                                          String sellerUid,
                                                          String sellerName,
                                                          String reporterUid,
                                                          String reason) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("targetType", targetType);
        payload.put("targetId", targetId);
        payload.put("listingId", listingId);
        payload.put("listingTitle", listingTitle);
        payload.put("sellerUid", sellerUid);
        payload.put("sellerName", sellerName);
        payload.put("reporterUid", reporterUid);
        payload.put("reason", reason);
        payload.put("status", ModerationReport.STATUS_OPEN);
        payload.put("createdAt", FieldValue.serverTimestamp());
        payload.put("updatedAt", FieldValue.serverTimestamp());
        return payload;
    }

    public Task<DashboardSnapshot> loadDashboard() {
        FirebaseUser user = currentUser();
        if (user == null) {
            return Tasks.forException(new IllegalStateException("Vui lòng đăng nhập tài khoản quản trị."));
        }
        String adminUid = user.getUid();
        Task<QuerySnapshot> reportsTask = firestore.collection(REPORTS_COLLECTION)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(PAGE_LIMIT)
                .get(Source.SERVER);
        Task<QuerySnapshot> listingsTask = firestore.collection(LISTINGS_COLLECTION)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(PAGE_LIMIT)
                .get(Source.SERVER);

        return Tasks.whenAllSuccess(reportsTask, listingsTask).continueWith(combined -> {
            if (!combined.isSuccessful()) {
                Exception err = combined.getException();
                throw err != null ? err : new Exception("Không thể tải dữ liệu kiểm duyệt.");
            }
            QuerySnapshot reportDocs = reportsTask.getResult();
            QuerySnapshot listingDocs = listingsTask.getResult();

            List<ModerationReport> reports = reportDocs == null
                    ? new ArrayList<>() : new ArrayList<>(reportDocs.size());
            int openReports = 0;
            if (reportDocs != null) {
                for (DocumentSnapshot doc : reportDocs.getDocuments()) {
                    ModerationReport report = parseReport(doc);
                    if (report != null) {
                        reports.add(report);
                        if (report.isOpen()) openReports++;
                    }
                }
            }

            List<PostItem> listings = listingDocs == null
                    ? new ArrayList<>() : new ArrayList<>(listingDocs.size());
            int activeCount = 0;
            int removedCount = 0;
            if (listingDocs != null) {
                for (DocumentSnapshot doc : listingDocs.getDocuments()) {
                    String rawStatus = doc.getString("status");
                    PostItem item = MarketplaceListingRepository.fromAdminSnapshot(doc, adminUid);
                    if ("ACTIVE".equals(rawStatus)) {
                        activeCount++;
                        if (item != null && item.isPendingAdminReview()) openReports++;
                    } else if (MarketplaceListingRepository.STATUS_REMOVED.equals(rawStatus)) {
                        removedCount++;
                    }
                    if (item != null) listings.add(item);
                }
            }

            return new DashboardSnapshot(reports, listings, openReports, activeCount, removedCount);
        });
    }

    public Task<Void> removeListing(@NonNull String listingId,
                                    @Nullable List<ModerationReport> relatedOpenReports) {
        FirebaseUser user = currentUser();
        if (user == null) {
            return Tasks.forException(new IllegalStateException("Vui lòng đăng nhập tài khoản quản trị."));
        }
        String adminUid = user.getUid();
        WriteBatch batch = firestore.batch();

        Map<String, Object> listingPatch = new HashMap<>();
        listingPatch.put("status", MarketplaceListingRepository.STATUS_REMOVED);
        listingPatch.put("updatedAt", FieldValue.serverTimestamp());
        batch.update(firestore.collection(LISTINGS_COLLECTION).document(listingId), listingPatch);
        resolveRelatedOpenReports(batch, listingId, relatedOpenReports, adminUid,
                ModerationReport.STATUS_RESOLVED, "REMOVED_LISTING");

        return batch.commit().continueWith(task -> {
            if (!task.isSuccessful()) {
                Exception err = task.getException();
                throw err != null ? err : new Exception("Không thể gỡ bài đăng.");
            }
            MarketplaceListingRepository.invalidateActiveCacheForProject(projectId);
            return null;
        });
    }

    public Task<Void> restoreListing(@NonNull String listingId) {
        FirebaseUser user = currentUser();
        if (user == null) {
            return Tasks.forException(new IllegalStateException("Vui lòng đăng nhập tài khoản quản trị."));
        }
        Map<String, Object> listingPatch = new HashMap<>();
        listingPatch.put("status", "ACTIVE");
        listingPatch.put("moderationStatus", PostItem.MODERATION_APPROVED);
        listingPatch.put("moderationReason", "");
        listingPatch.put("updatedAt", FieldValue.serverTimestamp());
        return firestore.collection(LISTINGS_COLLECTION).document(listingId)
                .update(listingPatch)
                .continueWith(task -> {
                    if (!task.isSuccessful()) {
                        Exception err = task.getException();
                        throw err != null ? err : new Exception("Không thể khôi phục bài đăng.");
                    }
                    MarketplaceListingRepository.invalidateActiveCacheForProject(projectId);
                    return null;
                });
    }

    public Task<Void> approvePendingListing(@NonNull String listingId,
                                            @Nullable List<ModerationReport> relatedOpenReports) {
        FirebaseUser user = currentUser();
        if (user == null) {
            return Tasks.forException(new IllegalStateException("Vui lòng đăng nhập tài khoản quản trị."));
        }
        String adminUid = user.getUid();
        WriteBatch batch = firestore.batch();

        Map<String, Object> listingPatch = new HashMap<>();
        listingPatch.put("status", "ACTIVE");
        listingPatch.put("moderationStatus", PostItem.MODERATION_APPROVED);
        listingPatch.put("moderationReason", "");
        listingPatch.put("updatedAt", FieldValue.serverTimestamp());
        batch.update(firestore.collection(LISTINGS_COLLECTION).document(listingId), listingPatch);
        resolveRelatedOpenReports(batch, listingId, relatedOpenReports, adminUid,
                ModerationReport.STATUS_DISMISSED, "APPROVED_LISTING");

        return batch.commit().continueWith(task -> {
            if (!task.isSuccessful()) {
                Exception err = task.getException();
                throw err != null ? err : new Exception("Không thể duyệt bài đăng.");
            }
            MarketplaceListingRepository.invalidateActiveCacheForProject(projectId);
            return null;
        });
    }

    private void resolveRelatedOpenReports(@NonNull WriteBatch batch,
                                           @NonNull String listingId,
                                           @Nullable List<ModerationReport> relatedOpenReports,
                                           @NonNull String adminUid,
                                           @NonNull String targetStatus,
                                           @NonNull String resolutionAction) {
        if (relatedOpenReports == null) return;
        for (ModerationReport r : relatedOpenReports) {
            if (r != null && r.isOpen() && listingId.equals(r.getListingId())) {
                Map<String, Object> reportPatch = new HashMap<>();
                reportPatch.put("status", targetStatus);
                reportPatch.put("resolvedBy", adminUid);
                reportPatch.put("resolutionAction", resolutionAction);
                reportPatch.put("updatedAt", FieldValue.serverTimestamp());
                batch.update(firestore.collection(REPORTS_COLLECTION).document(r.getId()), reportPatch);
            }
        }
    }

    public Task<Void> dismissReport(@NonNull String reportId) {
        FirebaseUser user = currentUser();
        if (user == null) {
            return Tasks.forException(new IllegalStateException("Vui lòng đăng nhập tài khoản quản trị."));
        }
        Map<String, Object> patch = new HashMap<>();
        patch.put("status", ModerationReport.STATUS_DISMISSED);
        patch.put("resolvedBy", user.getUid());
        patch.put("resolutionAction", "DISMISSED");
        patch.put("updatedAt", FieldValue.serverTimestamp());
        return firestore.collection(REPORTS_COLLECTION).document(reportId).update(patch);
    }

    @Nullable
    static ModerationReport parseReport(@Nullable DocumentSnapshot doc) {
        if (doc == null || !doc.exists()) return null;
        String listingId = safeTrim(doc.getString("listingId"), 128);
        String reason = safeTrim(doc.getString("reason"), 200);
        if (listingId.isEmpty() || reason.isEmpty()) return null;

        String targetType = safeTrim(doc.getString("targetType"), 32);
        if (targetType.isEmpty()) targetType = ModerationReport.TARGET_LISTING;
        String targetId = safeTrim(doc.getString("targetId"), 260);
        if (targetId.isEmpty()) targetId = listingId;
        String listingTitle = safeTrim(doc.getString("listingTitle"), 160);
        if (listingTitle.isEmpty()) listingTitle = "Bài đăng Loopi";
        String sellerUid = safeTrim(doc.getString("sellerUid"), 128);
        String sellerName = safeTrim(doc.getString("sellerName"), 80);
        if (sellerName.isEmpty()) sellerName = "Người đăng";
        String reporterUid = safeTrim(doc.getString("reporterUid"), 128);
        String status = safeTrim(doc.getString("status"), 32);
        if (status.isEmpty()) status = ModerationReport.STATUS_OPEN;
        String resolutionAction = safeTrim(doc.getString("resolutionAction"), 40);

        Timestamp ts = doc.getTimestamp("createdAt");
        long millis = ts != null ? ts.toDate().getTime() : 0L;
        String timeText = ts != null
                ? RelativeTimeText.format(millis, System.currentTimeMillis())
                : "Vừa gửi";

        return new ModerationReport(
                doc.getId(),
                targetType,
                targetId,
                listingId,
                listingTitle,
                sellerUid,
                sellerName,
                reporterUid,
                reason,
                status,
                resolutionAction,
                timeText,
                millis
        );
    }

    @Nullable
    private FirebaseUser currentUser() {
        try {
            return auth.getCurrentUser();
        } catch (IllegalStateException ignored) {
            return null;
        }
    }

    private static String safeTrim(@Nullable String raw, int maxLen) {
        if (raw == null) return "";
        String t = raw.trim();
        return t.length() <= maxLen ? t : t.substring(0, maxLen);
    }

    public static List<ModerationReport> filterOpenForListing(@Nullable List<ModerationReport> reports,
                                                              @NonNull String listingId) {
        if (reports == null || reports.isEmpty()) return Collections.emptyList();
        List<ModerationReport> out = new ArrayList<>();
        for (ModerationReport r : reports) {
            if (r != null && r.isOpen() && listingId.equals(r.getListingId())) {
                out.add(r);
            }
        }
        return out;
    }
}
