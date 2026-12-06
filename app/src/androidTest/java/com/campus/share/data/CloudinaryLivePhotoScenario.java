package com.campus.share.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import com.campus.share.R;
import com.campus.share.model.ListingPhotoRef;
import com.campus.share.model.PostItem;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.MemoryCacheSettings;
import com.google.firebase.firestore.Source;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** Shared explicit-opt-in live scenario; named Auth sessions preserve the default Android user. */
final class CloudinaryLivePhotoScenario {
    private String projectId;
    private static final String TAG = "LoopiPhotoLive";
    private final List<Client> clients = new ArrayList<>();

    void run(Context context, Bundle args, String projectId, String expectedPackage,
             String expectedOrigin) throws Throwable {
        this.projectId = projectId;
        assertEquals(expectedPackage, context.getPackageName());
        FirebaseOptions options = FirebaseOptions.fromResource(context);
        assertNotNull(options);
        assertEquals(projectId, options.getProjectId());
        assertFalse(args.containsKey("loopiLocalMarketplace"));
        for (String key : args.keySet()) {
            assertFalse("Local emulator arguments are not allowed", key.toLowerCase(Locale.ROOT).contains("emulator"));
        }
        for (String key : new String[] { "FIRESTORE_EMULATOR_HOST", "FIREBASE_AUTH_EMULATOR_HOST", "FIREBASE_STORAGE_EMULATOR_HOST" }) {
            assertTrue("Remove local emulator environment before live checks", System.getenv(key) == null || System.getenv(key).isEmpty());
        }
        CloudinaryPhotoConfig config = CloudinaryPhotoConfig.from(context);
        assertTrue("The selected photo gateway must be enabled", config.isReady());
        assertEquals(expectedOrigin, config.getGatewayUrl());
        assertTrue(config.matchesFirebaseProject(projectId));
        assertEquals("py4nfxxx", config.getCloudName());
        FirebaseUser defaultUser = FirebaseAuth.getInstance().getCurrentUser();
        File removedFixture = new File(context.getCacheDir(), "loopi-photo-live-" + UUID.randomUUID() + ".png");
        File keptFixture = new File(context.getCacheDir(), "loopi-photo-live-" + UUID.randomUUID() + ".png");
        Throwable failure = null;
        try {
            Client seller = createClient(context, options, "seller");
            Client buyer = createClient(context, options, "buyer");
            String listingId = "qa-photo-android-" + UUID.randomUUID();
            seller.listingIds.add(listingId);
            createFixture(removedFixture, 0xff41a85f);
            createFixture(keptFixture, 0xfff3a834);
            List<String> localUris = Arrays.asList(Uri.fromFile(removedFixture).toString(), Uri.fromFile(keptFixture).toString());
            ListingPhotoEncoder encoder = new ListingPhotoEncoder(context);
            String removedHash = sha256(encoder.encode(Uri.fromFile(removedFixture)));
            String keptHash = sha256(encoder.encode(Uri.fromFile(keptFixture)));
            String publicIdPrefix = "loopi/" + projectId + "/listing-images/" + seller.uid + "/" + listingId + "/";
            // Keep the exact fixture IDs in the QA log in case an upload response is lost.
            Log.i(TAG, "QA Cloudinary assets: " + publicIdPrefix + removedHash + ", " + publicIdPrefix + keptHash);
            seller.expectedPublicIds.add(publicIdPrefix + removedHash);
            seller.expectedPublicIds.add(publicIdPrefix + keptHash);
            CloudinaryPhotoRepository photos = new CloudinaryPhotoRepository(context, seller.app);
            AtomicInteger progress = new AtomicInteger();
            List<ListingPhotoRef> uploaded = await(photos.upload(seller.uid, listingId, localUris,
                    (done, total, percent) -> progress.set(percent)));
            assertEquals(2, uploaded.size());
            assertEquals(100, progress.get());
            ListingPhotoRef removedPhoto = uploaded.get(0);
            ListingPhotoRef keptPhoto = uploaded.get(1);
            assertTrue(removedPhoto.isValidFor(seller.uid, listingId, projectId));
            assertTrue(keptPhoto.isValidFor(seller.uid, listingId, projectId));
            assertEquals(publicIdPrefix + removedHash, removedPhoto.getPublicId());
            assertEquals(publicIdPrefix + keptHash, keptPhoto.getPublicId());
            assertEquals(uploaded, await(photos.upload(seller.uid, listingId, localUris, null)));
            assertPhotoState(seller, removedPhoto, "PENDING");
            assertPhotoState(seller, keptPhoto, "PENDING");

            PostItem post = new PostItem(listingId, "Ảnh kiểm thử Loopi — không mua bán",
                    "Tin tự động sẽ được dọn sau kiểm thử.", "0 đ", "", "Loopi QA", "Vừa đăng", "Còn hàng",
                    0xFF2E7D32, R.drawable.ic_cat_secondhand, PostItem.PostType.DO_CU,
                    "", "Loopi QA", true, localUris, 0.5f);
            post.setCloudPhotos(uploaded);
            assertEquals(listingId, await(seller.repository.createListing(post, seller.uid)));
            assertPhotoState(seller, removedPhoto, "ACTIVE");
            assertPhotoState(seller, keptPhoto, "ACTIVE");
            List<PostItem> visible = await(buyer.repository.loadByIds(Collections.singletonList(listingId)));
            assertEquals(1, visible.size());
            PostItem buyerView = visible.get(0);
            assertFalse(buyerView.isOwnedByCurrentUser());
            assertEquals(uploaded, buyerView.getCloudPhotos());
            assertEquals(Arrays.asList(removedPhoto.cloudinaryUrl(), keptPhoto.cloudinaryUrl()), buyerView.getImageUris());
            assertEquals(uploaded, await(photos.upload(seller.uid, listingId, buyerView.getImageUris(), null)));
            verifyPublicImage(removedPhoto.cloudinaryUrl(), removedHash);

            try {
                await(new CloudinaryPhotoRepository(context, buyer.app).upload(buyer.uid, listingId,
                        Collections.singletonList(localUris.get(0)), null));
                fail("Another seller must not change this listing's photographs");
            } catch (ExecutionException denied) {
                assertTrue(CloudinaryPhotoRepository.errorMessage(denied).contains("chưa được phép"));
            }

            PostItem edited = await(seller.repository.loadByIds(Collections.singletonList(listingId))).get(0);
            edited.setCloudPhotos(Collections.singletonList(keptPhoto));
            edited.setImageUris(Collections.singletonList(keptPhoto.cloudinaryUrl()));
            await(seller.repository.updateListing(edited));
            assertPhotoState(seller, removedPhoto, "RETIRED");
            assertPhotoState(seller, keptPhoto, "ACTIVE");
            verifyStaleGalleryDenied(seller, listingId, removedPhoto, keptPhoto);

            await(photos.cleanup(seller.uid));
            assertPhotoState(seller, removedPhoto, "DELETED");
            assertPhotoState(seller, keptPhoto, "ACTIVE");
            verifyStaleGalleryDenied(seller, listingId, removedPhoto, keptPhoto);
            PostItem afterCleanup = await(buyer.repository.loadByIds(Collections.singletonList(listingId))).get(0);
            assertEquals(Collections.singletonList(keptPhoto), afterCleanup.getCloudPhotos());
            assertEquals(Collections.singletonList(keptPhoto.cloudinaryUrl()), afterCleanup.getImageUris());
            verifyPublicImage(keptPhoto.cloudinaryUrl(), keptHash);
            verifyPublicImageRemoved(removedPhoto.cloudinaryUrl());
        } catch (Throwable error) {
            failure = error;
        } finally {
            Throwable cleanupFailure = cleanUp(context);
            for (File fixture : Arrays.asList(removedFixture, keptFixture)) {
                if (fixture.exists() && !fixture.delete()) {
                    cleanupFailure = append(cleanupFailure, new AssertionError("Local photo fixture could not be deleted"));
                }
            }
            try { assertSame("The default app session must remain unchanged", defaultUser, FirebaseAuth.getInstance().getCurrentUser()); }
            catch (Throwable error) { cleanupFailure = append(cleanupFailure, error); }
            if (failure == null) failure = cleanupFailure;
            else if (cleanupFailure != null) failure.addSuppressed(cleanupFailure);
        }
        if (failure != null) throw failure;
    }

