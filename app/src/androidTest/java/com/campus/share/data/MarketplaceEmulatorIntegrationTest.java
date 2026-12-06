package com.campus.share.data;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.campus.share.R;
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
import com.google.firebase.firestore.MemoryCacheSettings;
import com.google.firebase.firestore.Source;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

/**
 * Runs the Android repository against real local Auth + Firestore emulators.
 * Isolated named apps use a fixed demo project, fake config and memory-only Firestore
 * caches. The app's default Firebase app, signed-in account and local marketplace
 * preferences are never changed. Run through npm run test:android:marketplace.
 */
@RunWith(AndroidJUnit4.class)
public class MarketplaceEmulatorIntegrationTest {
    private static final String PROJECT_ID = "demo-loopi-rules";
    private static final String HOST = "127.0.0.1";
    private static final int AUTH_PORT = 9099;
    private static final int FIRESTORE_PORT = 8080;
    private final List<Client> clients = new ArrayList<>();
    private Client sellerA;
    private Client sellerB;

    @Before
    public void connectOnlyToExplicitLocalEmulators() throws Exception {
        assumeTrue("Local marketplace integration is opt-in",
                "true".equals(InstrumentationRegistry.getArguments().getString("loopiLocalMarketplace")));
        assertEquals("The runner must use adb reverse and a device loopback address",
                HOST, InstrumentationRegistry.getArguments().getString("loopiEmulatorHost", HOST));
        sellerA = createClient("seller-a");
        sellerB = createClient("seller-b");
        assertFalse("The two accounts must be distinct", sellerA.uid().equals(sellerB.uid()));
    }

    @Test
    public void twoAccountsCreateSaveEditCloseAndDeleteListingWithRulesEnforced() throws Exception {
        PostItem localOwnerCopy = publish(sellerA, "Máy ảnh của tài khoản A");
        String id = localOwnerCopy.getId();
        DocumentSnapshot created = await(sellerA.database.collection("listings").document(id).get(Source.SERVER));
        assertEquals(sellerA.uid(), created.getString("sellerUid"));
        assertEquals("DO_CU", created.getString("postType"));
        assertEquals("", created.getString("subStatus"));
        assertEquals(new java.util.HashSet<>(Arrays.asList(
                "title", "description", "sellerName", "priceAmount", "priceText", "location",
                "postType", "subStatus", "sellerUid", "status", "likeCount", "commentCount",
                "createdAt", "updatedAt")), created.getData().keySet());
        assertEquals(Long.valueOf(0L), created.getLong("likeCount"));
        assertEquals(Long.valueOf(0L), created.getLong("commentCount"));
        assertFalse(created.contains("contactPhone"));
        assertFalse(created.contains("imageUris"));
        assertNotNull(created.getTimestamp("createdAt"));

        // A lost create response must not duplicate a listing or reset its timestamps.
        assertEquals(id, await(sellerA.repository.createListing(localOwnerCopy, sellerA.uid())));
        DocumentSnapshot retried = await(sellerA.database.collection("listings").document(id).get(Source.SERVER));
        assertEquals(created.getTimestamp("createdAt"), retried.getTimestamp("createdAt"));
        assertEquals(created.getTimestamp("updatedAt"), retried.getTimestamp("updatedAt"));
        assertEquals(1, await(sellerA.repository.loadOwnedListings(sellerA.uid())).size());

        assertTrue(find(await(sellerA.repository.loadActiveListings()), id).isOwnedByCurrentUser());
        PostItem buyerView = find(await(sellerB.repository.loadActiveListings()), id);
        assertFalse(buyerView.isOwnedByCurrentUser());
        assertTrue(buyerView.getContactPhone().isEmpty());
        assertTrue(buyerView.getImageUris().isEmpty());

        // Saved state is a local ID list; hydrate through the actual Android repository.
        List<String> savedIds = Arrays.asList(id, id, "missing-" + UUID.randomUUID());
        List<PostItem> savedByBuyer = await(sellerB.repository.loadByIds(savedIds));
        assertEquals(1, savedByBuyer.size());
        assertEquals(id, savedByBuyer.get(0).getId());
        assertFalse(savedByBuyer.get(0).isOwnedByCurrentUser());
        List<PostItem> untrustedMerge = MarketplaceListingRepository.mergeCloudSnapshotWithLocal(
                Collections.singletonList(localOwnerCopy), savedByBuyer);
        assertTrue("Buyer data cannot inherit the owner's private phone", untrustedMerge.get(0).getContactPhone().isEmpty());
        assertTrue("Buyer data cannot inherit device photo URIs", untrustedMerge.get(0).getImageUris().isEmpty());

        assertPermissionDenied(sellerB.repository.updateListing(buyerView));
        assertPermissionDenied(sellerB.repository.updateStatus(id, "SOLD"));
        assertPermissionDenied(sellerB.repository.deleteListing(id));

        localOwnerCopy.updateListing("Máy ảnh đã cập nhật", "Máy hoạt động tốt, đã cập nhật giá bán.",
                "900.000 đ", "", "Đà Nẵng", PostItem.PostType.DO_CU, "0900000000", "Người bán A",
                R.drawable.ic_cat_secondhand, Collections.singletonList("file:///loopi-test/private-photo.jpg"));
        await(sellerA.repository.updateListing(localOwnerCopy));
        PostItem refreshedBuyerView = find(await(sellerB.repository.loadActiveListings()), id);
        assertEquals("Máy ảnh đã cập nhật", refreshedBuyerView.getTitle());
        assertEquals("900.000 đ", refreshedBuyerView.getPrice());
        assertEquals("Đà Nẵng", refreshedBuyerView.getLocation());
        assertTrue(refreshedBuyerView.getContactPhone().isEmpty());

        // The write Task must finish invalidating caches before a caller reloads.
        await(sellerA.repository.updateStatus(id, "SOLD"));
        assertFalse(contains(await(sellerB.repository.loadActiveListings()), id));
        assertTrue(await(sellerB.repository.loadByIds(savedIds)).isEmpty());
        assertTrue(await(sellerA.repository.loadByIds(Collections.singletonList(id))).isEmpty());
        PostItem ownerSoldListing = find(await(sellerA.repository.loadOwnedListings(sellerA.uid())), id);
        assertTrue(ownerSoldListing.isOwnedByCurrentUser());
        assertEquals("Đã bán / Đã pass", ownerSoldListing.getStatusTag());
        assertPermissionDenied(sellerB.database.collection("listings").document(id).get(Source.SERVER));
        assertTrue(MarketplaceListingRepository.mergeCloudSnapshotWithLocal(
                Collections.singletonList(localOwnerCopy), Collections.emptyList()).isEmpty());
        assertEquals("0900000000", localOwnerCopy.getContactPhone());
        assertEquals(1, localOwnerCopy.getImageUris().size());

        await(sellerA.repository.deleteListing(id));
        assertTrue(await(sellerA.repository.loadOwnedListings(sellerA.uid())).isEmpty());
        assertTrue(await(sellerB.repository.loadByIds(savedIds)).isEmpty());
        assertFalse(await(sellerA.database.collection("listings").document(id).get(Source.SERVER)).exists());
    }

