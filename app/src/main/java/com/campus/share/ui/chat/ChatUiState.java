package com.campus.share.ui.chat;

import android.content.Context;
import android.content.SharedPreferences;

import com.campus.share.data.MockDataRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.model.ChatMessage;
import com.campus.share.model.ChatRoom;
import com.campus.share.model.PostItem;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Objects;

/** Presentation state for the conversations stored on this device. */
public final class ChatUiState {
    private ChatUiState() {}
    private static String cloudScope;
    private static List<ChatRoom> cloudRoomSummaries = Collections.emptyList();

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences("loopi_chat_ui", Context.MODE_PRIVATE);
    }

    public static int unreadCount(Context context, PostItem post) {
        int received = receivedCount(MockDataRepository.getChatMessages(
                post.getId(), post.getContactName(), post.getTitle()));
        int seen = preferences(context).getInt("seen_" + post.getId(), 0);
        return Math.max(0, received - seen);
    }

    public static int totalUnreadConversations(Context context) {
        Session session = currentSession();
        if (session != null) {
            if (!session.scope.equals(cloudScope)) { cloudScope = session.scope; cloudRoomSummaries = Collections.emptyList(); }
            int count = 0;
            for (ChatRoom room : cloudRoomSummaries) {
                if (!isCloudRoomHidden(context, room, session.uid, session.scope)
                        && unreadCloudCount(context, room, session.uid, session.scope) > 0) count++;
            }
            return count;
        }
        cloudScope = null;
        cloudRoomSummaries = Collections.emptyList();
        MockDataRepository.init(context);
        int unreadConversations = 0;
        for (PostItem post : MockDataRepository.getActiveConversationPosts()) {
            if (UgcModerationStore.isConversationHidden(context, post)) continue;
            if (unreadCount(context, post) > 0) {
                unreadConversations++;
            }
        }
        return unreadConversations;
    }

    public static void markRead(Context context, String postId, List<ChatMessage> messages) {
        preferences(context).edit().putInt("seen_" + postId, receivedCount(messages)).apply();
    }

    public static String draft(Context context, String postId) {
        return preferences(context).getString("draft_" + postId, "");
    }

    public static void saveDraft(Context context, String postId, String text) {
        SharedPreferences.Editor editor = preferences(context).edit();
        if (text.isEmpty()) editor.remove("draft_" + postId);
        else editor.putString("draft_" + postId, text);
        editor.apply();
    }

    public static void clearConversation(Context context, String postId) {
        preferences(context).edit().remove("seen_" + postId).remove("draft_" + postId).apply();
    }

    /** Deletes only the confirmed deleted identity, including when another account is now active. */
    public static synchronized void clearAccountState(Context context, String projectId, String uid) {
        if (projectId == null || projectId.isEmpty() || uid == null || uid.isEmpty()) return;
        String scope = projectId + ":" + uid;
        String suffix = "cloud:" + scope + ":";
        SharedPreferences prefs = preferences(context);
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith("draft_" + suffix) || key.startsWith("seen_at_" + suffix)
                    || key.startsWith("hidden_" + suffix)) editor.remove(key);
        }
        editor.commit();
        if (scope.equals(cloudScope)) {
            cloudScope = null;
            cloudRoomSummaries = Collections.emptyList();
        }
    }

    /** Cloud presentation state is scoped to the account and room, never just a listing. */
    public static String cloudKey(String ownerScope, String roomId) {
        return "cloud:" + ownerScope + ":" + roomId;
    }

    public static void rememberCloudRooms(String uid, List<ChatRoom> rooms) {
        Session session = currentSession();
        if (session == null || !Objects.equals(uid, session.uid)) {
            cloudScope = null;
            cloudRoomSummaries = Collections.emptyList();
            return;
        }
        cloudScope = session.scope;
        cloudRoomSummaries = new ArrayList<>(rooms);
    }

    private static Session currentSession() {
        try {
            FirebaseApp app = FirebaseApp.getInstance();
            FirebaseUser user = FirebaseAuth.getInstance(app).getCurrentUser();
            return user == null ? null : new Session(app.getOptions().getProjectId(), user.getUid());
        } catch (IllegalStateException unavailable) { return null; }
    }

    private static final class Session {
        final String uid;
        final String scope;
        Session(String project, String uid) { this.uid = uid; this.scope = project + ":" + uid; }
    }

    public static int unreadCloudCount(Context context, ChatRoom room, String uid, String ownerScope) {
        if (room.getLastMessage().isEmpty() || uid.equals(room.getLastSenderUid())) return 0;
        long seen = preferences(context).getLong("seen_at_" + cloudKey(ownerScope, room.getRoomId()), 0);
        return room.getLastMessageTime() > seen ? 1 : 0;
    }

    public static void markCloudRead(Context context, String ownerScope, String roomId, List<ChatMessage> messages) {
        if (messages.isEmpty()) return;
        long seen = messages.get(messages.size() - 1).getSentAt();
        preferences(context).edit().putLong("seen_at_" + cloudKey(ownerScope, roomId), seen).apply();
    }

    public static void hideCloudRoom(Context context, String ownerScope, String roomId, String reason) {
        preferences(context).edit().putString("hidden_" + cloudKey(ownerScope, roomId), reason).apply();
    }

    public static boolean isCloudRoomHidden(Context context, ChatRoom room, String uid, String ownerScope) {
        return preferences(context).contains("hidden_" + cloudKey(ownerScope, room.getRoomId()))
                || UgcModerationStore.isUserUidBlocked(context, room.otherParticipantUid(uid));
    }

    private static int receivedCount(List<ChatMessage> messages) {
        int count = 0;
        for (ChatMessage message : messages) {
            if (!message.isSentByMe()) count++;
        }
        return count;
    }
}
