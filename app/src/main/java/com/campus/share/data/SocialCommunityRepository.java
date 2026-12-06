package com.campus.share.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.campus.share.model.CommunityGroup;
import com.campus.share.model.GroupMember;
import com.campus.share.model.PostComment;
import com.campus.share.model.PostItem;
import com.campus.share.utils.ContentModerationFilter;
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
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.WriteBatch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Cloud persistence for Facebook-style Community Groups, Personal Wall feeds,
 * real-time Likes, and Public Comments.
 */
public final class SocialCommunityRepository {

    public static final int GROUP_PAGE_SIZE = 12;

    public static final class GroupPage {
        @NonNull public final List<CommunityGroup> groups;
        @Nullable public final DocumentSnapshot lastCursor;
        public final boolean hasMore;

        public GroupPage(@NonNull List<CommunityGroup> groups,
                         @Nullable DocumentSnapshot lastCursor,
                         boolean hasMore) {
            this.groups = groups;
            this.lastCursor = lastCursor;
            this.hasMore = hasMore;
        }
    }

    public interface CommentsListener {
        void onCommentsUpdated(@NonNull List<PostComment> comments);
    }

    private static final String GROUPS_COLLECTION = "groups";
    private static final String MEMBERS_SUBCOLLECTION = "members";
    private static final String LISTINGS_COLLECTION = "listings";
    private static final String LIKES_SUBCOLLECTION = "likes";
    private static final String COMMENTS_SUBCOLLECTION = "comments";

    private static final long GROUPS_CACHE_TTL_MS = 30_000L;
    private static final Object GROUPS_CACHE_LOCK = new Object();
    private static String cachedGroupsProjectId = "";
    private static String cachedGroupsUid = null;
    private static List<CommunityGroup> cachedGroups = null;
    private static long cachedGroupsAt;

    private final FirebaseFirestore firestore;
    private final FirebaseAuth auth;
    private final String projectId;

    public SocialCommunityRepository() {
        this(FirebaseFirestore.getInstance());
    }

    public SocialCommunityRepository(@NonNull FirebaseFirestore firestore) {
        this.firestore = firestore;
        this.auth = FirebaseAuth.getInstance(firestore.getApp());
        this.projectId = firestore.getApp().getOptions().getProjectId();
    }

    @Nullable
    public List<CommunityGroup> peekCachedGroups() {
        String uid = currentUid();
        synchronized (GROUPS_CACHE_LOCK) {
            if (cachedGroups != null
                    && Objects.equals(projectId, cachedGroupsProjectId)
                    && Objects.equals(uid, cachedGroupsUid)
                    && System.currentTimeMillis() - cachedGroupsAt < GROUPS_CACHE_TTL_MS) {
                return copyGroups(cachedGroups);
            }
            return null;
        }
    }

    public void invalidateGroupsCache() {
        synchronized (GROUPS_CACHE_LOCK) {
            cachedGroups = null;
            cachedGroupsAt = 0L;
        }
    }

