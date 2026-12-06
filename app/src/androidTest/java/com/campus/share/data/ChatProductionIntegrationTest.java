package com.campus.share.data;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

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
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MemoryCacheSettings;
import com.google.firebase.firestore.Source;

import org.json.JSONObject;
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

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Real production chat uses disposable named sessions; privileged cleanup removes its private room. */
@RunWith(AndroidJUnit4.class)
public class ChatProductionIntegrationTest {
    private static final String PROJECT = "campusshare-bfa0b";
    private static final String TAG = "LoopiChatLive";
    private final List<Client> clients = new ArrayList<>();

    @Test public void isolatedAccountsExchangeRealMessagesAndRejectStrangers() throws Throwable {
        Bundle args = InstrumentationRegistry.getArguments();
        assumeTrue("Production chat checks require both explicit opt-ins",
                "true".equals(args.getString("loopiLiveProduction"))
                        && "true".equals(args.getString("loopiLiveChat")));
        assertFalse(args.containsKey("loopiLiveStaging"));
        assertFalse(args.containsKey("loopiLocalMarketplace"));
        for (String key : args.keySet()) assertFalse(key.toLowerCase(java.util.Locale.ROOT).contains("emulator"));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("com.campus.share", context.getPackageName());
        FirebaseOptions options = FirebaseOptions.fromResource(context);
        assertNotNull(options);
        assertEquals(PROJECT, options.getProjectId());
        FirebaseUser defaultUser = FirebaseAuth.getInstance().getCurrentUser();
        String runId = "qa-chat-android-" + UUID.randomUUID();
        Client buyer = null;
        Client seller = null;
        Client stranger = null;
        boolean listingCreated = false;
        Throwable failure = null;
        ListenerRegistration messagesRegistration = null;
        List<ListenerRegistration> roomRegistrations = new ArrayList<>();
        try {
            buyer = createClient(context, options, runId, "buyer");
            seller = createClient(context, options, runId, "seller");
            stranger = createClient(context, options, runId, "stranger");
            String roomId = ChatRoom.buildRoomId(runId, buyer.uid);
            // Only public fixture identifiers: root cleanup checks these exact participants before deletion.
            JSONObject manifest = new JSONObject().put("projectId", PROJECT).put("runId", runId)
                    .put("listingId", runId).put("roomId", roomId).put("buyerUid", buyer.uid)
                    .put("sellerUid", seller.uid).put("strangerUid", stranger.uid);
            Log.i(TAG, manifest.toString());
            PostItem listing = new PostItem(runId, "Loopi QA chat — không giao dịch", "Tin thử sẽ được dọn sau kiểm thử.",
                    "100000", "", "Loopi QA", "", "", 0xFF2E7D32, R.drawable.ic_cat_secondhand,
                    PostItem.PostType.DO_CU, "", "Loopi QA seller", true);
            listing.markCloudBacked(seller.uid);
            await(seller.listings.createListing(listing, seller.uid));
            listingCreated = true;
            listing = await(buyer.listings.loadByIds(Collections.singletonList(runId))).get(0);
            ChatRoom room = await(buyer.chat.getOrCreateRoom(listing, buyer.uid, "Loopi QA buyer"));
            assertEquals(roomId, room.getRoomId());
            await(buyer.chat.sendMessage(roomId, "QA buyer message", buyer.uid, "Ignored caller name"));
            ChatRoom sellerRoom = await(seller.chat.loadRoom(roomId, seller.uid));
            assertEquals(buyer.uid, sellerRoom.otherParticipantUid(seller.uid));
            await(seller.chat.sendMessage(roomId, "QA seller reply", seller.uid, "Ignored caller name"));
            DocumentSnapshot before = await(buyer.database.collection("chatRooms").document(roomId).get(Source.SERVER));
            assertEquals("QA seller reply", before.getString("lastMessage"));
            assertEquals(seller.uid, before.getString("lastSenderUid"));
            assertFalse(before.getString("lastMessageId").isEmpty());
            DocumentSnapshot sent = await(buyer.database.collection("chatRooms").document(roomId).collection("messages")
                    .document(before.getString("lastMessageId")).get(Source.SERVER));
            assertEquals(before.getString("sellerName"), sent.getString("senderName"));
            assertEquals(before.get("updatedAt"), sent.get("sentAt"));
            await(buyer.chat.getOrCreateRoom(listing, buyer.uid, "A reopening name must not reset the room"));
            assertEquals(before.getData(), await(buyer.database.collection("chatRooms").document(roomId).get(Source.SERVER)).getData());

            CountDownLatch received = new CountDownLatch(1);
            AtomicReference<List<ChatMessage>> messages = new AtomicReference<>();
            AtomicReference<Exception> listenerError = new AtomicReference<>();
            messagesRegistration = buyer.chat.listenMessages(roomId, buyer.uid, new ChatRepository.OnMessagesListener() {
                @Override public void onMessages(List<ChatMessage> result) {
                    if (result.size() == 2) { messages.set(result); received.countDown(); }
                }
                @Override public void onError(Exception error) { listenerError.set(error); received.countDown(); }
            });
            assertTrue("Real-time buyer listener must receive the two real messages", received.await(30, TimeUnit.SECONDS));
            assertNull(listenerError.get());
            assertNotNull(messages.get());
            assertEquals("QA buyer message", messages.get().get(0).getMessage());
            assertTrue(messages.get().get(0).isSentByMe());
            assertFalse(messages.get().get(1).isSentByMe());
            CountDownLatch buyerInbox = new CountDownLatch(1);
            CountDownLatch sellerInbox = new CountDownLatch(1);
            CountDownLatch strangerInbox = new CountDownLatch(1);
            AtomicReference<Exception> inboxError = new AtomicReference<>();
            roomRegistrations.add(listenForRoom(buyer, roomId, true, buyerInbox, inboxError));
            roomRegistrations.add(listenForRoom(seller, roomId, true, sellerInbox, inboxError));
            roomRegistrations.add(listenForRoom(stranger, roomId, false, strangerInbox, inboxError));
            assertTrue("Buyer's real inbox must include the room", buyerInbox.await(30, TimeUnit.SECONDS));
            assertTrue("Seller's real inbox must include the same room", sellerInbox.await(30, TimeUnit.SECONDS));
            assertTrue("The stranger's inbox must not contain the private room", strangerInbox.await(30, TimeUnit.SECONDS));
            assertNull(inboxError.get());
            assertTrue("Confirm an empty stranger query against the server, not only the local cache",
                    await(stranger.database.collection("chatRooms").whereArrayContains("participants", stranger.uid)
                            .get(Source.SERVER)).isEmpty());
            try {
                await(stranger.chat.sendMessage(roomId, "Outsider must fail", stranger.uid, "QA stranger"));
                fail("A stranger must not read or write this private room");
            } catch (ExecutionException denied) {
                assertTrue(denied.getCause() instanceof FirebaseFirestoreException);
                assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED,
                        ((FirebaseFirestoreException) denied.getCause()).getCode());
            }
            try {
                await(stranger.chat.loadRoom(roomId, buyer.uid));
                fail("A caller cannot supply somebody else's authentication UID");
            } catch (ExecutionException denied) { assertTrue(denied.getCause() instanceof SecurityException); }
        } catch (Throwable error) { failure = error; }
        finally {
            if (messagesRegistration != null) messagesRegistration.remove();
            for (ListenerRegistration registration : roomRegistrations) if (registration != null) registration.remove();
            boolean listingCleaned = !listingCreated;
            if (seller != null) {
                try { await(seller.listings.deleteListing(runId)); listingCleaned = true; }
                catch (Throwable error) { failure = append(failure, error); }
            }
            for (Client client : clients) {
                try {
                    FirebaseUser user = client.auth.getCurrentUser();
                    if (user != null) {
                        assertEquals(client.uid, user.getUid());
                        assertEquals(client.email, user.getEmail());
                        if (listingCleaned) await(user.delete());
                        else Log.e(TAG, "QA account retained for listing cleanup uid=" + client.uid + ", email=" + client.email);
                    }
                } catch (Throwable error) { failure = append(failure, error); }
                try { await(client.database.terminate()); client.app.delete(); }
                catch (Throwable error) { failure = append(failure, error); }
            }
            try { assertSame("The user's default Firebase session must remain unchanged", defaultUser, FirebaseAuth.getInstance().getCurrentUser()); }
            catch (Throwable error) { failure = append(failure, error); }
            Log.i(TAG, "QA teardown complete; room/messages require privileged cleanup for runId=" + runId);
        }
        if (failure != null) throw failure;
    }

    private static ListenerRegistration listenForRoom(Client client, String roomId, boolean expected,
                                                      CountDownLatch ready, AtomicReference<Exception> failure) {
        return client.chat.listenRooms(client.uid, new ChatRepository.OnRoomsListener() {
            @Override public void onRooms(List<ChatRoom> rooms) {
                boolean found = false;
                for (ChatRoom room : rooms) if (roomId.equals(room.getRoomId())) found = true;
                if (!expected && found) failure.compareAndSet(null, new SecurityException("A stranger saw the private QA room."));
                if (found == expected || (!expected && found)) ready.countDown();
            }
            @Override public void onError(Exception error) { failure.compareAndSet(null, error); ready.countDown(); }
        });
    }

    private Client createClient(Context context, FirebaseOptions options, String runId, String label) throws Exception {
        FirebaseApp app = FirebaseApp.initializeApp(context, options, runId + "-" + label);
        FirebaseAuth auth = FirebaseAuth.getInstance(app);
        FirebaseFirestore database = FirebaseFirestore.getInstance(app);
        database.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build());
        assertEquals("firestore.googleapis.com", database.getFirestoreSettings().getHost());
        assertTrue(database.getFirestoreSettings().isSslEnabled());
        Client client = new Client(app, auth, database, runId + "-" + label + "@example.invalid");
        clients.add(client);
        FirebaseUser user = await(auth.createUserWithEmailAndPassword(client.email, "Loopi7!" + UUID.randomUUID())).getUser();
        assertNotNull(user);
        client.uid = user.getUid();
        Log.i(TAG, "QA account " + label + " uid=" + client.uid + ", email=" + client.email);
        return client;
    }

    private static Throwable append(Throwable first, Throwable next) {
        if (first == null) return next;
        first.addSuppressed(next);
        return first;
    }
    private static <T> T await(Task<T> task) throws Exception { return Tasks.await(task, 90, TimeUnit.SECONDS); }
    private static final class Client {
        final FirebaseApp app;
        final FirebaseAuth auth;
        final FirebaseFirestore database;
        final MarketplaceListingRepository listings;
        final ChatRepository chat;
        final String email;
        String uid;
        Client(FirebaseApp app, FirebaseAuth auth, FirebaseFirestore database, String email) {
            this.app = app; this.auth = auth; this.database = database; this.email = email;
            listings = new MarketplaceListingRepository(database); chat = new ChatRepository(database, auth);
        }
    }
}