    @Test
    public void namedFirebaseClientsKeepIndependentCachesAndRejectOfflineRefreshesAndWrites() throws Exception {
        PostItem listingA = publish(sellerA, "Tin kiểm tra cache A");
        PostItem ownerAView = find(await(sellerA.repository.loadActiveListings()), listingA.getId());
        assertTrue(ownerAView.isOwnedByCurrentUser());

        // A failed refresh must not be mistaken for an empty authoritative list,
        // or reuse another client's cached snapshot from the same project.
        await(sellerB.database.disableNetwork());
        try {
            assertUnavailable(sellerB.repository.loadActiveListings());
            assertUnavailable(sellerB.repository.loadOwnedListings(sellerB.uid()));
            assertUnavailable(sellerB.repository.loadByIds(Collections.singletonList(listingA.getId())));
        } finally {
            await(sellerB.database.enableNetwork());
        }

        PostItem listingB = publish(sellerB, "Tin kiểm tra cache B");
        List<PostItem> buyerBFeed = await(sellerB.repository.loadActiveListings());
        assertFalse(find(buyerBFeed, listingA.getId()).isOwnedByCurrentUser());
        assertTrue(find(buyerBFeed, listingB.getId()).isOwnedByCurrentUser());
        assertTrue("Reading as B must not mutate the snapshot already held by A", ownerAView.isOwnedByCurrentUser());
        List<PostItem> ownerAFeed = await(sellerA.repository.loadActiveListings());
        assertTrue(find(ownerAFeed, listingA.getId()).isOwnedByCurrentUser());
        assertFalse(find(ownerAFeed, listingB.getId()).isOwnedByCurrentUser());

        String originalTitle = listingB.getTitle();
        listingB.updateListing("Thay đổi khi mất mạng", "Nội dung chỉnh sửa chưa được gửi lên máy chủ.",
                "800.000 đ", "", "Đà Nẵng", PostItem.PostType.DO_CU, "0900000000", "Người bán B",
                R.drawable.ic_cat_secondhand, Collections.emptyList());
        await(sellerB.database.disableNetwork());
        try {
            // Even when Firestore has cached documents, refresh must report a failure.
            assertUnavailable(sellerB.repository.loadActiveListings(true));
            assertUnavailable(sellerB.repository.loadByIds(Collections.singletonList(listingB.getId())));
            assertUnavailable(sellerB.repository.createListing(listingB, sellerB.uid()));
            assertUnavailable(sellerB.repository.updateListing(listingB));
            assertUnavailable(sellerB.repository.updateStatus(listingB.getId(), "SOLD"));
            assertUnavailable(sellerB.repository.deleteListing(listingB.getId()));
        } finally {
            await(sellerB.database.enableNetwork());
        }
        await(sellerB.database.waitForPendingWrites());
        DocumentSnapshot unchanged = await(sellerA.database.collection("listings")
                .document(listingB.getId()).get(Source.SERVER));
        assertTrue("Failed offline deletion must not execute after reconnect", unchanged.exists());
        assertEquals(originalTitle, unchanged.getString("title"));
        assertEquals("ACTIVE", unchanged.getString("status"));
        // A deliberate retry after reconnect is still allowed and reaches other clients.
        await(sellerB.repository.updateListing(listingB));
        assertEquals("Thay đổi khi mất mạng",
                find(await(sellerA.repository.loadActiveListings()), listingB.getId()).getTitle());
    }

