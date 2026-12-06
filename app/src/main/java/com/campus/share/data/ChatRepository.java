package com.campus.share.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.campus.share.model.ChatMessage;
import com.campus.share.model.ChatRoom;
import com.campus.share.model.ListingPhotoRef;
import com.campus.share.model.PostItem;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.Source;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Repository managing real-time chat interactions backed by Firestore.
 */
public class ChatRepository {
    private static final String COLLECTION_CHAT_ROOMS = "chatRooms";
    private static final String SUBCOLLECTION_MESSAGES = "messages";
    private static final int MAX_MESSAGE_LENGTH = 1000;

    public interface OnMessagesListener {
        void onMessages(@NonNull List<ChatMessage> messages);
        void onError(@NonNull Exception error);
    }

    public interface OnRoomsListener {
        void onRooms(@NonNull List<ChatRoom> rooms);
        void onError(@NonNull Exception error);
    }

    public interface OnRoomListener {
        void onRoom(@NonNull ChatRoom room);
        void onError(@NonNull Exception error);
    }

    public static final class ReadOnlyRoomException extends SecurityException {
        private ReadOnlyRoomException() { super(ChatRoom.READ_ONLY_NOTICE); }
    }

    private final FirebaseFirestore firestore;
    private final FirebaseAuth auth;

    public ChatRepository() {
        this(null, null);
    }

    public ChatRepository(@Nullable FirebaseFirestore firestore, @Nullable FirebaseAuth auth) {
        if (firestore != null) {
            this.firestore = firestore;
        } else {
            FirebaseApp app = FirebaseApp.getInstance();
            this.firestore = FirebaseFirestore.getInstance(app);
        }
        this.auth = auth != null ? auth : FirebaseAuth.getInstance(this.firestore.getApp());
        if (!this.firestore.getApp().getName().equals(this.auth.getApp().getName())) {
            throw new IllegalArgumentException("Chat and authentication must use the same Firebase app.");
        }
    }

    @Nullable
    public String currentUid() {
        FirebaseUser user = auth.getCurrentUser();
        return user == null ? null : user.getUid();
    }

    @NonNull
    public CollectionReference chatRooms() {
        return firestore.collection(COLLECTION_CHAT_ROOMS);
    }

    /**
     * Resolves an existing chat room or initializes a new room if one does not exist yet.
     */
    @NonNull
    public Task<ChatRoom> getOrCreateRoom(@NonNull PostItem post,
                                          @NonNull String currentUid,
                                          @Nullable String currentUserName) {
        try { requireSession(currentUid); }
        catch (Exception error) { return Tasks.forException(error); }
        if (!post.isCloudBacked() || !validId(post.getId()) || post.getSellerUid() == null || post.getSellerUid().trim().isEmpty()) {
            return Tasks.forException(new IllegalArgumentException("Bài đăng chưa được liên kết đám mây."));
        }
        if (currentUid.equals(post.getSellerUid())) {
            return Tasks.forException(new IllegalArgumentException("Bạn không thể tự nhắn tin cho chính mình."));
        }

        String roomId = ChatRoom.buildRoomId(post.getId(), currentUid);
        DocumentReference roomRef = chatRooms().document(roomId);

        // Fail offline or on a denied read; neither case means the room is absent.
        return roomRef.get(Source.SERVER).continueWithTask(task -> {
            requireSession(currentUid);
            if (!task.isSuccessful()) throw taskError(task.getException());
            if (task.getResult().exists()) {
                return Tasks.forResult(requireRoom(task.getResult(), currentUid, post));
            }
            return firestore.runTransaction(transaction -> {
                requireSession(currentUid);
                DocumentSnapshot existing = transaction.get(roomRef);
                if (existing.exists()) return requireRoom(existing, currentUid, post);
                DocumentSnapshot listing = transaction.get(firestore.collection("listings").document(post.getId()));
                String sellerUid = listing.exists() ? listing.getString("sellerUid") : null;
                if (!listing.exists() || !"ACTIVE".equals(listing.getString("status"))
                        || sellerUid == null || sellerUid.equals(currentUid)) {
                    throw new IllegalStateException("Tin đăng không còn sẵn sàng để bắt đầu trò chuyện.");
                }
                Map<String, Object> data = new HashMap<>();
                data.put("buyerUid", currentUid);
                data.put("buyerName", displayName(currentUserName, "Người dùng"));
                data.put("sellerUid", sellerUid);
                data.put("sellerName", displayName(listing.getString("sellerName"), "Người bán"));
                data.put("participants", Arrays.asList(currentUid, sellerUid));
                data.put("listingId", post.getId());
                data.put("listingTitle", listing.getString("title"));
                data.put("listingPrice", listing.getString("priceText") == null ? "" : listing.getString("priceText"));
                data.put("listingPhotoUrl", publicPhotoUrl(listing, sellerUid));
                data.put("postType", listing.getString("postType") == null
                        ? PostItem.PostType.DO_CU.name() : listing.getString("postType"));
                data.put("lastMessage", "");
                data.put("lastMessageId", "");
                data.put("lastSenderUid", "");
                data.put("createdAt", FieldValue.serverTimestamp());
                data.put("updatedAt", FieldValue.serverTimestamp());
                transaction.set(roomRef, data);
                return (ChatRoom) null;
            }).continueWithTask(created -> {
                requireSession(currentUid);
                if (!created.isSuccessful()) throw taskError(created.getException());
                return created.getResult() != null ? Tasks.forResult(created.getResult())
                        : loadRoom(roomId, currentUid);
            });
        });
    }

