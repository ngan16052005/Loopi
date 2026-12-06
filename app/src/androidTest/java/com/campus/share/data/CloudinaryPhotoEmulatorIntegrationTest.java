package com.campus.share.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.campus.share.model.ListingPhotoRef;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Local named Auth emulator only; all gateway HTTP is intercepted in process. */
@RunWith(AndroidJUnit4.class)
public class CloudinaryPhotoEmulatorIntegrationTest {
    private static final String PROJECT = "demo-loopi-rules";
    private final List<File> files = new ArrayList<>();
    private FirebaseApp app;
    private FirebaseAuth auth;
    private FirebaseUser defaultUser;
    private boolean defaultRecorded;
    private String uid;
    private Context context;

    @Before public void localEmulatorOnly() throws Exception {
        assumeTrue("Cloudinary gateway test is opt-in", "true".equals(
                InstrumentationRegistry.getArguments().getString("loopiLocalMarketplace")));
        assertEquals("127.0.0.1", InstrumentationRegistry.getArguments().getString("loopiEmulatorHost"));
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        defaultUser = FirebaseAuth.getInstance().getCurrentUser();
        defaultRecorded = true;
        String unique = UUID.randomUUID().toString().replace("-", "");
        app = FirebaseApp.initializeApp(context, new FirebaseOptions.Builder()
                .setProjectId(PROJECT)
                .setApplicationId("1:1234567890:android:0000000000000000000000")
                .setApiKey("AIzaSy" + unique + "0").build(), "loopi-cloud-photo-" + unique);
        auth = FirebaseAuth.getInstance(app);
        auth.useEmulator("127.0.0.1", 9099);
        await(auth.createUserWithEmailAndPassword("cloud-photo-" + unique + "@example.invalid", "Loopi7!" + unique));
        uid = auth.getCurrentUser().getUid();
    }

    @Test public void encodesSignsAndUploadsOnlyAfterAnIdempotencyRead() throws Exception {
        String listing = "cloud-" + UUID.randomUUID();
        String local = photo();
        AtomicInteger progress = new AtomicInteger();
        FakeGateway gateway = new FakeGateway(auth, uid, listing, 404, 201, null);
        CloudinaryPhotoRepository repository = repository(gateway.factory());
        List<ListingPhotoRef> photos = await(repository.upload(uid, listing, java.util.Collections.singletonList(local),
                (complete, total, percent) -> progress.set(percent)));
        assertEquals(1, photos.size());
        ListingPhotoRef photo = photos.get(0);
        assertTrue(photo.isValidFor(uid, listing, PROJECT));
        assertEquals("https://res.cloudinary.com/py4nfxxx/image/upload/v123/" + gateway.publicId + ".jpg", photo.cloudinaryUrl());
        assertEquals(2, gateway.connections.size());
        assertEquals("GET", gateway.connections.get(0).getRequestMethod());
        assertEquals("POST", gateway.connections.get(1).getRequestMethod());
        assertEquals("image/jpeg", gateway.connections.get(1).getRequestProperty("Content-Type"));
        assertTrue(gateway.connections.get(0).getRequestProperty("Authorization").startsWith("Bearer "));
        byte[] encoded = gateway.connections.get(1).body.toByteArray();
        assertTrue(encoded.length > 0 && encoded.length <= ListingPhotoRepository.MAX_BYTES);
        assertEquals(100, progress.get());
    }

    @Test public void retainsAnExistingOwnPhotoWithoutUploadingItAgain() throws Exception {
        String listing = "cloud-" + UUID.randomUUID();
        String hash = "b".repeat(64);
        String publicId = "loopi/" + PROJECT + "/listing-images/" + uid + "/" + listing + "/" + hash;
        String url = ListingPhotoRef.cloudinary("py4nfxxx", publicId, 88).cloudinaryUrl();
        FakeGateway gateway = new FakeGateway(auth, uid, listing, 200, 201,
                "{\"provider\":\"cloudinary\",\"cloudName\":\"py4nfxxx\",\"publicId\":\"" + publicId + "\",\"version\":88}");
        List<ListingPhotoRef> result = await(repository(gateway.factory()).upload(uid, listing,
                java.util.Collections.singletonList(url), null));
        assertEquals(1, result.size());
        assertEquals(88L, result.get(0).getVersion());
        assertEquals(1, gateway.connections.size());
        assertEquals("GET", gateway.connections.get(0).getRequestMethod());
    }

    @Test public void doesNotUploadAfterNonNotFoundGatewayFailure() throws Exception {
        String listing = "cloud-" + UUID.randomUUID();
        FakeGateway gateway = new FakeGateway(auth, uid, listing, 429, 201, null);
        assertFailure(repository(gateway.factory()).upload(uid, listing,
                java.util.Collections.singletonList(photo()), null), "tải ảnh quá nhanh");
        assertEquals(1, gateway.connections.size());
        assertEquals("GET", gateway.connections.get(0).getRequestMethod());
    }

