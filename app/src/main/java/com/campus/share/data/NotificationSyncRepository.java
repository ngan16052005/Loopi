package com.campus.share.data;

import android.content.Context;

import androidx.annotation.NonNull;

import com.campus.share.model.ChatRoom;
import com.campus.share.model.CommunityGroup;
import com.campus.share.model.GroupMember;
import com.campus.share.model.NotificationEntry;
import com.campus.share.model.PostItem;
import com.campus.share.ui.chat.ChatUiState;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Source;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Synthesizes real-time user notifications from live Firestore signals
 * (incoming unread chats, engagement on owned posts, and group admin moderation queues).
 */
public final class NotificationSyncRepository {

    public Task<Boolean> syncForCurrentUser(@NonNull Context context) {
        Context appCtx = context.getApplicationContext();
        FirebaseApp app;
        FirebaseUser user;
        try {
            app = FirebaseApp.getInstance();
            user = FirebaseAuth.getInstance(app).getCurrentUser();
        } catch (IllegalStateException unavailable) {
            return Tasks.forResult(false);
        }
        if (user == null) {
            return Tasks.forResult(false);
        }
        final String uid = user.getUid();
        final String ownerScope = app.getOptions().getProjectId() + ":" + uid;
        FirebaseFirestore firestore = FirebaseFirestore.getInstance(app);

        Task<Boolean> chatsTask = syncUnreadChats(appCtx, firestore, uid, ownerScope);
        Task<Boolean> listingsTask = syncOwnedListings(appCtx, firestore, uid);
        Task<Boolean> groupsTask = syncOwnedGroups(appCtx, firestore, uid);

        return Tasks.whenAllComplete(Arrays.asList(chatsTask, listingsTask, groupsTask))
                .continueWith(done -> {
                    boolean changed = false;
                    if (chatsTask.isSuccessful() && Boolean.TRUE.equals(chatsTask.getResult())) changed = true;
                    if (listingsTask.isSuccessful() && Boolean.TRUE.equals(listingsTask.getResult())) changed = true;
                    if (groupsTask.isSuccessful() && Boolean.TRUE.equals(groupsTask.getResult())) changed = true;
                    return changed;
                });
    }