    @NonNull
    public Task<ChatRoom> loadRoom(@NonNull String roomId, @NonNull String uid) {
        try { requireSession(uid); if (!validId(roomId)) throw new IllegalArgumentException("Invalid room ID."); }
        catch (Exception error) { return Tasks.forException(error); }
        return chatRooms().document(roomId).get(Source.SERVER).continueWith(task -> {
            requireSession(uid);
            if (!task.isSuccessful()) throw taskError(task.getException());
            return requireRoom(task.getResult(), uid, null);
        });
    }

    /**
     * Sends a text message into the room and updates the room's summary in an atomic batch.
     */
    @NonNull
    public Task<Void> sendMessage(@NonNull String roomId,
                                  @NonNull String text,
                                  @NonNull String currentUid,
                                  @Nullable String currentSenderName) {
        try { requireSession(currentUid); if (!validId(roomId)) throw new IllegalArgumentException("Invalid room ID."); }
        catch (Exception error) { return Tasks.forException(error); }
        String clean = text.trim();
        if (clean.isEmpty()) {
            return Tasks.forException(new IllegalArgumentException("Tin nhắn không được để trống."));
        }
        if (clean.length() > MAX_MESSAGE_LENGTH) {
            return Tasks.forException(new IllegalArgumentException("Tin nhắn vượt quá giới hạn 1000 ký tự."));
        }

        DocumentReference roomRef = chatRooms().document(roomId);
        DocumentReference messageRef = roomRef.collection(SUBCOLLECTION_MESSAGES).document();

        Map<String, Object> messageData = new HashMap<>();
        messageData.put("senderUid", currentUid);
        messageData.put("senderName", displayName(currentSenderName, "Người dùng"));
        messageData.put("text", clean);
        messageData.put("sentAt", FieldValue.serverTimestamp());

        Map<String, Object> roomUpdates = new HashMap<>();
        roomUpdates.put("lastMessage", clean);
        roomUpdates.put("lastMessageId", messageRef.getId());
        roomUpdates.put("lastSenderUid", currentUid);
        roomUpdates.put("updatedAt", FieldValue.serverTimestamp());

        // An online preflight and transaction fail offline instead of enqueueing a durable batch.
        // The message reference stays fixed across transaction retries.
        return loadRoom(roomId, currentUid).onSuccessTask(loaded -> {
            requireSendableRoom(loaded, currentUid);
            return firestore.runTransaction(transaction -> {
            requireSession(currentUid);
            ChatRoom room = requireRoom(transaction.get(roomRef), currentUid, null);
            requireSendableRoom(room, currentUid);
            DocumentSnapshot existingMessage = transaction.get(messageRef);
            if (existingMessage.exists()) {
                if (!currentUid.equals(existingMessage.getString("senderUid"))
                        || !clean.equals(existingMessage.getString("text"))) {
                    throw new SecurityException("Message identity does not belong to this send attempt.");
                }
                return null;
            }
            messageData.put("senderName", currentUid.equals(room.getBuyerUid()) ? room.getBuyerName() : room.getSellerName());
            transaction.set(messageRef, messageData);
            transaction.update(roomRef, roomUpdates);
            return null;
            });
        });
    }

    private void requireSession(String uid) {
        if (uid == null || uid.isEmpty() || !uid.equals(currentUid())) {
            throw new SecurityException("Phiên đăng nhập đã thay đổi. Vui lòng mở lại cuộc trò chuyện.");
        }
    }

    private ChatRoom requireRoom(DocumentSnapshot snapshot, String uid, @Nullable PostItem post) {
        ChatRoom room = ChatRoom.fromDocument(snapshot);
        if (room == null || !room.canReadHistory(uid)
                || !room.getRoomId().equals(ChatRoom.buildRoomId(room.getListingId(), room.getBuyerUid()))
                || (post != null && (!room.getListingId().equals(post.getId())
                || !room.getBuyerUid().equals(uid) || !room.getSellerUid().equals(post.getSellerUid())))) {
            throw new SecurityException("Cuộc trò chuyện không còn khả dụng cho tài khoản này.");
        }
        return room;
    }

