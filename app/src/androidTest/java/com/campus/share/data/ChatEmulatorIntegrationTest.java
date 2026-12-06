package com.campus.share.data;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.campus.share.R;
import com.campus.share.model.ChatMessage;
import com.campus.share.model.ChatRoom;
import com.campus.share.model.PostItem;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MemoryCacheSettings;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.Source;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
public class ChatEmulatorIntegrationTest {
    private static final String PROJECT_ID = "demo-loopi-rules";
    private static final String HOST = "127.0.0.1";
    private static final int AUTH_PORT = 9099;
    private static final int FIRESTORE_PORT = 8080;

    private final List<Client> clients = new ArrayList<>();
    private Client buyer;
    private Client seller;
    private Client stranger;
    private String defaultUid;
    private boolean defaultRecorded;

    @Before
    public void connectOnlyToExplicitLocalEmulators() throws Exception {
        boolean enabled = "true".equalsIgnoreCase(
                InstrumentationRegistry.getArguments().getString("loopiLocalMarketplace"));
        String host = InstrumentationRegistry.getArguments().getString("loopiEmulatorHost");
        assumeTrue("Set loopiLocalMarketplace=true via npm run test:android:marketplace to run against local emulators.",
                enabled && HOST.equals(host));
        FirebaseUser defaultUser = FirebaseAuth.getInstance().getCurrentUser();
        defaultUid = defaultUser == null ? null : defaultUser.getUid();
        defaultRecorded = true;

        buyer = newClient("buyer");
        seller = newClient("seller");
        stranger = newClient("stranger");
    }

    @After
    public void cleanupClients() throws Exception {
        for (Client client : clients) {
            await(client.database.enableNetwork());
            for (String id : client.listingIds) await(client.listingRepository.deleteListing(id));
            if (client.auth.getCurrentUser() != null) await(client.auth.getCurrentUser().delete());
            await(client.database.terminate());
            client.app.delete();
        }
        clients.clear();
        if (defaultRecorded) {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            assertEquals(defaultUid, user == null ? null : user.getUid());
        }
    }

    private Client newClient(String tag) throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String unique = UUID.randomUUID().toString().replace("-", "");
        String name = "chat-test-" + tag + "-" + unique;
        FirebaseOptions options = new FirebaseOptions.Builder()
                .setApplicationId("com.campus.share.test." + tag)
                // Auth's emulator transport is cached by API key. Never reuse a deleted named app's transport.
                .setApiKey("AIzaSy" + unique + "0")
                .setProjectId(PROJECT_ID)
                .build();
        FirebaseApp app = FirebaseApp.initializeApp(context, options, name);
        FirebaseAuth auth = FirebaseAuth.getInstance(app);
        auth.useEmulator(HOST, AUTH_PORT);

