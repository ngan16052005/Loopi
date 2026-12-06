package com.campus.share.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.campus.share.R;
import com.campus.share.model.ListingPhotoRef;
import com.campus.share.model.PostItem;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.MemoryCacheSettings;
import com.google.firebase.firestore.Source;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageMetadata;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Named apps against local Auth/Firestore/Storage only; the default session is preserved. */
@RunWith(AndroidJUnit4.class)
public class ListingPhotoEmulatorIntegrationTest {
    private static final String PROJECT = "demo-loopi-rules";
    private final List<Client> clients = new ArrayList<>();
    private final List<File> files = new ArrayList<>();
    private Client seller;
    private Client buyer;
    private String defaultUid;
    private boolean defaultRecorded;

    @Before public void localOnly() throws Exception {
        assumeTrue("Photo integration is opt-in", "true".equals(
                InstrumentationRegistry.getArguments().getString("loopiLocalMarketplace")));
        assertEquals("127.0.0.1", InstrumentationRegistry.getArguments().getString("loopiEmulatorHost"));
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        defaultUid = user == null ? null : user.getUid();
        defaultRecorded = true;
        seller = client();
        buyer = client();
    }

    @Test public void uploadedPhotosReachBuyerAndFollowCoverOrderAndListingLifecycle() throws Exception {
        String id = "photo-" + UUID.randomUUID();
        String first = photo(2400, 1700, Color.GREEN);
        String second = photo(480, 640, Color.BLUE);
        AtomicInteger progress = new AtomicInteger();
        List<String> paths = upload(id, Arrays.asList(first, second), progress);
        assertEquals(2, paths.size());
        assertEquals(100, progress.get());
        for (String path : paths) {
            assertTrue(ListingPhotoPolicy.isValidPath(path, seller.uid(), id));
            StorageMetadata metadata = await(seller.storage.getReference(path).getMetadata());
            assertEquals("image/jpeg", metadata.getContentType());
            assertTrue(metadata.getSizeBytes() <= ListingPhotoRepository.MAX_BYTES);
            Bitmap decoded = readPublicPhoto(path);
            assertTrue(Math.max(decoded.getWidth(), decoded.getHeight()) <= ListingPhotoRepository.MAX_EDGE);
            decoded.recycle();
        }
        PostItem post = listing(id, paths);
        seller.ids.add(id);
        await(seller.listings.createListing(post, seller.uid()));
        PostItem buyerPost = await(buyer.listings.loadByIds(Collections.singletonList(id))).get(0);
        assertEquals(paths, buyerPost.getCloudImagePaths());
        assertEquals(urls(paths), buyerPost.getImageUris());
        assertTrue(buyerPost.getContactPhone().isEmpty());
        assertFalse(await(buyer.database.collection("listings").document(id).get(Source.SERVER)).contains("imageUris"));

        List<String> reversed = Arrays.asList(paths.get(1), paths.get(0));
        post.setCloudImagePaths(reversed);
        post.setImageUris(urls(reversed));
        await(seller.listings.updateListing(post));
        assertEquals(urls(reversed), await(buyer.listings.loadByIds(Collections.singletonList(id))).get(0).getImageUris());
        await(seller.listings.updateStatus(id, "SOLD"));
        assertTrue(await(buyer.listings.loadByIds(Collections.singletonList(id))).isEmpty());
        await(seller.listings.deleteListing(id));
        assertFalse(await(seller.database.collection("listings").document(id).get(Source.SERVER)).exists());
    }

    @Test public void retryReusesSameObjectAndOnlyOwnCanonicalPhotosCanBeRetained() throws Exception {
        String id = "photo-" + UUID.randomUUID();
        String local = photo(700, 500, Color.RED);
        List<String> paths = upload(id, Collections.singletonList(local), new AtomicInteger());
        StorageMetadata before = await(seller.storage.getReference(paths.get(0)).getMetadata());
        assertEquals(paths, upload(id, Arrays.asList(local, local), new AtomicInteger()));
        assertEquals(paths, upload(id, urls(paths), new AtomicInteger()));
        assertEquals(before.getGeneration(), await(seller.storage.getReference(paths.get(0)).getMetadata()).getGeneration());
        assertFailure(buyer.photos.upload(buyer.uid(), id, urls(paths), null));
        assertFailure(seller.photos.upload(seller.uid(), "another-listing", urls(paths), null));
        assertFailure(seller.photos.upload(seller.uid(), id,
                Collections.singletonList("https://example.com/private.jpg"), null));
        assertFailure(seller.photos.upload(buyer.uid(), id, Collections.singletonList(local), null));
        assertFailure(seller.photos.upload(seller.uid(), id,
                Arrays.asList(local, local, local, local, local, local), null));
    }