    @Test public void rejectsMalformedConfirmationAndKeepsTheDraftRetryable() throws Exception {
        String listing = "cloud-" + UUID.randomUUID();
        FakeGateway gateway = new FakeGateway(auth, uid, listing, 404, 201, "{\"url\":\"https://wrong.example/photo.jpg\"}");
        assertFailure(repository(gateway.factory()).upload(uid, listing,
                java.util.Collections.singletonList(photo()), null), "xác nhận được ảnh");
        assertEquals(2, gateway.connections.size());
    }

    @Test public void missingGatewayAndChangedOwnerFailBeforeNetwork() throws Exception {
        String listing = "cloud-" + UUID.randomUUID();
        AtomicInteger requests = new AtomicInteger();
        CloudinaryPhotoRepository notConfigured = new CloudinaryPhotoRepository(context, app,
                new CloudinaryPhotoConfig("py4nfxxx", ""), url -> { requests.incrementAndGet(); throw new AssertionError(); });
        assertFailure(notConfigured.upload(uid, listing, java.util.Collections.singletonList(photo()), null), "chưa sẵn sàng");
        CloudinaryPhotoRepository repository = new CloudinaryPhotoRepository(context, app,
                new CloudinaryPhotoConfig("py4nfxxx", "https://images.example.invalid"), url -> { requests.incrementAndGet(); throw new AssertionError(); });
        assertFailure(repository.upload("another-owner", listing, java.util.Collections.singletonList(photo()), null), "Phiên đăng nhập");
        assertEquals(0, requests.get());
    }

    private CloudinaryPhotoRepository repository(CloudinaryPhotoRepository.ConnectionFactory factory) {
        return new CloudinaryPhotoRepository(context, app,
                new CloudinaryPhotoConfig("py4nfxxx", "https://images.example.invalid"), factory);
    }

    private String photo() throws Exception {
        File file = new File(context.getCacheDir(), "cloudinary-fixture-" + UUID.randomUUID() + ".png");
        files.add(file);
        Bitmap bitmap = Bitmap.createBitmap(2400, 1700, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0xff41a85f);
        try (FileOutputStream output = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally { bitmap.recycle(); }
        return Uri.fromFile(file).toString();
    }

    private static void assertFailure(Task<?> task, String expected) throws Exception {
        try { await(task); fail("Request must fail explicitly"); }
        catch (ExecutionException failure) {
            assertNotNull(failure.getCause());
            assertTrue(String.valueOf(failure.getCause().getMessage()).toLowerCase(java.util.Locale.US)
                    .contains(expected.toLowerCase(java.util.Locale.US)));
        }
    }

    private static <T> T await(Task<T> task) throws Exception { return Tasks.await(task, 45, TimeUnit.SECONDS); }

    @After public void cleanFixturesAndPreserveDefaultSession() throws Exception {
        Exception failure = null;
        if (auth != null && auth.getCurrentUser() != null) {
            try { await(auth.getCurrentUser().delete()); }
            catch (Exception error) { failure = error; }
        }
        if (app != null) app.delete();
        for (File file : files) if (file.exists() && !file.delete() && failure == null) failure = new Exception("Photo fixture cleanup failed");
        if (defaultRecorded) assertSame(defaultUser, FirebaseAuth.getInstance().getCurrentUser());
        if (failure != null) throw failure;
    }

    private static final class FakeGateway {
        final FirebaseAuth auth;
        final String uid;
        final String listing;
        final int getStatus;
        final int postStatus;
        final String customPayload;
        final List<FakeConnection> connections = new ArrayList<>();
        String publicId;

        FakeGateway(FirebaseAuth auth, String uid, String listing, int getStatus, int postStatus, String customPayload) {
            this.auth = auth; this.uid = uid; this.listing = listing;
            this.getStatus = getStatus; this.postStatus = postStatus; this.customPayload = customPayload;
        }

        CloudinaryPhotoRepository.ConnectionFactory factory() {
            return url -> {
                FakeConnection connection = new FakeConnection(url);
                connections.add(connection);
                return connection;
            };
        }

        final class FakeConnection extends HttpURLConnection {
            final ByteArrayOutputStream body = new ByteArrayOutputStream();
            int status;
            String payload;

            FakeConnection(URL url) { super(url); }
            @Override public void disconnect() {}
            @Override public boolean usingProxy() { return false; }
            @Override public void connect() {}
            @Override public OutputStream getOutputStream() { return body; }
            @Override public String getContentType() { return "application/json; charset=utf-8"; }

            @Override public int getResponseCode() {
                String[] parts = url.getPath().split("/");
                String hash = parts[parts.length - 1];
                publicId = "loopi/" + PROJECT + "/listing-images/" + uid + "/" + listing + "/" + hash;
                boolean post = "POST".equals(getRequestMethod());
                status = post ? postStatus : getStatus;
                if (!post && status == 404) payload = "{}";
                else if (customPayload != null) payload = customPayload;
                else payload = "{\"provider\":\"cloudinary\",\"cloudName\":\"py4nfxxx\",\"publicId\":\"" + publicId + "\",\"version\":123}";
                return status;
            }

            @Override public InputStream getInputStream() { return new ByteArrayInputStream(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
        }
    }
}