    @Test
    public void allCommunityPillarsPublishSwitchCategoryAndCloseAcrossAccounts() throws Exception {
        PostItem lost = publishTyped(sellerA, "Tìm ví đen mất ở cổng trường", "Xin cảm ơn và hậu tạ",
                "Cần tìm đồ thất lạc", PostItem.PostType.THAT_LAC);
        PostItem found = publishTyped(sellerA, "Nhặt được thẻ sinh viên Bách Khoa", "Miễn phí (0đ)",
                "Nhặt được của rơi", PostItem.PostType.NHAT_DUOC);
        PostItem roommate = publishTyped(sellerA, "Tìm bạn nữ ở ghép phòng 25m2", "1.600.000 đ/tháng",
                "Tìm ở ghép", PostItem.PostType.NHA_TRO);
        PostItem gift = publishTyped(sellerA, "Tặng lại bộ giáo trình Giải tích", "Miễn phí (0đ)",
                "Miễn phí 0đ", PostItem.PostType.TANG_DO);

        List<PostItem> feedForB = await(sellerB.repository.loadActiveListings());
        PostItem buyerLost = find(feedForB, lost.getId());
        PostItem buyerFound = find(feedForB, found.getId());
        PostItem buyerRoom = find(feedForB, roommate.getId());
        PostItem buyerGift = find(feedForB, gift.getId());

        assertEquals(PostItem.PostType.THAT_LAC, buyerLost.getPostType());
        assertEquals("Cần tìm đồ thất lạc", buyerLost.getStatusTag());
        assertEquals(PostItem.PostType.NHAT_DUOC, buyerFound.getPostType());
        assertEquals("Nhặt được của rơi", buyerFound.getStatusTag());
        assertEquals(PostItem.PostType.NHA_TRO, buyerRoom.getPostType());
        assertEquals("Tìm ở ghép", buyerRoom.getStatusTag());
        assertEquals(PostItem.PostType.TANG_DO, buyerGift.getPostType());
        assertEquals("Miễn phí 0đ", buyerGift.getStatusTag());

        // Switching a room listing to secondhand must clear its room subStatus on Firestore.
        roommate.updateListing("Thanh lý tủ quần áo gỗ công nghiệp", "Tủ còn chắc, tự tháo lắp.",
                "450.000 đ", "", "Cầu Giấy, Hà Nội", PostItem.PostType.DO_CU,
                "0900000000", "Người đăng A", R.drawable.ic_cat_secondhand, Collections.emptyList());
        roommate.setStatus("Còn hàng", 0xFF27AE60);
        await(sellerA.repository.updateListing(roommate));

        PostItem switchedForB = find(await(sellerB.repository.loadActiveListings()), roommate.getId());
        assertEquals(PostItem.PostType.DO_CU, switchedForB.getPostType());
        assertEquals("Còn hàng", switchedForB.getStatusTag());
        assertEquals("", await(sellerA.database.collection("listings").document(roommate.getId())
                .get(Source.SERVER)).getString("subStatus"));

        await(sellerA.repository.updateStatus(lost.getId(), "SOLD"));
        await(sellerA.repository.updateStatus(gift.getId(), "SOLD"));
        List<PostItem> ownedByA = await(sellerA.repository.loadOwnedListings(sellerA.uid()));
        assertEquals("Đã tìm thấy", find(ownedByA, lost.getId()).getStatusTag());
        assertEquals("Đã tặng xong", find(ownedByA, gift.getId()).getStatusTag());
    }