        FirebaseFirestore database = FirebaseFirestore.getInstance(app);
        database.useEmulator(HOST, FIRESTORE_PORT);
        database.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                .build());

        String email = tag + "-" + UUID.randomUUID() + "@loopi.test";
        await(auth.createUserWithEmailAndPassword(email, "Test123456!"));

        Client client = new Client(app, auth, database);
        clients.add(client);
        return client;
    }

    @Test
    public void buyerAndSellerCanCreateRoomExchangeMessagesAndStrangerIsBlocked() throws Exception {
        // 1. Seller creates a cloud listing
        PostItem listing = new PostItem(
                "listing_" + UUID.randomUUID(),
                "Máy ảnh Fujifilm X-T30",
                "Máy chụp tốt, nguyên bản.",
                "15.000.000 đ",
                "",
                "Hà Nội",
                "Vừa xong",
                "Đang bán",
                0xFF2E7D32,
                R.drawable.ic_cat_secondhand,
                PostItem.PostType.DO_CU,
                "0912345678",
                "Người bán Tuấn",
                true
        );
        listing.markCloudBacked(seller.uid());
        String listingId = await(seller.listingRepository.createListing(listing, seller.uid()));
        listing = await(seller.listingRepository.loadOwnedListings(seller.uid())).get(0);

        // 2. Buyer gets or creates chat room
        ChatRoom room = await(buyer.chatRepository.getOrCreateRoom(listing, buyer.uid(), "Người mua Hoàng"));
        assertNotNull(room);
        assertEquals(listingId, room.getListingId());
        assertEquals(seller.uid(), room.getSellerUid());
        assertEquals(buyer.uid(), room.getBuyerUid());

        // 3. Buyer sends a message
        await(buyer.chatRepository.sendMessage(room.getRoomId(), "Chào bạn, máy ảnh còn không?",
                buyer.uid(), "Người mua Hoàng"));

        // 4. Seller sends a reply
        await(seller.chatRepository.sendMessage(room.getRoomId(), "Chào Hoàng, máy vẫn còn nhé!",
                seller.uid(), "Người bán Tuấn"));

        // 5. Test real-time message listener for buyer
        CountDownLatch messagesLatch = new CountDownLatch(1);
        AtomicReference<List<ChatMessage>> receivedMessages = new AtomicReference<>(Collections.emptyList());
        AtomicReference<Exception> listenerError = new AtomicReference<>();
        ListenerRegistration reg = buyer.chatRepository.listenMessages(room.getRoomId(), buyer.uid(),
                new ChatRepository.OnMessagesListener() {
                    @Override
                    public void onMessages(List<ChatMessage> messages) {
                        if (messages.size() >= 2) {
                            receivedMessages.set(messages);
                            messagesLatch.countDown();
                        }
                    }

                    @Override
                    public void onError(Exception error) {
                        listenerError.set(error);
                        messagesLatch.countDown();
                    }
                });

        try {
            assertTrue("Expected 2 messages to arrive via listener",
                    messagesLatch.await(10, TimeUnit.SECONDS));
            assertNull(listenerError.get());
            List<ChatMessage> msgs = receivedMessages.get();
            assertEquals(2, msgs.size());
            assertEquals("Chào bạn, máy ảnh còn không?", msgs.get(0).getMessage());
            assertTrue(msgs.get(0).isSentByMe());
            assertEquals("Chào Hoàng, máy vẫn còn nhé!", msgs.get(1).getMessage());
            assertFalse(msgs.get(1).isSentByMe());
        } finally {
            if (reg != null) reg.remove();
        }

        // 6. Stranger cannot send message to this room
        try {
            await(stranger.chatRepository.sendMessage(room.getRoomId(), "Tin tặc gửi tin",
                    stranger.uid(), "Kẻ lạ"));
            fail("Stranger write must be blocked by Firestore Rules");
        } catch (ExecutionException error) {
            assertTrue(error.getCause() instanceof FirebaseFirestoreException);
            assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED,
                    ((FirebaseFirestoreException) error.getCause()).getCode());
        }

        // Cleanup listing
        await(seller.listingRepository.deleteListing(listingId));
    }

    @Test
    public void concurrentCreationAndReopeningNeverResetMessagesOrSnapshotMetadata() throws Exception {
        PostItem listing = publishedListing();
        List<ChatRoom> created = await(Tasks.whenAllSuccess(
                buyer.chatRepository.getOrCreateRoom(listing, buyer.uid(), "Buyer snapshot"),
                buyer.chatRepository.getOrCreateRoom(listing, buyer.uid(), "Other racing name")));
        assertEquals(2, created.size());
        assertEquals(created.get(0).getRoomId(), created.get(1).getRoomId());
        ChatRoom room = created.get(0);
        await(buyer.chatRepository.sendMessage(room.getRoomId(), "Keep this message", buyer.uid(), "Forged new name"));
        DocumentSnapshot before = await(buyer.database.collection("chatRooms").document(room.getRoomId()).get(Source.SERVER));
        assertFalse(before.getString("lastMessageId").isEmpty());
        DocumentSnapshot message = await(buyer.database.collection("chatRooms").document(room.getRoomId())
                .collection("messages").document(before.getString("lastMessageId")).get(Source.SERVER));
        assertEquals(before.getString("buyerName"), message.getString("senderName"));
        assertEquals(before.get("updatedAt"), message.get("sentAt"));
        PostItem stale = new PostItem(listing.getId(), "A stale client must not replace the frozen room title", "",
                listing.getPrice(), "", "Loopi QA", "", "", 0xFF2E7D32, R.drawable.ic_cat_secondhand,
                PostItem.PostType.DO_CU, "", "Stale seller name", false);
        stale.markCloudBacked(seller.uid());
        ChatRoom reopened = await(buyer.chatRepository.getOrCreateRoom(stale, buyer.uid(), "Yet another name"));
        assertEquals(room.getRoomId(), reopened.getRoomId());
        DocumentSnapshot after = await(buyer.database.collection("chatRooms").document(room.getRoomId()).get(Source.SERVER));
        assertEquals(before.getData(), after.getData());
        ChatRoom sellerRoom = await(seller.chatRepository.loadRoom(room.getRoomId(), seller.uid()));
        assertEquals(buyer.uid(), sellerRoom.otherParticipantUid(seller.uid()));
        assertEquals("Keep this message", sellerRoom.getLastMessage());

        // Mimic only the privileged server's redaction against this explicitly local QA room.
        await(seller.chatRepository.sendMessage(room.getRoomId(), "Counterpart history retained", seller.uid(), "Seller"));
        CountDownLatch redacted = new CountDownLatch(1);
        AtomicReference<ChatRoom> observedRoom = new AtomicReference<>();
        AtomicReference<Exception> redactionError = new AtomicReference<>();
        ListenerRegistration roomListener = seller.chatRepository.listenRoom(room.getRoomId(), seller.uid(),
                new ChatRepository.OnRoomListener() {
                    @Override public void onRoom(ChatRoom updated) {
                        if (updated.isBuyerDeleted()) { observedRoom.set(updated); redacted.countDown(); }
                    }
                    @Override public void onError(Exception error) { redactionError.set(error); redacted.countDown(); }
                });
        ListenerRegistration inboxListener = null;
        try {
            redactBuyerOnlyOnLocalEmulator(room.getRoomId(), before.getString("lastMessageId"), seller.uid());
            assertTrue("Visible room listener must receive the read-only redaction", redacted.await(10, TimeUnit.SECONDS));
            assertNull(redactionError.get());
            assertNotNull(observedRoom.get());
            ChatRoom history = await(seller.chatRepository.loadRoom(room.getRoomId(), seller.uid()));
            assertTrue(history.canReadHistory(seller.uid()));
            assertFalse(history.canSendMessages(seller.uid()));
            assertEquals(buyer.uid(), history.getBuyerUid());
            assertEquals(ChatRoom.DELETED_ACCOUNT_NAME, history.otherParticipantName(seller.uid()));
            CountDownLatch inbox = new CountDownLatch(1);
            inboxListener = seller.chatRepository.listenRooms(seller.uid(), new ChatRepository.OnRoomsListener() {
                @Override public void onRooms(List<ChatRoom> rooms) {
                    for (ChatRoom item : rooms) if (item.getRoomId().equals(room.getRoomId()) && item.isBuyerDeleted()) inbox.countDown();
                }
                @Override public void onError(Exception error) { redactionError.set(error); inbox.countDown(); }
            });
            assertTrue("Remaining participant's inbox must retain the redacted room", inbox.await(10, TimeUnit.SECONDS));
            assertNull(redactionError.get());
            com.google.firebase.firestore.QuerySnapshot remaining = await(seller.database.collection("chatRooms")
                    .document(room.getRoomId()).collection("messages").get(Source.SERVER));
            assertEquals(1, remaining.size());
            assertEquals("Counterpart history retained", remaining.getDocuments().get(0).getString("text"));
            try {
                await(seller.chatRepository.sendMessage(room.getRoomId(), "Cannot send after deletion", seller.uid(), "Seller"));
                fail("A readable redacted room must not be sendable");
            } catch (ExecutionException denied) {
                assertTrue(denied.getCause() instanceof ChatRepository.ReadOnlyRoomException);
            }
            try {
                await(buyer.chatRepository.loadRoom(room.getRoomId(), buyer.uid()));
                fail("Removed participant must lose room read access");
            } catch (ExecutionException denied) {
                assertTrue(denied.getCause() instanceof FirebaseFirestoreException);
                assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED,
                        ((FirebaseFirestoreException) denied.getCause()).getCode());
            }
        } finally {
            if (roomListener != null) roomListener.remove();
            if (inboxListener != null) inboxListener.remove();
        }
    }

    @Test
    public void forgedSessionAndOfflineReopenCannotOverwriteAnExistingConversation() throws Exception {
        PostItem listing = publishedListing();
        ChatRoom room = await(buyer.chatRepository.getOrCreateRoom(listing, buyer.uid(), "Buyer"));
        await(seller.chatRepository.sendMessage(room.getRoomId(), "Saved on the server", seller.uid(), "Ignored name"));
        DocumentSnapshot before = await(buyer.database.collection("chatRooms").document(room.getRoomId()).get(Source.SERVER));
        try {
            await(stranger.chatRepository.getOrCreateRoom(listing, buyer.uid(), "Impersonated buyer"));
            fail("An explicit UID must never impersonate a different signed-in account");
        } catch (ExecutionException denied) { assertTrue(denied.getCause() instanceof SecurityException); }
        try {
            await(buyer.chatRepository.sendMessage(room.getRoomId(), "Forged sender", seller.uid(), "Seller"));
            fail("An explicit sender UID must match the current authentication session");
        } catch (ExecutionException denied) { assertTrue(denied.getCause() instanceof SecurityException); }
        await(buyer.database.disableNetwork());
        try {
            await(buyer.chatRepository.getOrCreateRoom(listing, buyer.uid(), "Offline replacement"));
            fail("A failed server read must propagate instead of creating or overwriting a room");
        } catch (ExecutionException unavailable) {
            assertTrue(unavailable.getCause() instanceof FirebaseFirestoreException);
            assertEquals(FirebaseFirestoreException.Code.UNAVAILABLE,
                    ((FirebaseFirestoreException) unavailable.getCause()).getCode());
        } finally { await(buyer.database.enableNetwork()); }
        await(buyer.database.waitForPendingWrites());
        DocumentSnapshot after = await(buyer.database.collection("chatRooms").document(room.getRoomId()).get(Source.SERVER));
        assertEquals(before.getData(), after.getData());
        assertEquals(1, await(buyer.database.collection("chatRooms").document(room.getRoomId()).collection("messages").get(Source.SERVER)).size());
    }

    private PostItem publishedListing() throws Exception {
        PostItem listing = new PostItem("qa-chat-" + UUID.randomUUID(), "Chat test listing", "Isolated local test.",
                "100000", "", "Loopi QA", "", "", 0xFF2E7D32, R.drawable.ic_cat_secondhand,
                PostItem.PostType.DO_CU, "", "Seller snapshot", true);
        listing.markCloudBacked(seller.uid());
        seller.listingIds.add(listing.getId());
        await(seller.listingRepository.createListing(listing, seller.uid()));
        return await(seller.listingRepository.loadByIds(Collections.singletonList(listing.getId()))).get(0);
    }

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 35, TimeUnit.SECONDS);
    }

    private static void redactBuyerOnlyOnLocalEmulator(String roomId, String authoredMessageId, String remainingUid) throws Exception {
        assertTrue("Privileged test fixtures may only target the fixed loopback demo emulator",
                "127.0.0.1".equals(HOST) && "demo-loopi-rules".equals(PROJECT_ID));
        String roomPath = "chatRooms/" + android.net.Uri.encode(roomId);
        emulatorAdmin("DELETE", roomPath + "/messages/" + android.net.Uri.encode(authoredMessageId), null);
        com.google.gson.JsonObject fields = new com.google.gson.JsonObject();
        com.google.gson.JsonObject flag = new com.google.gson.JsonObject(); flag.addProperty("booleanValue", true);
        fields.add("buyerDeleted", flag);
        fields.add("buyerName", restString(ChatRoom.DELETED_ACCOUNT_NAME));
        com.google.gson.JsonArray values = new com.google.gson.JsonArray(); values.add(restString(remainingUid));
        com.google.gson.JsonObject array = new com.google.gson.JsonObject(); array.add("values", values);
        com.google.gson.JsonObject participants = new com.google.gson.JsonObject(); participants.add("arrayValue", array);
        fields.add("participants", participants);
        fields.add("lastMessage", restString("")); fields.add("lastMessageId", restString("")); fields.add("lastSenderUid", restString(""));
        com.google.gson.JsonObject body = new com.google.gson.JsonObject(); body.add("fields", fields);
        StringBuilder path = new StringBuilder(roomPath);
        for (String field : fields.keySet()) path.append(path.indexOf("?") < 0 ? "?" : "&")
                .append("updateMask.fieldPaths=").append(field);
        emulatorAdmin("PATCH", path.toString(), body.toString());
    }

    private static com.google.gson.JsonObject restString(String text) {
        com.google.gson.JsonObject field = new com.google.gson.JsonObject(); field.addProperty("stringValue", text); return field;
    }

    private static void emulatorAdmin(String method, String relative, String json) throws Exception {
        java.net.URL url = new java.net.URL("http://127.0.0.1:8080/v1/projects/demo-loopi-rules/databases/(default)/documents/" + relative);
        java.net.HttpURLConnection connection = (java.net.HttpURLConnection) url.openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(5_000); connection.setReadTimeout(5_000);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Authorization", "Bearer owner");
            if (json != null) {
                connection.setRequestProperty("Content-Type", "application/json"); connection.setDoOutput(true);
                byte[] bytes = json.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                try (java.io.OutputStream output = connection.getOutputStream()) { output.write(bytes); }
            }
            assertTrue("Local redaction fixture request failed", connection.getResponseCode() >= 200 && connection.getResponseCode() < 300);
        } finally { connection.disconnect(); }
    }

    private static final class Client {
        final FirebaseApp app;
        final FirebaseAuth auth;
        final FirebaseFirestore database;
        final MarketplaceListingRepository listingRepository;
        final ChatRepository chatRepository;
        final List<String> listingIds = new ArrayList<>();

        Client(FirebaseApp app, FirebaseAuth auth, FirebaseFirestore database) {
            this.app = app;
            this.auth = auth;
            this.database = database;
            this.listingRepository = new MarketplaceListingRepository(database);
            this.chatRepository = new ChatRepository(database, auth);
        }

        String uid() {
            return auth.getCurrentUser() != null ? auth.getCurrentUser().getUid() : "";
        }
    }
}