    public Task<List<CommunityGroup>> loadActiveGroups(boolean forceRefresh) {
        List<CommunityGroup> cached = forceRefresh ? null : peekCachedGroups();
        if (cached != null) return Tasks.forResult(cached);

        final String uid = currentUid();
        return firestore.collection(GROUPS_COLLECTION)
                .whereEqualTo("status", CommunityGroup.STATUS_ACTIVE)
                .limit(60)
                .get(Source.SERVER)
                .continueWithTask(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) {
                        Exception e = task.getException();
                        return Tasks.forException(e != null ? e : new Exception("Không thể tải danh sách hội nhóm."));
                    }
                    List<DocumentSnapshot> docs = task.getResult().getDocuments();
                    List<CommunityGroup> groups = new ArrayList<>(docs.size());
                    for (DocumentSnapshot doc : docs) {
                        CommunityGroup g = parseGroup(doc, false);
                        if (g != null) groups.add(g);
                    }
                    groups.sort((a, b) -> Integer.compare(b.getMemberCount(), a.getMemberCount()));
                    return hydrateMembership(groups, uid).continueWith(done -> {
                        cacheGroups(uid, groups);
                        return groups;
                    });
                });
    }

    public Task<GroupPage> loadActiveGroupsPage(@Nullable DocumentSnapshot startAfter, int pageSize) {
        return loadActiveGroupsPage(startAfter, pageSize, false);
    }

    public Task<GroupPage> loadActiveGroupsPage(@Nullable DocumentSnapshot startAfter,
                                                int pageSize,
                                                boolean forceRefresh) {
        if (forceRefresh && startAfter == null) {
            invalidateGroupsCache();
        }
        final String uid = currentUid();
        final int safeLimit = Math.max(1, Math.min(pageSize, 60));
        Query query = firestore.collection(GROUPS_COLLECTION)
                .whereEqualTo("status", CommunityGroup.STATUS_ACTIVE);
        if (startAfter != null) {
            query = query.startAfter(startAfter);
        }
        return query.limit(safeLimit)
                .get(Source.SERVER)
                .continueWithTask(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) {
                        Exception e = task.getException();
                        return Tasks.forException(e != null ? e : new Exception("Không thể tải danh sách hội nhóm."));
                    }
                    List<DocumentSnapshot> docs = task.getResult().getDocuments();
                    DocumentSnapshot cursor = docs.isEmpty() ? startAfter : docs.get(docs.size() - 1);
                    boolean hasMore = docs.size() >= safeLimit && cursor != null;
                    List<CommunityGroup> groups = new ArrayList<>(docs.size());
                    for (DocumentSnapshot doc : docs) {
                        CommunityGroup g = parseGroup(doc, false);
                        if (g != null) groups.add(g);
                    }
                    return hydrateMembership(groups, uid)
                            .continueWith(done -> new GroupPage(groups, cursor, hasMore));
                });
    }

    private Task<Void> hydrateMembership(@NonNull List<CommunityGroup> groups, @Nullable String uid) {
        if (uid == null || uid.isEmpty() || groups.isEmpty()) {
            return Tasks.forResult(null);
        }
        List<Task<DocumentSnapshot>> memberChecks = new ArrayList<>(groups.size());
        for (CommunityGroup g : groups) {
            memberChecks.add(firestore.collection(GROUPS_COLLECTION)
                    .document(g.getId())
                    .collection(MEMBERS_SUBCOLLECTION)
                    .document(uid)
                    .get(Source.SERVER));
        }
        return Tasks.whenAllComplete(memberChecks).continueWith(done -> {
            for (int i = 0; i < groups.size(); i++) {
                Task<DocumentSnapshot> check = memberChecks.get(i);
                DocumentSnapshot memberDoc = check.isSuccessful() ? check.getResult() : null;
                boolean exists = memberDoc != null && memberDoc.exists();
                String mStatus = exists ? safeTrim(memberDoc.getString("status"), 24) : "";
                boolean pending = exists && GroupMember.STATUS_PENDING.equals(mStatus);
                groups.get(i).setJoinedByMe(exists && !pending);
                groups.get(i).setPendingJoinByMe(pending);
            }
            return null;
        });
    }

    public static List<CommunityGroup> mergeGroupPage(@Nullable List<CommunityGroup> existing,
                                                      @Nullable List<CommunityGroup> nextPage) {
        Map<String, CommunityGroup> merged = new LinkedHashMap<>();
        if (existing != null) {
            for (CommunityGroup g : existing) {
                if (g != null) merged.put(g.getId(), g);
            }
        }
        if (nextPage != null) {
            for (CommunityGroup g : nextPage) {
                if (g != null) merged.put(g.getId(), g);
            }
        }
        return new ArrayList<>(merged.values());
    }

    public Task<List<CommunityGroup>> loadAllGroupsForAdmin() {
        return firestore.collection(GROUPS_COLLECTION)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .get(Source.SERVER)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) {
                        Exception e = task.getException();
                        throw e != null ? e : new Exception("Không thể tải hội nhóm.");
                    }
                    List<CommunityGroup> out = new ArrayList<>();
                    for (DocumentSnapshot doc : task.getResult().getDocuments()) {
                        CommunityGroup g = parseGroup(doc, false);
                        if (g != null) out.add(g);
                    }
                    return out;
                });
    }

    public Task<Void> setGroupModerationStatus(@NonNull String groupId, @NonNull String status) {
        Map<String, Object> patch = new HashMap<>();
        patch.put("status", status);
        patch.put("updatedAt", FieldValue.serverTimestamp());
        return firestore.collection(GROUPS_COLLECTION).document(groupId)
                .update(patch)
                .continueWith(t -> {
                    if (!t.isSuccessful()) {
                        Exception e = t.getException();
                        throw e != null ? e : new Exception("Không thể cập nhật trạng thái nhóm.");
                    }
                    invalidateGroupsCache();
                    return null;
                });
    }

    public Task<CommunityGroup> createGroup(@NonNull String name,
                                            @NonNull String description,
                                            @NonNull String topicTag,
                                            @NonNull String locationScope,
                                            @NonNull String creatorDisplayName) {
        return createGroup(name, description, topicTag, locationScope, creatorDisplayName, false, false);
    }

    public Task<CommunityGroup> createGroup(@NonNull String name,
                                            @NonNull String description,
                                            @NonNull String topicTag,
                                            @NonNull String locationScope,
                                            @NonNull String creatorDisplayName,
                                            boolean requireMemberApproval,
                                            boolean requirePostApproval) {
        FirebaseUser user = currentUser();
        if (user == null) {
            return Tasks.forException(new IllegalStateException("Vui lòng đăng nhập để tạo nhóm."));
        }
        String uid = user.getUid();
        String cleanName = safeTrim(name, 100);
        String cleanDesc = safeTrim(description, 600);
        String cleanTopic = safeTrim(topicTag, 60);
        if (cleanTopic.isEmpty()) cleanTopic = "Cộng đồng";
        String cleanLoc = safeTrim(locationScope, 80);
        if (cleanLoc.isEmpty()) cleanLoc = "Toàn quốc";
        String cleanCreator = safeTrim(creatorDisplayName, 80);
        if (cleanCreator.isEmpty()) cleanCreator = "Thành viên Loopi";

        if (cleanName.length() < 4 || cleanDesc.isEmpty()) {
            return Tasks.forException(new IllegalArgumentException("Tên nhóm cần ít nhất 4 ký tự và có mô tả ngắn."));
        }

        String groupId = "grp_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        DocumentReference groupRef = firestore.collection(GROUPS_COLLECTION).document(groupId);
        DocumentReference memberRef = groupRef.collection(MEMBERS_SUBCOLLECTION).document(uid);

        Map<String, Object> groupData = new HashMap<>();
        groupData.put("name", cleanName);
        groupData.put("description", cleanDesc);
        groupData.put("topicTag", cleanTopic);
        groupData.put("locationScope", cleanLoc);
        groupData.put("creatorUid", uid);
        groupData.put("creatorName", cleanCreator);
        groupData.put("memberCount", 1);
        groupData.put("status", CommunityGroup.STATUS_ACTIVE);
        groupData.put("requireMemberApproval", requireMemberApproval);
        groupData.put("requirePostApproval", requirePostApproval);
        groupData.put("createdAt", FieldValue.serverTimestamp());
        groupData.put("updatedAt", FieldValue.serverTimestamp());

        Map<String, Object> memberData = new HashMap<>();
        memberData.put("uid", uid);
        memberData.put("displayName", cleanCreator);
        memberData.put("role", GroupMember.ROLE_OWNER);
        memberData.put("status", GroupMember.STATUS_ACTIVE);
        memberData.put("joinedAt", FieldValue.serverTimestamp());

        WriteBatch batch = firestore.batch();
        batch.set(groupRef, groupData);
        batch.set(memberRef, memberData);

        final String finalTopic = cleanTopic;
        final String finalLoc = cleanLoc;
        final String finalCreator = cleanCreator;
        return batch.commit().continueWith(t -> {
            if (!t.isSuccessful()) {
                Exception e = t.getException();
                throw e != null ? e : new Exception("Không thể tạo nhóm mới.");
            }
            invalidateGroupsCache();
            return new CommunityGroup(groupId, cleanName, cleanDesc, finalTopic, finalLoc,
                    uid, finalCreator, 1, CommunityGroup.STATUS_ACTIVE,
                    requireMemberApproval, requirePostApproval, true, false);
        });
    }

    public Task<CommunityGroup> toggleMembership(@NonNull CommunityGroup group,
                                                 @NonNull String displayName) {
        FirebaseUser user = currentUser();
        if (user == null) {
            return Tasks.forException(new IllegalStateException("Vui lòng đăng nhập để tham gia nhóm."));
        }
        String uid = user.getUid();
        if (group.isOwnedBy(uid)) {
            return Tasks.forException(new IllegalStateException(
                    "Quản trị viên không thể tự rời nhóm. Hãy chuyển quyền Admin hoặc đóng nhóm."));
        }
        String cleanName = safeTrim(displayName, 80);
        if (cleanName.isEmpty()) cleanName = "Thành viên Loopi";

        DocumentReference groupRef = firestore.collection(GROUPS_COLLECTION).document(group.getId());
        DocumentReference memberRef = groupRef.collection(MEMBERS_SUBCOLLECTION).document(uid);
        final String finalName = cleanName;

        return Tasks.whenAllSuccess(groupRef.get(Source.SERVER), memberRef.get(Source.SERVER))
                .continueWithTask(readTask -> {
                    DocumentSnapshot groupSnap = (DocumentSnapshot) readTask.getResult().get(0);
                    DocumentSnapshot memberSnap = (DocumentSnapshot) readTask.getResult().get(1);
                    if (groupSnap == null || !groupSnap.exists()) {
                        return Tasks.forException(new IllegalStateException("Nhóm không còn tồn tại."));
                    }
                    Long rawCount = groupSnap.getLong("memberCount");
                    int currentCount = rawCount != null ? Math.max(0, rawCount.intValue()) : 1;
                    boolean requiresApproval = Boolean.TRUE.equals(groupSnap.getBoolean("requireMemberApproval"));
                    boolean currentlyExists = memberSnap != null && memberSnap.exists();
                    String existingStatus = currentlyExists ? safeTrim(memberSnap.getString("status"), 24) : "";
                    boolean wasPending = currentlyExists && GroupMember.STATUS_PENDING.equals(existingStatus);
                    boolean wasActive = currentlyExists && !wasPending;

                    if (wasPending) {
                        return memberRef.delete().continueWith(delTask -> {
                            if (!delTask.isSuccessful()) {
                                Exception e = delTask.getException();
                                throw e != null ? e : new Exception("Không thể hủy yêu cầu tham gia.");
                            }
                            group.setJoinedByMe(false);
                            group.setPendingJoinByMe(false);
                            invalidateGroupsCache();
                            return group;
                        });
                    }

                    if (!currentlyExists && requiresApproval) {
                        Map<String, Object> memberData = new HashMap<>();
                        memberData.put("uid", uid);
                        memberData.put("displayName", finalName);
                        memberData.put("role", GroupMember.ROLE_MEMBER);
                        memberData.put("status", GroupMember.STATUS_PENDING);
                        memberData.put("joinedAt", FieldValue.serverTimestamp());
                        return memberRef.set(memberData).continueWith(reqTask -> {
                            if (!reqTask.isSuccessful()) {
                                Exception e = reqTask.getException();
                                throw e != null ? e : new Exception("Không thể gửi yêu cầu tham gia nhóm.");
                            }
                            group.setJoinedByMe(false);
                            group.setPendingJoinByMe(true);
                            invalidateGroupsCache();
                            return group;
                        });
                    }

                    int nextCount = wasActive ? Math.max(0, currentCount - 1) : currentCount + 1;
                    boolean nextJoined = !wasActive;

                    WriteBatch batch = firestore.batch();
                    if (wasActive) {
                        batch.delete(memberRef);
                    } else {
                        Map<String, Object> memberData = new HashMap<>();
                        memberData.put("uid", uid);
                        memberData.put("displayName", finalName);
                        memberData.put("role", GroupMember.ROLE_MEMBER);
                        memberData.put("status", GroupMember.STATUS_ACTIVE);
                        memberData.put("joinedAt", FieldValue.serverTimestamp());
                        batch.set(memberRef, memberData);
                    }
                    Map<String, Object> patch = new HashMap<>();
                    patch.put("memberCount", nextCount);
                    patch.put("updatedAt", FieldValue.serverTimestamp());
                    batch.update(groupRef, patch);

                    return batch.commit().continueWith(commitTask -> {
                        if (!commitTask.isSuccessful()) {
                            Exception e = commitTask.getException();
                            throw e != null ? e : new Exception("Không thể cập nhật thành viên nhóm.");
                        }
                        group.setJoinedByMe(nextJoined);
                        group.setPendingJoinByMe(false);
                        group.setMemberCount(Math.max(1, nextCount));
                        invalidateGroupsCache();
                        return group;
                    });
                });
    }

    public Task<CommunityGroup> updateGroupSettings(@NonNull CommunityGroup group,
                                                    @NonNull String name,
                                                    @NonNull String description,
                                                    @NonNull String topicTag,
                                                    @NonNull String locationScope,
                                                    boolean requireMemberApproval,
                                                    boolean requirePostApproval) {
        String uid = currentUid();
        if (uid == null || !group.isOwnedBy(uid)) {
            return Tasks.forException(new IllegalStateException("Chỉ Quản trị viên nhóm mới có quyền chỉnh sửa."));
        }
        String cleanName = safeTrim(name, 100);
        String cleanDesc = safeTrim(description, 600);
        String cleanTopic = safeTrim(topicTag, 60);
        if (cleanTopic.isEmpty()) cleanTopic = "Cộng đồng";
        String cleanLoc = safeTrim(locationScope, 80);
        if (cleanLoc.isEmpty()) cleanLoc = "Toàn quốc";
        if (cleanName.length() < 4 || cleanDesc.isEmpty()) {
            return Tasks.forException(new IllegalArgumentException("Tên nhóm cần ít nhất 4 ký tự và có mô tả ngắn."));
        }

        Map<String, Object> patch = new HashMap<>();
        patch.put("name", cleanName);
        patch.put("description", cleanDesc);
        patch.put("topicTag", cleanTopic);
        patch.put("locationScope", cleanLoc);
        patch.put("requireMemberApproval", requireMemberApproval);
        patch.put("requirePostApproval", requirePostApproval);
        patch.put("updatedAt", FieldValue.serverTimestamp());

        final String finalTopic = cleanTopic;
        final String finalLoc = cleanLoc;
        return firestore.collection(GROUPS_COLLECTION).document(group.getId())
                .update(patch)
                .continueWith(t -> {
                    if (!t.isSuccessful()) {
                        Exception e = t.getException();
                        throw e != null ? e : new Exception("Không thể cập nhật cài đặt nhóm.");
                    }
                    group.updateSettings(cleanName, cleanDesc, finalTopic, finalLoc,
                            requireMemberApproval, requirePostApproval);
                    invalidateGroupsCache();
                    return group;
                });
    }

    public Task<Void> closeGroupByOwner(@NonNull CommunityGroup group) {
        String uid = currentUid();
        if (uid == null || !group.isOwnedBy(uid)) {
            return Tasks.forException(new IllegalStateException("Chỉ Quản trị viên nhóm mới có quyền đóng nhóm."));
        }
        return setGroupModerationStatus(group.getId(), CommunityGroup.STATUS_REMOVED);
    }

    public Task<List<GroupMember>> loadGroupMembers(@NonNull String groupId) {
        return firestore.collection(GROUPS_COLLECTION)
                .document(groupId)
                .collection(MEMBERS_SUBCOLLECTION)
                .get(Source.SERVER)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) {
                        Exception e = task.getException();
                        throw e != null ? e : new Exception("Không thể tải danh sách thành viên.");
                    }
                    List<DocumentSnapshot> docs = task.getResult().getDocuments();
                    List<GroupMember> members = new ArrayList<>(docs.size());
                    for (DocumentSnapshot doc : docs) {
                        String mUid = safeTrim(doc.getString("uid"), 128);
                        if (mUid.isEmpty()) mUid = doc.getId();
                        String mName = safeTrim(doc.getString("displayName"), 80);
                        if (mName.isEmpty()) mName = "Thành viên Loopi";
                        String role = safeTrim(doc.getString("role"), 24);
                        if (role.isEmpty()) role = GroupMember.ROLE_MEMBER;
                        String status = safeTrim(doc.getString("status"), 24);
                        if (status.isEmpty()) status = GroupMember.STATUS_ACTIVE;
                        members.add(new GroupMember(mUid, mName, role, status));
                    }
                    members.sort((a, b) -> {
                        if (a.isPending() != b.isPending()) return a.isPending() ? -1 : 1;
                        if (a.isOwner() != b.isOwner()) return a.isOwner() ? -1 : 1;
                        return a.getDisplayName().compareToIgnoreCase(b.getDisplayName());
                    });
                    return members;
                });
    }

    public Task<CommunityGroup> approveMemberRequest(@NonNull CommunityGroup group, @NonNull String targetUid) {
        String uid = currentUid();
        if (uid == null || !group.isOwnedBy(uid)) {
            return Tasks.forException(new IllegalStateException("Chỉ Quản trị viên nhóm mới có quyền duyệt thành viên."));
        }
        DocumentReference groupRef = firestore.collection(GROUPS_COLLECTION).document(group.getId());
        DocumentReference memberRef = groupRef.collection(MEMBERS_SUBCOLLECTION).document(targetUid);
        return Tasks.whenAllSuccess(groupRef.get(Source.SERVER), memberRef.get(Source.SERVER))
                .continueWithTask(readTask -> {
                    DocumentSnapshot groupSnap = (DocumentSnapshot) readTask.getResult().get(0);
                    DocumentSnapshot memberSnap = (DocumentSnapshot) readTask.getResult().get(1);
                    if (groupSnap == null || !groupSnap.exists()) {
                        return Tasks.forException(new IllegalStateException("Nhóm không còn tồn tại."));
                    }
                    if (memberSnap == null || !memberSnap.exists()) {
                        return Tasks.forException(new IllegalStateException("Yêu cầu tham gia đã bị hủy."));
                    }
                    if (!GroupMember.STATUS_PENDING.equals(safeTrim(memberSnap.getString("status"), 24))) {
                        return Tasks.forResult(group);
                    }
                    Long rawCount = groupSnap.getLong("memberCount");
                    int nextCount = (rawCount != null ? Math.max(1, rawCount.intValue()) : 1) + 1;
                    WriteBatch batch = firestore.batch();
                    batch.update(memberRef, "status", GroupMember.STATUS_ACTIVE);
                    Map<String, Object> patch = new HashMap<>();
                    patch.put("memberCount", nextCount);
                    patch.put("updatedAt", FieldValue.serverTimestamp());
                    batch.update(groupRef, patch);
                    return batch.commit().continueWith(commitTask -> {
                        if (!commitTask.isSuccessful()) {
                            Exception e = commitTask.getException();
                            throw e != null ? e : new Exception("Không thể duyệt thành viên.");
                        }
                        group.setMemberCount(nextCount);
                        invalidateGroupsCache();
                        return group;
                    });
                });
    }

    public Task<CommunityGroup> removeOrRejectMember(@NonNull CommunityGroup group, @NonNull GroupMember member) {
        String uid = currentUid();
        if (uid == null || !group.isOwnedBy(uid)) {
            return Tasks.forException(new IllegalStateException("Chỉ Quản trị viên nhóm mới có quyền quản lý thành viên."));
        }
        if (group.isOwnedBy(member.getUid())) {
            return Tasks.forException(new IllegalStateException("Không thể xóa Quản trị viên đang giữ nhóm."));
        }
        DocumentReference groupRef = firestore.collection(GROUPS_COLLECTION).document(group.getId());
        DocumentReference memberRef = groupRef.collection(MEMBERS_SUBCOLLECTION).document(member.getUid());
        return Tasks.whenAllSuccess(groupRef.get(Source.SERVER), memberRef.get(Source.SERVER))
                .continueWithTask(readTask -> {
                    DocumentSnapshot groupSnap = (DocumentSnapshot) readTask.getResult().get(0);
                    DocumentSnapshot memberSnap = (DocumentSnapshot) readTask.getResult().get(1);
                    if (groupSnap == null || !groupSnap.exists()) {
                        return Tasks.forException(new IllegalStateException("Nhóm không còn tồn tại."));
                    }
                    if (memberSnap == null || !memberSnap.exists()) {
                        return Tasks.forResult(group);
                    }
                    boolean wasPending = GroupMember.STATUS_PENDING.equals(safeTrim(memberSnap.getString("status"), 24));
                    if (wasPending) {
                        return memberRef.delete().continueWith(delTask -> {
                            if (!delTask.isSuccessful()) {
                                Exception e = delTask.getException();
                                throw e != null ? e : new Exception("Không thể từ chối yêu cầu.");
                            }
                            return group;
                        });
                    }
                    Long rawCount = groupSnap.getLong("memberCount");
                    int nextCount = Math.max(1, (rawCount != null ? rawCount.intValue() : 1) - 1);
                    WriteBatch batch = firestore.batch();
                    batch.delete(memberRef);
                    Map<String, Object> patch = new HashMap<>();
                    patch.put("memberCount", nextCount);
                    patch.put("updatedAt", FieldValue.serverTimestamp());
                    batch.update(groupRef, patch);
                    return batch.commit().continueWith(commitTask -> {
                        if (!commitTask.isSuccessful()) {
                            Exception e = commitTask.getException();
                            throw e != null ? e : new Exception("Không thể mời thành viên rời nhóm.");
                        }
                        group.setMemberCount(nextCount);
                        invalidateGroupsCache();
                        return group;
                    });
                });
    }

    public Task<CommunityGroup> transferOwnership(@NonNull CommunityGroup group, @NonNull GroupMember newOwner) {
        String uid = currentUid();
        if (uid == null || !group.isOwnedBy(uid)) {
            return Tasks.forException(new IllegalStateException("Chỉ Quản trị viên hiện tại mới có thể chuyển quyền."));
        }
        if (newOwner.isPending() || uid.equals(newOwner.getUid())) {
            return Tasks.forException(new IllegalArgumentException("Hãy chọn một thành viên đang hoạt động trong nhóm."));
        }
        DocumentReference groupRef = firestore.collection(GROUPS_COLLECTION).document(group.getId());
        DocumentReference oldOwnerRef = groupRef.collection(MEMBERS_SUBCOLLECTION).document(uid);
        DocumentReference newOwnerRef = groupRef.collection(MEMBERS_SUBCOLLECTION).document(newOwner.getUid());

        WriteBatch batch = firestore.batch();
        Map<String, Object> groupPatch = new HashMap<>();
        groupPatch.put("creatorUid", newOwner.getUid());
        groupPatch.put("creatorName", newOwner.getDisplayName());
        groupPatch.put("updatedAt", FieldValue.serverTimestamp());
        batch.update(groupRef, groupPatch);
        batch.update(newOwnerRef, "role", GroupMember.ROLE_OWNER);
        batch.update(oldOwnerRef, "role", GroupMember.ROLE_MEMBER);

        return batch.commit().continueWith(t -> {
            if (!t.isSuccessful()) {
                Exception e = t.getException();
                throw e != null ? e : new Exception("Không thể chuyển quyền Quản trị viên.");
            }
            group.updateCreator(newOwner.getUid(), newOwner.getDisplayName());
            invalidateGroupsCache();
            return group;
        });
    }

    public Task<Set<String>> loadLikedPostIds(@NonNull List<PostItem> posts) {
        String uid = currentUid();
        if (uid == null || uid.isEmpty() || posts.isEmpty()) {
            return Tasks.forResult(Collections.emptySet());
        }
        List<PostItem> cloudPosts = new ArrayList<>();
        List<Task<DocumentSnapshot>> tasks = new ArrayList<>();
        for (PostItem p : posts) {
            if (p != null && p.isCloudBacked() && p.getId() != null && !p.getId().isEmpty()) {
                cloudPosts.add(p);
                tasks.add(firestore.collection(LISTINGS_COLLECTION)
                        .document(p.getId())
                        .collection(LIKES_SUBCOLLECTION)
                        .document(uid)
                        .get(Source.SERVER));
            }
        }
        if (tasks.isEmpty()) return Tasks.forResult(Collections.emptySet());
        return Tasks.whenAllComplete(tasks).continueWith(done -> {
            Set<String> liked = new HashSet<>();
            for (int i = 0; i < cloudPosts.size(); i++) {
                Task<DocumentSnapshot> t = tasks.get(i);
                if (t.isSuccessful() && t.getResult() != null && t.getResult().exists()) {
                    liked.add(cloudPosts.get(i).getId());
                }
            }
            return liked;
        });
    }

    public Task<PostItem> toggleLike(@NonNull PostItem post) {
        FirebaseUser user = currentUser();
        if (user == null) {
            return Tasks.forException(new IllegalStateException("Vui lòng đăng nhập để thả tim bài viết."));
        }
        if (!post.isCloudBacked() || post.getId() == null || post.getId().isEmpty()) {
            boolean next = !post.isLikedByMe();
            post.setLikedByMe(next);
            post.setLikeCount(Math.max(0, post.getLikeCount() + (next ? 1 : -1)));
            return Tasks.forResult(post);
        }
        String uid = user.getUid();
        DocumentReference listingRef = firestore.collection(LISTINGS_COLLECTION).document(post.getId());
        DocumentReference likeRef = listingRef.collection(LIKES_SUBCOLLECTION).document(uid);

        return Tasks.whenAllSuccess(listingRef.get(Source.SERVER), likeRef.get(Source.SERVER))
                .continueWithTask(readTask -> {
                    DocumentSnapshot listingSnap = (DocumentSnapshot) readTask.getResult().get(0);
                    DocumentSnapshot likeSnap = (DocumentSnapshot) readTask.getResult().get(1);
                    if (listingSnap == null || !listingSnap.exists()) {
                        return Tasks.forException(new IllegalStateException("Bài viết không còn tồn tại."));
                    }
                    Long rawLikes = listingSnap.getLong("likeCount");
                    int currentLikes = rawLikes != null ? Math.max(0, rawLikes.intValue()) : 0;
                    boolean wasLiked = likeSnap != null && likeSnap.exists();
                    int nextLikes = wasLiked ? Math.max(0, currentLikes - 1) : currentLikes + 1;
                    boolean nextLiked = !wasLiked;

                    WriteBatch batch = firestore.batch();
                    if (wasLiked) {
                        batch.delete(likeRef);
                    } else {
                        Map<String, Object> likeDoc = new HashMap<>();
                        likeDoc.put("uid", uid);
                        likeDoc.put("createdAt", FieldValue.serverTimestamp());
                        batch.set(likeRef, likeDoc);
                    }
                    batch.update(listingRef, "likeCount", nextLikes);
                    return batch.commit().continueWith(commitTask -> {
                        if (!commitTask.isSuccessful()) {
                            Exception e = commitTask.getException();
                            throw e != null ? e : new Exception("Chưa thể cập nhật lượt thích.");
                        }
                        post.setLikedByMe(nextLiked);
                        post.setLikeCount(nextLikes);
                        MarketplaceListingRepository.invalidateActiveCacheForProject(projectId);
                        return post;
                    });
                });
    }

    public ListenerRegistration listenComments(@NonNull String listingId,
                                               @NonNull CommentsListener listener) {
        return firestore.collection(LISTINGS_COLLECTION)
                .document(listingId)
                .collection(COMMENTS_SUBCOLLECTION)
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .limit(100)
                .addSnapshotListener((snapshots, error) -> {
                    if (error != null || snapshots == null) return;
                    List<DocumentSnapshot> docs = snapshots.getDocuments();
                    List<PostComment> comments = new ArrayList<>(docs.size());
                    for (DocumentSnapshot doc : docs) {
                        PostComment c = parseComment(doc);
                        if (c != null) comments.add(c);
                    }
                    listener.onCommentsUpdated(comments);
                });
    }

    public Task<Void> addComment(@NonNull String listingId,
                                 @NonNull String authorName,
                                 @NonNull String rawText) {
        FirebaseUser user = currentUser();
        if (user == null) {
            return Tasks.forException(new IllegalStateException("Vui lòng đăng nhập để bình luận."));
        }
        String cleanText = safeTrim(rawText, 500);
        ContentModerationFilter.FilterVerdict verdict =
                ContentModerationFilter.evaluateComment(cleanText);
        if (verdict.isBlocked()) {
            return Tasks.forException(new IllegalArgumentException(verdict.reason));
        }
        String cleanAuthor = safeTrim(authorName, 80);
        if (cleanAuthor.isEmpty()) cleanAuthor = "Thành viên Loopi";

        DocumentReference listingRef = firestore.collection(LISTINGS_COLLECTION).document(listingId);
        String commentId = "cmt_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        DocumentReference commentRef = listingRef.collection(COMMENTS_SUBCOLLECTION).document(commentId);
        final String finalAuthor = cleanAuthor;

        return listingRef.get(Source.SERVER).continueWithTask(readTask -> {
            DocumentSnapshot snap = readTask.getResult();
            if (!readTask.isSuccessful() || snap == null || !snap.exists()) {
                return Tasks.forException(new IllegalStateException("Bài viết không còn khả dụng."));
            }
            Long rawCount = snap.getLong("commentCount");
            int nextCount = (rawCount != null ? Math.max(0, rawCount.intValue()) : 0) + 1;

            Map<String, Object> commentData = new HashMap<>();
            commentData.put("authorUid", user.getUid());
            commentData.put("authorName", finalAuthor);
            commentData.put("text", cleanText);
            commentData.put("createdAt", FieldValue.serverTimestamp());

            WriteBatch batch = firestore.batch();
            batch.set(commentRef, commentData);
            batch.update(listingRef, "commentCount", nextCount);
            return batch.commit().continueWith(t -> {
                if (!t.isSuccessful()) {
                    Exception e = t.getException();
                    throw e != null ? e : new Exception("Không thể gửi bình luận.");
                }
                MarketplaceListingRepository.invalidateActiveCacheForProject(projectId);
                return null;
            });
        });
    }

    public Task<Void> deleteComment(@NonNull String listingId, @NonNull String commentId) {
        DocumentReference listingRef = firestore.collection(LISTINGS_COLLECTION).document(listingId);
        DocumentReference commentRef = listingRef.collection(COMMENTS_SUBCOLLECTION).document(commentId);

        return listingRef.get(Source.SERVER).continueWithTask(readTask -> {
            DocumentSnapshot snap = readTask.getResult();
            Long rawCount = (readTask.isSuccessful() && snap != null) ? snap.getLong("commentCount") : null;
            int nextCount = Math.max(0, (rawCount != null ? rawCount.intValue() : 1) - 1);

            WriteBatch batch = firestore.batch();
            batch.delete(commentRef);
            if (snap != null && snap.exists() && "ACTIVE".equals(snap.getString("status"))) {
                batch.update(listingRef, "commentCount", nextCount);
            }
            return batch.commit().continueWith(t -> {
                if (!t.isSuccessful()) {
                    Exception e = t.getException();
                    throw e != null ? e : new Exception("Không thể xóa bình luận.");
                }
                MarketplaceListingRepository.invalidateActiveCacheForProject(projectId);
                return null;
            });
        });
    }

    public Task<Boolean> setCommentsLocked(@NonNull String listingId, boolean locked) {
        String uid = currentUid();
        if (uid == null || uid.isEmpty()) {
            return Tasks.forException(new IllegalStateException("Vui lòng đăng nhập để thay đổi bình luận."));
        }
        Map<String, Object> updates = new HashMap<>();
        updates.put("commentsLocked", locked);
        updates.put("updatedAt", FieldValue.serverTimestamp());
        return firestore.collection(LISTINGS_COLLECTION)
                .document(listingId)
                .update(updates)
                .continueWith(task -> {
                    if (!task.isSuccessful()) {
                        Exception e = task.getException();
                        throw e != null ? e : new Exception("Không thể cập nhật trạng thái bình luận.");
                    }
                    MarketplaceListingRepository.invalidateActiveCacheForProject(projectId);
                    return locked;
                });
    }

    public Task<Boolean> loadListingCommentsLocked(@NonNull String listingId) {
        return firestore.collection(LISTINGS_COLLECTION)
                .document(listingId)
                .get(Source.SERVER)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null || !task.getResult().exists()) {
                        return false;
                    }
                    return Boolean.TRUE.equals(task.getResult().getBoolean("commentsLocked"));
                });
    }

    public Task<String> loadGroupOwnerUid(@NonNull String groupId) {
        String cleanId = groupId.trim();
        if (cleanId.isEmpty()) return Tasks.forResult("");
        List<CommunityGroup> cached = peekCachedGroups();
        if (cached != null) {
            for (CommunityGroup g : cached) {
                if (cleanId.equals(g.getId())) {
                    return Tasks.forResult(g.getCreatorUid());
                }
            }
        }
        return firestore.collection(GROUPS_COLLECTION)
                .document(cleanId)
                .get(Source.SERVER)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null || !task.getResult().exists()) {
                        return "";
                    }
                    String owner = task.getResult().getString("creatorUid");
                    return owner == null ? "" : owner;
                });
    }

    public Task<List<PostItem>> loadPublicWallListings(@NonNull String sellerUid) {
        return new MarketplaceListingRepository(firestore).loadActiveListings(false)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) {
                        Exception e = task.getException();
                        throw e != null ? e : new Exception("Không thể tải trang cá nhân.");
                    }
                    List<PostItem> filtered = new ArrayList<>();
                    for (PostItem p : task.getResult()) {
                        if (p != null && sellerUid.equals(p.getSellerUid()) && p.isApprovedForPublicFeed()) {
                            filtered.add(p);
                        }
                    }
                    return filtered;
                });
    }

    public Task<MarketplaceListingRepository.ListingPage> loadPublicWallListingsPage(
            @NonNull String sellerUid,
            @Nullable DocumentSnapshot startAfter,
            int pageSize) {
        return loadPublicWallListingsPage(sellerUid, startAfter, pageSize, false);
    }

    public Task<MarketplaceListingRepository.ListingPage> loadPublicWallListingsPage(
            @NonNull String sellerUid,
            @Nullable DocumentSnapshot startAfter,
            int pageSize,
            boolean forceRefresh) {
        return new MarketplaceListingRepository(firestore)
                .loadListingsBySellerPage(sellerUid, startAfter, pageSize, forceRefresh)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) {
                        Exception e = task.getException();
                        throw e != null ? e : new Exception("Không thể tải trang cá nhân.");
                    }
                    MarketplaceListingRepository.ListingPage raw = task.getResult();
                    List<PostItem> filtered = new ArrayList<>();
                    for (PostItem p : raw.posts) {
                        if (p != null && p.isApprovedForPublicFeed()) {
                            filtered.add(p);
                        }
                    }
                    return new MarketplaceListingRepository.ListingPage(filtered, raw.lastCursor, raw.hasMore);
                });
    }

    public Task<List<PostItem>> loadGroupListings(@NonNull String groupId, boolean forceRefresh) {
        return new MarketplaceListingRepository(firestore).loadActiveListings(forceRefresh)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) {
                        Exception e = task.getException();
                        throw e != null ? e : new Exception("Không thể tải bài viết trong nhóm.");
                    }
                    List<PostItem> filtered = new ArrayList<>();
                    for (PostItem p : task.getResult()) {
                        if (p != null && groupId.equals(p.getGroupId()) && p.isApprovedForPublicFeed()) {
                            filtered.add(p);
                        }
                    }
                    return filtered;
                });
    }

    public Task<MarketplaceListingRepository.ListingPage> loadGroupListingsPage(
            @NonNull String groupId,
            @Nullable DocumentSnapshot startAfter,
            int pageSize) {
        return loadGroupListingsPage(groupId, startAfter, pageSize, false);
    }

    public Task<MarketplaceListingRepository.ListingPage> loadGroupListingsPage(
            @NonNull String groupId,
            @Nullable DocumentSnapshot startAfter,
            int pageSize,
            boolean forceRefresh) {
        return new MarketplaceListingRepository(firestore)
                .loadListingsByGroupPage(groupId, startAfter, pageSize, forceRefresh)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) {
                        Exception e = task.getException();
                        throw e != null ? e : new Exception("Không thể tải bài viết trong nhóm.");
                    }
                    MarketplaceListingRepository.ListingPage raw = task.getResult();
                    List<PostItem> filtered = new ArrayList<>();
                    for (PostItem p : raw.posts) {
                        if (p != null && p.isApprovedForPublicFeed()) {
                            filtered.add(p);
                        }
                    }
                    return new MarketplaceListingRepository.ListingPage(filtered, raw.lastCursor, raw.hasMore);
                });
    }

    public Task<List<PostItem>> loadPendingGroupListings(@NonNull String groupId, boolean forceRefresh) {
        return new MarketplaceListingRepository(firestore).loadActiveListings(forceRefresh)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) {
                        Exception e = task.getException();
                        throw e != null ? e : new Exception("Không thể tải bài viết chờ duyệt.");
                    }
                    List<PostItem> pending = new ArrayList<>();
                    for (PostItem p : task.getResult()) {
                        if (p != null && groupId.equals(p.getGroupId()) && p.isGroupPendingApproval()) {
                            pending.add(p);
                        }
                    }
                    return pending;
                });
    }

    public Task<Void> moderateGroupPost(@NonNull String listingId, boolean approve) {
        Map<String, Object> patch = new HashMap<>();
        patch.put("groupApprovalStatus", approve
                ? PostItem.GROUP_APPROVAL_APPROVED : PostItem.GROUP_APPROVAL_REJECTED);
        patch.put("updatedAt", FieldValue.serverTimestamp());
        return firestore.collection(LISTINGS_COLLECTION).document(listingId)
                .update(patch)
                .continueWith(t -> {
                    if (!t.isSuccessful()) {
                        Exception e = t.getException();
                        throw e != null ? e : new Exception("Không thể cập nhật kiểm duyệt bài viết.");
                    }
                    MarketplaceListingRepository.invalidateActiveCacheForProject(projectId);
                    return null;
                });
    }

    private void cacheGroups(@Nullable String uid, @NonNull List<CommunityGroup> groups) {
        synchronized (GROUPS_CACHE_LOCK) {
            cachedGroupsProjectId = projectId;
            cachedGroupsUid = uid;
            cachedGroups = copyGroups(groups);
            cachedGroupsAt = System.currentTimeMillis();
        }
    }

    private static List<CommunityGroup> copyGroups(@NonNull List<CommunityGroup> src) {
        List<CommunityGroup> copy = new ArrayList<>(src.size());
        for (CommunityGroup g : src) {
            copy.add(new CommunityGroup(
                    g.getId(), g.getName(), g.getDescription(), g.getTopicTag(),
                    g.getLocationScope(), g.getCreatorUid(), g.getCreatorName(),
                    g.getMemberCount(), g.getStatus(),
                    g.isRequireMemberApproval(), g.isRequirePostApproval(),
                    g.isJoinedByMe(), g.isPendingJoinByMe()));
        }
        return copy;
    }

    @Nullable
    static CommunityGroup parseGroup(@Nullable DocumentSnapshot doc, boolean joined) {
        if (doc == null || !doc.exists()) return null;
        String name = safeTrim(doc.getString("name"), 100);
        if (name.isEmpty()) return null;
        String desc = safeTrim(doc.getString("description"), 600);
        String topic = safeTrim(doc.getString("topicTag"), 60);
        if (topic.isEmpty()) topic = "Cộng đồng";
        String loc = safeTrim(doc.getString("locationScope"), 80);
        if (loc.isEmpty()) loc = "Toàn quốc";
        String creatorUid = safeTrim(doc.getString("creatorUid"), 128);
        String creatorName = safeTrim(doc.getString("creatorName"), 80);
        Long members = doc.getLong("memberCount");
        int count = members != null ? Math.max(1, members.intValue()) : 1;
        String status = safeTrim(doc.getString("status"), 32);
        if (status.isEmpty()) status = CommunityGroup.STATUS_ACTIVE;
        boolean reqMembers = Boolean.TRUE.equals(doc.getBoolean("requireMemberApproval"));
        boolean reqPosts = Boolean.TRUE.equals(doc.getBoolean("requirePostApproval"));

        return new CommunityGroup(doc.getId(), name, desc, topic, loc,
                creatorUid, creatorName, count, status, reqMembers, reqPosts, joined, false);
    }

    @Nullable
    static PostComment parseComment(@Nullable DocumentSnapshot doc) {
        if (doc == null || !doc.exists()) return null;
        String text = safeTrim(doc.getString("text"), 500);
        String authorUid = safeTrim(doc.getString("authorUid"), 128);
        if (text.isEmpty() || authorUid.isEmpty()) return null;
        String authorName = safeTrim(doc.getString("authorName"), 80);
        if (authorName.isEmpty()) authorName = "Thành viên Loopi";
        Timestamp ts = doc.getTimestamp("createdAt");
        long millis = ts != null ? ts.toDate().getTime() : System.currentTimeMillis();
        String rel = ts != null
                ? RelativeTimeText.format(millis, System.currentTimeMillis())
                : "Vừa xong";
        return new PostComment(doc.getId(), authorUid, authorName, text, rel, millis);
    }

    @Nullable
    private FirebaseUser currentUser() {
        try {
            return auth.getCurrentUser();
        } catch (IllegalStateException ignored) {
            return null;
        }
    }

    @Nullable
    private String currentUid() {
        FirebaseUser u = currentUser();
        return u == null ? null : u.getUid();
    }

    private static String safeTrim(@Nullable String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }
}