    private Task<Boolean> syncUnreadChats(Context context,
                                          FirebaseFirestore firestore,
                                          String uid,
                                          String ownerScope) {
        return firestore.collection("chatRooms")
                .whereArrayContains("participants", uid)
                .get(Source.SERVER)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) return false;
                    boolean changed = false;
                    for (DocumentSnapshot doc : task.getResult().getDocuments()) {
                        ChatRoom room = ChatRoom.fromDocument(doc);
                        if (room == null) continue;
                        String stableId = "chat_" + uid + "_" + room.getRoomId();
                        if (ChatUiState.isCloudRoomHidden(context, room, uid, ownerScope)) continue;
                        int unread = ChatUiState.unreadCloudCount(context, room, uid, ownerScope);
                        if (unread <= 0) {
                            NotificationCenterStore.markRead(context, stableId);
                            continue;
                        }
                        String senderName = uid.equals(room.getBuyerUid())
                                ? room.getSellerName() : room.getBuyerName();
                        String listingTitle = room.getListingTitle();
                        String fp = "msg:" + room.getLastMessageId() + ":" + room.getLastMessageTime();
                        String title = "Tin nhắn mới từ " + (senderName.isEmpty() ? "thành viên" : senderName);
                        String body = (listingTitle.isEmpty() ? "" : "[" + listingTitle + "] ")
                                + room.getLastMessage();
                        if (NotificationCenterStore.upsertSynced(
                                context, uid, stableId, fp,
                                NotificationEntry.TYPE_CHAT,
                                room.getRoomId(),
                                listingTitle,
                                title, body, room.getLastMessageTime())) {
                            changed = true;
                        }
                    }
                    return changed;
                });
    }

    private Task<Boolean> syncOwnedListings(Context context,
                                            FirebaseFirestore firestore,
                                            String uid) {
        return new MarketplaceListingRepository(firestore)
                .loadOwnedListings(uid)
                .continueWith(task -> {
                    if (!task.isSuccessful() || task.getResult() == null) return false;
                    boolean changed = false;
                    long now = System.currentTimeMillis();
                    for (PostItem post : task.getResult()) {
                        if (post == null) continue;
                        String id = post.getId();
                        if (post.getCommentCount() > 0) {
                            String cmtId = "cmt_" + uid + "_" + id;
                            String cmtFp = "cmt:" + post.getCommentCount();
                            if (NotificationCenterStore.upsertSynced(
                                    context, uid, cmtId, cmtFp,
                                    NotificationEntry.TYPE_POST, id, post.getTitle(),
                                    "Bình luận mới trên bài đăng",
                                    "\"" + post.getTitle() + "\" hiện có " + post.getCommentCount() + " bình luận công khai.",
                                    now)) {
                                changed = true;
                            }
                        }
                        if (post.getLikeCount() > 0) {
                            String likeId = "like_" + uid + "_" + id;
                            String likeFp = "like:" + post.getLikeCount();
                            if (NotificationCenterStore.upsertSynced(
                                    context, uid, likeId, likeFp,
                                    NotificationEntry.TYPE_POST, id, post.getTitle(),
                                    "Có người thích bài viết của bạn",
                                    "\"" + post.getTitle() + "\" đã nhận " + post.getLikeCount() + " lượt thích.",
                                    now)) {
                                changed = true;
                            }
                        }
                        if (post.hasGroup()) {
                            String pendKey = uid + ":grp_pend:" + id;
                            if (post.isGroupPendingApproval()) {
                                NotificationCenterStore.markSyncFlag(context, pendKey);
                            } else if (post.isGroupRejectedFromGroup()) {
                                NotificationCenterStore.consumeSyncFlag(context, pendKey);
                                String rejId = "grprej_" + uid + "_" + id;
                                if (NotificationCenterStore.upsertSynced(
                                        context, uid, rejId, "rej:" + post.getGroupId(),
                                        NotificationEntry.TYPE_POST, id, post.getTitle(),
                                        "Bài viết bị gỡ khỏi nhóm",
                                        "\"" + post.getTitle() + "\" chưa được hiển thị trong nhóm " + post.getGroupName() + ".",
                                        now)) {
                                    changed = true;
                                }
                            } else if (NotificationCenterStore.consumeSyncFlag(context, pendKey)) {
                                String appId = "grpapp_" + uid + "_" + id;
                                if (NotificationCenterStore.upsertSynced(
                                        context, uid, appId, "app:" + post.getGroupId(),
                                        NotificationEntry.TYPE_POST, id, post.getTitle(),
                                        "Bài viết đã được Admin duyệt!",
                                        "\"" + post.getTitle() + "\" đã hiển thị công khai trong nhóm " + post.getGroupName() + ".",
                                        now)) {
                                    changed = true;
                                }
                            }
                        }
                    }
                    return changed;
                });
    }

    private Task<Boolean> syncOwnedGroups(Context context,
                                          FirebaseFirestore firestore,
                                          String uid) {
        SocialCommunityRepository socialRepo = new SocialCommunityRepository(firestore);
        return socialRepo.loadActiveGroups(false).continueWithTask(groupsTask -> {
            if (!groupsTask.isSuccessful() || groupsTask.getResult() == null) {
                return Tasks.forResult(false);
            }
            List<Task<Boolean>> adminChecks = new ArrayList<>();
            for (CommunityGroup group : groupsTask.getResult()) {
                if (!group.isOwnedBy(uid)) continue;
                if (group.isRequireMemberApproval()) {
                    adminChecks.add(socialRepo.loadGroupMembers(group.getId()).continueWith(t -> {
                        if (!t.isSuccessful() || t.getResult() == null) return false;
                        int pending = 0;
                        for (GroupMember m : t.getResult()) {
                            if (m.isPending()) pending++;
                        }
                        if (pending <= 0) return false;
                        return NotificationCenterStore.upsertSynced(
                                context, uid,
                                "admmem_" + uid + "_" + group.getId(),
                                "mem:" + pending,
                                NotificationEntry.TYPE_GROUP_MOD,
                                group.getId(), group.getName(),
                                "Yêu cầu tham gia " + group.getName(),
                                "Có " + pending + " thành viên đang chờ Quản trị viên duyệt.",
                                System.currentTimeMillis());
                    }));
                }
                if (group.isRequirePostApproval()) {
                    adminChecks.add(socialRepo.loadPendingGroupListings(group.getId(), false).continueWith(t -> {
                        if (!t.isSuccessful() || t.getResult() == null) return false;
                        int pending = t.getResult().size();
                        if (pending <= 0) return false;
                        return NotificationCenterStore.upsertSynced(
                                context, uid,
                                "admpost_" + uid + "_" + group.getId(),
                                "postq:" + pending,
                                NotificationEntry.TYPE_GROUP_MOD,
                                group.getId(), group.getName(),
                                "Bài chờ duyệt trong " + group.getName(),
                                "Có " + pending + " bài viết mới đang chờ bạn kiểm duyệt.",
                                System.currentTimeMillis());
                    }));
                }
            }
            if (adminChecks.isEmpty()) return Tasks.forResult(false);
            return Tasks.whenAllComplete(adminChecks).continueWith(done -> {
                boolean anyChanged = false;
                for (Task<Boolean> c : adminChecks) {
                    if (c.isSuccessful() && Boolean.TRUE.equals(c.getResult())) anyChanged = true;
                }
                return anyChanged;
            });
        });
    }
}