    @After
    public void deleteOnlyThisTestsLocalFixtures() throws Exception {
        Exception cleanupFailure = null;
        for (Client client : clients) {
            try {
                await(client.database.enableNetwork());
                FirebaseUser user = client.auth.getCurrentUser();
                if (user != null) {
                    for (String id : client.ownedIds) {
                        DocumentSnapshot snapshot = await(client.database.collection("listings").document(id).get(Source.SERVER));
                        if (snapshot.exists()) {
                            assertEquals("Cleanup only touches this test account's local data", user.getUid(), snapshot.getString("sellerUid"));
                            await(client.repository.deleteListing(id));
                        }
                    }
                    await(user.delete());
                    client.auth.signOut();
                }
            } catch (Exception error) {
                if (cleanupFailure == null) cleanupFailure = error;
                else cleanupFailure.addSuppressed(error);
            } finally {
                try {
                    await(client.database.terminate());
                } catch (Exception error) {
                    if (cleanupFailure == null) cleanupFailure = error;
                    else cleanupFailure.addSuppressed(error);
                }
                client.app.delete();
            }
        }
        if (cleanupFailure != null) throw cleanupFailure;
    }

    private Client createClient(String label) throws Exception {
        String unique = UUID.randomUUID().toString().replace("-", "");
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        FirebaseOptions options = new FirebaseOptions.Builder()
                .setProjectId(PROJECT_ID)
                .setApplicationId("1:1234567890:android:0000000000000000000000")
                // Firebase Auth's emulator registry is keyed by API key. A unique fake
                // key avoids callbacks retained for a previously deleted named app.
                .setApiKey("AIzaSy" + unique + "0")
                .build();
        FirebaseApp app = FirebaseApp.initializeApp(context, options, "loopi-local-" + label + "-" + unique);
        FirebaseAuth auth = FirebaseAuth.getInstance(app);
        auth.useEmulator(HOST, AUTH_PORT);
        FirebaseFirestore database = FirebaseFirestore.getInstance(app);
        database.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build());
        database.useEmulator(HOST, FIRESTORE_PORT);
        Client client = new Client(app, auth, database);
        clients.add(client);
        assertEquals(PROJECT_ID, app.getOptions().getProjectId());
        await(auth.createUserWithEmailAndPassword("loopi-local-" + label + "-" + unique + "@example.invalid", "Loopi7!" + unique));
        assertNotNull(auth.getCurrentUser());
        return client;
    }

    private static PostItem publish(Client seller, String title) throws Exception {
        return publishTyped(seller, title, "1.250.000 đ", "Còn hàng", PostItem.PostType.DO_CU);
    }

    private static PostItem publishTyped(Client seller, String title, String price,
                                         String statusTag, PostItem.PostType type) throws Exception {
        String id = "loopi-local-" + UUID.randomUUID();
        seller.ownedIds.add(id);
        PostItem post = new PostItem(id, title, "Nội dung mô tả hợp lệ để kiểm thử đa chuyên mục.",
                price, "", "Hà Nội", "Vừa đăng", statusTag, 0xFF2E7D32,
                R.drawable.ic_cat_secondhand, type, "0900000000", "Người bán A", true,
                Collections.singletonList("file:///loopi-test/private-photo.jpg"), 0.5f);
        assertEquals(id, await(seller.repository.createListing(post, seller.uid())));
        post.markCloudBacked(seller.uid());
        return post;
    }

    private static PostItem find(List<PostItem> posts, String id) {
        for (PostItem post : posts) if (id.equals(post.getId())) return post;
        throw new AssertionError("Expected listing in result: " + id);
    }

    private static boolean contains(List<PostItem> posts, String id) {
        for (PostItem post : posts) if (id.equals(post.getId())) return true;
        return false;
    }

    private static void assertPermissionDenied(Task<?> task) throws Exception {
        try {
            await(task);
            fail("Another account's data must be protected by Firestore Rules");
        } catch (ExecutionException error) {
            assertTrue("The failure must come from Firestore Rules", error.getCause() instanceof FirebaseFirestoreException);
            assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED,
                    ((FirebaseFirestoreException) error.getCause()).getCode());
        }
    }

    private static void assertUnavailable(Task<?> task) throws Exception {
        try {
            await(task);
            fail("Offline operations must fail explicitly instead of reporting a fresh snapshot or queueing writes");
        } catch (ExecutionException error) {
            assertTrue(error.getCause() instanceof FirebaseFirestoreException);
            assertEquals(FirebaseFirestoreException.Code.UNAVAILABLE,
                    ((FirebaseFirestoreException) error.getCause()).getCode());
        }
    }

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 35, TimeUnit.SECONDS);
    }

    private static final class Client {
        final FirebaseApp app;
        final FirebaseAuth auth;
        final FirebaseFirestore database;
        final MarketplaceListingRepository repository;
        final List<String> ownedIds = new ArrayList<>();

        Client(FirebaseApp app, FirebaseAuth auth, FirebaseFirestore database) {
            this.app = app;
            this.auth = auth;
            this.database = database;
            this.repository = new MarketplaceListingRepository(database);
        }

        String uid() {
            return auth.getCurrentUser().getUid();
        }
    }
}