    @Test public void failedListingCommitKeepsOldGalleryAndExplicitRetryPublishesUploadedPhotos() throws Exception {
        String id = "photo-" + UUID.randomUUID();
        List<String> original = upload(id, Collections.singletonList(photo(500, 700, Color.YELLOW)), new AtomicInteger());
        PostItem post = listing(id, original);
        seller.ids.add(id);
        await(seller.listings.createListing(post, seller.uid()));
        List<String> replacement = upload(id, Collections.singletonList(photo(700, 500, Color.CYAN)), new AtomicInteger());
        post.setCloudImagePaths(replacement);
        await(seller.database.disableNetwork());
        assertFailure(seller.listings.updateListing(post));
        await(seller.database.enableNetwork());
        await(seller.database.waitForPendingWrites());
        assertEquals(original, await(buyer.listings.loadByIds(Collections.singletonList(id))).get(0).getCloudImagePaths());
        await(seller.listings.updateListing(post));
        assertEquals(replacement, await(buyer.listings.loadByIds(Collections.singletonList(id))).get(0).getCloudImagePaths());
    }

    @Test public void cloudinaryMigrationRetainsExistingFirebasePhotosBeforeGatewaySetup() throws Exception {
        String id = "photo-" + UUID.randomUUID();
        List<String> paths = upload(id, Collections.singletonList(photo(700, 500, Color.MAGENTA)), new AtomicInteger());
        StorageMetadata before = await(seller.storage.getReference(paths.get(0)).getMetadata());
        AtomicInteger gatewayRequests = new AtomicInteger();
        AtomicInteger progress = new AtomicInteger();
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        CloudinaryPhotoRepository migration = new CloudinaryPhotoRepository(context, seller.app,
                new CloudinaryPhotoConfig("py4nfxxx", ""), url -> {
                    gatewayRequests.incrementAndGet();
                    throw new AssertionError("Existing Firebase photos must not use the unconfigured gateway");
                });
        List<ListingPhotoRef> retained = await(migration.upload(seller.uid(), id, urls(paths),
                (completed, total, percent) -> progress.set(percent)));
        assertEquals(Collections.singletonList(ListingPhotoRef.firebase(paths.get(0))), retained);
        assertEquals(0, gatewayRequests.get());
        assertEquals(100, progress.get());
        assertEquals(before.getGeneration(), await(seller.storage.getReference(paths.get(0)).getMetadata()).getGeneration());
        // Namespace checks remain mandatory even though gateway configuration is absent.
        assertFailure(migration.upload(seller.uid(), "another-listing", urls(paths), null));
    }

    private List<String> upload(String id, List<String> sources, AtomicInteger progress) throws Exception {
        List<String> paths = await(seller.photos.upload(seller.uid(), id, sources,
                (completed, total, percent) -> progress.set(percent)));
        seller.paths.addAll(paths);
        return paths;
    }

    private List<String> urls(List<String> paths) {
        List<String> result = new ArrayList<>();
        for (String path : paths) result.add(ListingPhotoRepository.publicImageUrl(seller.app, path));
        return result;
    }

    private PostItem listing(String id, List<String> paths) {
        PostItem post = new PostItem(id, "Ảnh sản phẩm thật", "Ảnh đã nén và tải lên cloud", "250.000 đ", "",
                "Đà Nẵng", "Vừa đăng", "Còn hàng", Color.GREEN, R.drawable.ic_cat_secondhand,
                PostItem.PostType.DO_CU, "0901234567", "Người bán thử", true);
        post.markCloudBacked(seller.uid());
        post.setCloudImagePaths(paths);
        post.setImageUris(urls(paths));
        return post;
    }