    private static void requireSendableRoom(ChatRoom room, String uid) {
        if (!room.canSendMessages(uid)) throw new ReadOnlyRoomException();
    }

    /** Keeps a visible conversation's composer in sync with server-side account redaction. */
    @Nullable
    public ListenerRegistration listenRoom(@NonNull String roomId, @NonNull String uid,
                                           @NonNull OnRoomListener listener) {
        try { requireSession(uid); if (!validId(roomId)) throw new IllegalArgumentException("Invalid room ID."); }
        catch (Exception error) { listener.onError(error); return null; }
        return chatRooms().document(roomId).addSnapshotListener((snapshot, error) -> {
            try {
                requireSession(uid);
                if (error != null) throw error;
                if (snapshot == null) throw new SecurityException("Cuộc trò chuyện không còn khả dụng.");
                listener.onRoom(requireRoom(snapshot, uid, null));
            } catch (Exception unavailable) { listener.onError(unavailable); }
        });
    }

    private String publicPhotoUrl(DocumentSnapshot listing, String sellerUid) {
        String url = "";
        Object photos = listing.get("photos");
        if (photos instanceof List<?> && !((List<?>) photos).isEmpty()) {
            ListingPhotoRef ref = ListingPhotoRef.fromMap(((List<?>) photos).get(0));
            if (ref != null && ref.isValidFor(sellerUid, listing.getId(), firestore.getApp().getOptions().getProjectId())) {
                url = ListingPhotoRef.CLOUDINARY.equals(ref.getProvider()) ? ref.cloudinaryUrl() : "";
            }
        }
        return url.startsWith("https://") && url.length() <= 2048 ? url : "";
    }

    private static boolean validId(String id) { return id != null && !id.isEmpty() && id.length() <= 512 && !id.contains("/"); }
    private static Exception taskError(Exception error) { return error != null ? error : new IllegalStateException("Không thể kết nối cuộc trò chuyện."); }
    private static String displayName(String name, String fallback) {
        String clean = name == null ? "" : name.trim();
        return clean.isEmpty() ? fallback : clean.substring(0, Math.min(80, clean.length()));
    }

    public static String errorMessage(Exception error) {
        if (error instanceof SecurityException) return error.getMessage();
        return "Chưa kết nối được cuộc trò chuyện. Nội dung chưa gửi vẫn được giữ; vui lòng thử lại.";
    }

    /**
     * Listens for real-time messages within a chat room.
     */
    @Nullable
    public ListenerRegistration listenMessages(@NonNull String roomId,
                                               @Nullable String currentUid,
                                               @NonNull OnMessagesListener listener) {
        try { requireSession(currentUid); }
        catch (Exception error) { listener.onError(error); return null; }
        DocumentReference roomRef = chatRooms().document(roomId);
        return roomRef.collection(SUBCOLLECTION_MESSAGES)
                .orderBy("sentAt", Query.Direction.ASCENDING)
                .addSnapshotListener((querySnapshot, error) -> {
                    try { requireSession(currentUid); }
                    catch (Exception changed) { listener.onError(changed); return; }
                    if (error != null) {
                        listener.onError(error);
                        return;
                    }
                    if (querySnapshot == null) {
                        listener.onMessages(Collections.emptyList());
                        return;
                    }

                    List<DocumentSnapshot> docs = querySnapshot.getDocuments();
                    List<ChatMessage> list = new ArrayList<>(docs.size());
                    for (DocumentSnapshot doc : docs) {
                        ChatMessage item = ChatMessage.fromDocument(doc, currentUid);
                        if (item != null) {
                            list.add(item);
                        }
                    }
                    listener.onMessages(list);
                });
    }

    /**
     * Listens for all active chat rooms where the current user is a participant.
     */
    @Nullable
    public ListenerRegistration listenRooms(@NonNull String currentUid,
                                            @NonNull OnRoomsListener listener) {
        try { requireSession(currentUid); }
        catch (Exception error) { listener.onError(error); return null; }
        return chatRooms()
                .whereArrayContains("participants", currentUid)
                .addSnapshotListener((querySnapshot, error) -> {
                    try { requireSession(currentUid); }
                    catch (Exception changed) { listener.onError(changed); return; }
                    if (error != null) {
                        listener.onError(error);
                        return;
                    }
                    if (querySnapshot == null) {
                        listener.onRooms(Collections.emptyList());
                        return;
                    }

                    List<DocumentSnapshot> docs = querySnapshot.getDocuments();
                    List<ChatRoom> rooms = new ArrayList<>(docs.size());
                    for (DocumentSnapshot doc : docs) {
                        ChatRoom room = ChatRoom.fromDocument(doc);
                        if (room != null) {
                            rooms.add(room);
                        }
                    }
                    Collections.sort(rooms, (a, b) -> Long.compare(b.getLastMessageTime(), a.getLastMessageTime()));
                    listener.onRooms(rooms);
                });
    }
}