    private Client createClient(Context context, FirebaseOptions options, String label) throws Exception {
        String unique = UUID.randomUUID().toString().replace("-", "");
        FirebaseApp app = FirebaseApp.initializeApp(context, options, "loopi-photo-live-" + label + "-" + unique);
        FirebaseAuth auth = FirebaseAuth.getInstance(app);
        FirebaseFirestore database = FirebaseFirestore.getInstance(app);
        database.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build());
        Client client = new Client(app, auth, database, "qa-photo-" + label + "-" + unique + "@example.invalid");
        clients.add(client);
        assertNull(auth.getCurrentUser());
        assertEquals("firestore.googleapis.com", database.getFirestoreSettings().getHost());
        assertTrue(database.getFirestoreSettings().isSslEnabled());
        FirebaseUser user = await(auth.createUserWithEmailAndPassword(client.email, "Loopi7!" + unique)).getUser();
        assertNotNull(user);
        client.uid = user.getUid();
        return client;
    }

    private static void createFixture(File file, int color) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(2400, 1700, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        try (FileOutputStream output = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally { bitmap.recycle(); }
    }

    private static void verifyPublicImage(String url, String expectedHash) throws Exception {
        assertTrue(url.startsWith("https://res.cloudinary.com/py4nfxxx/image/upload/v"));
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(30_000);
        connection.setUseCaches(false);
        try {
            assertEquals(200, connection.getResponseCode());
            assertTrue(connection.getContentType().startsWith("image/jpeg"));
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            try (InputStream input = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                for (int n; (n = input.read(buffer)) != -1;) {
                    assertTrue("Public image must remain bounded", output.size() + n <= ListingPhotoEncoder.MAX_BYTES);
                    output.write(buffer, 0, n);
                }
            }
            byte[] bytes = output.toByteArray();
            assertEquals(expectedHash, sha256(bytes));
            Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            assertNotNull("A second account must receive a decodable image", decoded);
            try {
                assertTrue(decoded.getWidth() > 0 && decoded.getHeight() > 0);
                assertEquals("Android encoder must resize the source", 1600, Math.max(decoded.getWidth(), decoded.getHeight()));
            } finally { decoded.recycle(); }
        } finally { connection.disconnect(); }
    }

    private static void assertPhotoState(Client seller, ListingPhotoRef photo, String expected) throws Exception {
        DocumentSnapshot asset = await(seller.database.collection("photoAssets").document(photo.assetKey()).get(Source.SERVER));
        assertEquals("Registry state for " + photo.getPublicId(), expected, asset.getString("state"));
    }

    private static void verifyStaleGalleryDenied(Client seller, String listingId,
                                               ListingPhotoRef removed, ListingPhotoRef kept) throws Exception {
        try {
            await(seller.database.collection("listings").document(listingId).update(
                    "photos", Arrays.asList(removed.toMap(), kept.toMap()), "updatedAt", FieldValue.serverTimestamp()));
            fail("Firestore Rules accepted a gallery containing the removed photo");
        } catch (ExecutionException denied) {
            assertTrue("Expected a Firestore permission denial: " + denied.getCause(),
                    denied.getCause() instanceof FirebaseFirestoreException);
            assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED,
                    ((FirebaseFirestoreException) denied.getCause()).getCode());
        }
    }

    private static void verifyPublicImageRemoved(String url) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(3);
        int status;
        do {
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(10_000);
            connection.setUseCaches(false);
            try { status = connection.getResponseCode(); }
            finally { connection.disconnect(); }
            if (status == 404) return;
            assertEquals("Unexpected response while waiting for CDN invalidation", 200, status);
            SystemClock.sleep(2_000);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail("Cloudinary still served the removed photo after waiting for CDN invalidation");
    }

    private Throwable cleanUp(Context context) {
        Throwable failure = null;
        for (Client client : clients) {
            FirebaseUser user = client.auth.getCurrentUser();
            boolean owned = user != null && client.email.equals(user.getEmail())
                    && (client.uid == null || client.uid.equals(user.getUid()));
            if (user != null && !owned) failure = append(failure, new AssertionError("Unexpected fixture session; refusing deletion"));
            if (owned) {
                boolean photosCleaned = true;
                for (String id : client.listingIds) {
                    try {
                        DocumentSnapshot snapshot = await(client.database.collection("listings").document(id).get(Source.SERVER));
                        if (snapshot.exists()) {
                            assertEquals(user.getUid(), snapshot.getString("sellerUid"));
                        }
                        List<ListingPhotoRef> unattached = new ArrayList<>();
                        for (DocumentSnapshot asset : await(client.database.collection("photoAssets")
                                .whereEqualTo("ownerUid", user.getUid()).get(Source.SERVER))) {
                            String state = asset.getString("state");
                            if (id.equals(asset.getString("listingId"))
                                    && ("PENDING".equals(state) || "ACTIVE".equals(state))) {
                                Long version = asset.getLong("version");
                                assertNotNull(version);
                                ListingPhotoRef photo = ListingPhotoRef.cloudinary("py4nfxxx", asset.getString("publicId"), version);
                                assertTrue(photo.isValidFor(user.getUid(), id, projectId));
                                unattached.add(photo);
                            }
                        }
                        if (!unattached.isEmpty()) {
                            // If setup failed before publish, activate only this fixture's uploads
                            // before retiring them; fresh PENDING rows have a seven-day grace.
                            PostItem cleanupPost = new PostItem(id, "Ảnh kiểm thử Loopi — không mua bán",
                                    "Dọn dữ liệu kiểm thử.", "0 đ", "", "Loopi QA", "Vừa đăng", "Còn hàng",
                                    0xFF2E7D32, R.drawable.ic_cat_secondhand, PostItem.PostType.DO_CU,
                                    "", "Loopi QA", true, Collections.emptyList(), 0.5f);
                            cleanupPost.setCloudPhotos(unattached);
                            await(client.repository.createListing(cleanupPost, user.getUid()));
                        }
                        if (snapshot.exists() || !unattached.isEmpty()) await(client.repository.deleteListing(id));
                    } catch (Throwable error) {
                        photosCleaned = false;
                        failure = append(failure, error);
                    }
                }
                if (!client.listingIds.isEmpty()) {
                    try {
                        await(new CloudinaryPhotoRepository(context, client.app).cleanup(user.getUid()));
                        List<String> registeredPublicIds = new ArrayList<>();
                        for (DocumentSnapshot asset : await(client.database.collection("photoAssets")
                                .whereEqualTo("ownerUid", user.getUid()).get(Source.SERVER))) {
                            registeredPublicIds.add(asset.getString("publicId"));
                            assertEquals("QA asset requires cleanup: " + asset.getString("publicId"),
                                    "DELETED", asset.getString("state"));
                        }
                        assertTrue("An expected QA upload has no registry row; retain the QA identity for provider reconciliation",
                                registeredPublicIds.containsAll(client.expectedPublicIds));
                    } catch (Throwable error) {
                        photosCleaned = false;
                        failure = append(failure, error);
                    }
                }
                if (photosCleaned) {
                    try { await(user.delete()); }
                    catch (Throwable error) { failure = append(failure, error); }
                } else {
                    Log.e(TAG, "QA auth retained for photo cleanup; uid=" + user.getUid() + ", email=" + client.email);
                }
            }
            try { await(client.database.terminate()); }
            catch (Throwable error) { failure = append(failure, error); }
            try { client.app.delete(); }
            catch (Throwable error) { failure = append(failure, error); }
        }
        return failure;
    }

    private static Throwable append(Throwable first, Throwable next) {
        if (first == null) return next;
        first.addSuppressed(next);
        return first;
    }
    private static String sha256(byte[] bytes) throws Exception {
        StringBuilder hash = new StringBuilder(64);
        for (byte value : MessageDigest.getInstance("SHA-256").digest(bytes)) {
            hash.append(String.format(Locale.US, "%02x", value & 255));
        }
        return hash.toString();
    }
    private static <T> T await(Task<T> task) throws Exception { return Tasks.await(task, 90, TimeUnit.SECONDS); }

    private static final class Client {
        final FirebaseApp app;
        final FirebaseAuth auth;
        final FirebaseFirestore database;
        final MarketplaceListingRepository repository;
        final String email;
        final List<String> listingIds = new ArrayList<>();
        final List<String> expectedPublicIds = new ArrayList<>();
        String uid;
        Client(FirebaseApp app, FirebaseAuth auth, FirebaseFirestore database, String email) {
            this.app = app; this.auth = auth; this.database = database; this.email = email;
            repository = new MarketplaceListingRepository(database);
        }
    }
}