    private String photo(int width, int height, int color) throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File file = new File(context.getCacheDir(), "photo-integration-" + UUID.randomUUID() + ".png");
        files.add(file);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        try (FileOutputStream output = new FileOutputStream(file)) { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)); }
        finally { bitmap.recycle(); }
        return Uri.fromFile(file).toString();
    }

    private Bitmap readPublicPhoto(String path) throws Exception {
        String route = "http://127.0.0.1:9199/v0/b/" + PROJECT + ".appspot.com/o/" + Uri.encode(path) + "?alt=media";
        HttpURLConnection connection = (HttpURLConnection) new URL(route).openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        try {
            assertEquals(200, connection.getResponseCode());
            Bitmap image = BitmapFactory.decodeStream(connection.getInputStream());
            assertNotNull("Another device must be able to decode the public photo", image);
            return image;
        } finally { connection.disconnect(); }
    }

    private Client client() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String unique = UUID.randomUUID().toString().replace("-", "");
        FirebaseApp app = FirebaseApp.initializeApp(context, new FirebaseOptions.Builder()
                .setProjectId(PROJECT).setStorageBucket(PROJECT + ".appspot.com")
                .setApplicationId("1:1234567890:android:0000000000000000000000")
                .setApiKey("AIzaSy" + unique + "0").build(), "loopi-photo-" + unique);
        FirebaseAuth auth = FirebaseAuth.getInstance(app);
        auth.useEmulator("127.0.0.1", 9099);
        FirebaseFirestore database = FirebaseFirestore.getInstance(app);
        database.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build());
        database.useEmulator("127.0.0.1", 8080);
        FirebaseStorage storage = FirebaseStorage.getInstance(app);
        storage.useEmulator("127.0.0.1", 9199);
        Client client = new Client(app, auth, database, storage, new ListingPhotoRepository(context, storage));
        clients.add(client);
        await(auth.createUserWithEmailAndPassword("photo-" + unique + "@example.invalid", "Loopi7!" + unique));
        return client;
    }

    @After public void cleanOnlyLocalFixtures() throws Exception {
        Exception failure = null;
        for (Client client : clients) {
            try {
                await(client.database.enableNetwork());
                for (String id : client.ids) {
                    if (await(client.database.collection("listings").document(id).get(Source.SERVER)).exists())
                        await(client.listings.deleteListing(id));
                }
                for (String path : new java.util.HashSet<>(client.paths)) await(client.storage.getReference(path).delete());
                if (client.auth.getCurrentUser() != null) await(client.auth.getCurrentUser().delete());
                client.auth.signOut();
            } catch (Exception error) { if (failure == null) failure = error; else failure.addSuppressed(error); }
            finally {
                try { await(client.database.terminate()); } catch (Exception error) { if (failure == null) failure = error; }
                client.app.delete();
            }
        }
        for (File file : files) if (file.exists() && !file.delete() && failure == null) failure = new Exception("Fixture photo cleanup failed");
        if (defaultRecorded) {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            assertEquals(defaultUid, user == null ? null : user.getUid());
        }
        if (failure != null) throw failure;
    }

    private static void assertFailure(Task<?> task) throws Exception {
        try { await(task); fail("This request must fail explicitly"); }
        catch (ExecutionException expected) { assertNotNull(expected.getCause()); }
    }
    private static <T> T await(Task<T> task) throws Exception { return Tasks.await(task, 45, TimeUnit.SECONDS); }
    private static final class Client {
        final FirebaseApp app;
        final FirebaseAuth auth;
        final FirebaseFirestore database;
        final FirebaseStorage storage;
        final MarketplaceListingRepository listings;
        final ListingPhotoRepository photos;
        final List<String> ids = new ArrayList<>();
        final List<String> paths = new ArrayList<>();
        Client(FirebaseApp app, FirebaseAuth auth, FirebaseFirestore database, FirebaseStorage storage, ListingPhotoRepository photos) {
            this.app = app; this.auth = auth; this.database = database; this.storage = storage; this.photos = photos;
            listings = new MarketplaceListingRepository(database);
        }
        String uid() { return auth.getCurrentUser().getUid(); }
    }
}
