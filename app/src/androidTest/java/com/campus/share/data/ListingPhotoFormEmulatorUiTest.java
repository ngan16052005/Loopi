package com.campus.share.data;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Base64;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.campus.share.FeatureUiTestSupport;
import com.campus.share.R;
import com.campus.share.model.NotificationEntry;
import com.campus.share.model.PostItem;
import com.campus.share.utils.ContentModerationFilter;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.MemoryCacheSettings;
import com.google.firebase.firestore.Source;
import com.google.firebase.storage.FirebaseStorage;
import com.google.gson.Gson;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Real cover/remove/recreation/publish form flow, using only a named local emulator account. */
@RunWith(AndroidJUnit4.class)
public class ListingPhotoFormEmulatorUiTest {
    private static final String PROJECT = "demo-loopi-rules";
    private static final String FIXTURE = "com.campus.share.ui.post.CreatePostEmulatorFixtureActivity";

    @Test
    public void coverRemovalAndRotationPublishOrderedPhotosToServer() throws Exception {
        assumeTrue("Photo form integration is opt-in",
                "true".equals(InstrumentationRegistry.getArguments().getString("loopiLocalMarketplace")));
        assertEquals("127.0.0.1", InstrumentationRegistry.getArguments().getString("loopiEmulatorHost"));
        Context context = FeatureUiTestSupport.context();
        assertEquals("com.campus.share", context.getPackageName());
        FirebaseUser defaultUser = FirebaseAuth.getInstance().getCurrentUser();
        String defaultUid = defaultUser == null ? null : defaultUser.getUid();
        String defaultEmail = defaultUser == null ? null : defaultUser.getEmail();
        String unique = UUID.randomUUID().toString().replace("-", "");
        FirebaseOptions options = new FirebaseOptions.Builder().setProjectId(PROJECT)
                .setApplicationId("1:1234567890:android:0000000000000000000000")
                .setStorageBucket("demo-loopi-rules.appspot.com").setApiKey("AIzaSy" + unique + "0").build();
        FirebaseApp app = FirebaseApp.initializeApp(context, options, "loopi-listing-photo-form-" + unique);
        FirebaseAuth auth = FirebaseAuth.getInstance(app);
        auth.useEmulator("127.0.0.1", 9099);
        FirebaseFirestore database = FirebaseFirestore.getInstance(app);
        database.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build());
        database.useEmulator("127.0.0.1", 8080);
        FirebaseStorage storage = FirebaseStorage.getInstance(app);
        storage.useEmulator("127.0.0.1", 9199);
        String id = "listing_photo_form_" + unique;
        String title = "Máy ảnh kiểm thử cùng ảnh thật " + unique.substring(0, 8);
        String spamGuardPrefs = "loopi_publish_spam_guard";
        Map<String, ?> priorSpamGuard = context.getSharedPreferences(spamGuardPrefs, Context.MODE_PRIVATE).getAll();
        String uid = null;
        String draftName = null;
        Activity activity = null;
        Class<?> fixture = null;
        List<File> files = new ArrayList<>();
        List<String> uploadedPaths = new ArrayList<>();
        try {
            await(auth.createUserWithEmailAndPassword("photo-form-" + unique + "@example.invalid", "Loopi7!" + unique));
            uid = auth.getCurrentUser().getUid();
            String scope = PROJECT + ":" + uid;
            draftName = "post_draft_v1_" + Base64.encodeToString(scope.getBytes(StandardCharsets.UTF_8),
                    Base64.NO_WRAP | Base64.URL_SAFE);
            for (int color : Arrays.asList(Color.RED, Color.GREEN, Color.BLUE)) {
                File file = new File(context.getFilesDir(), "photo-form-" + unique + "-" + files.size() + ".jpg");
                files.add(file);
                Bitmap image = Bitmap.createBitmap(180, 120, Bitmap.Config.ARGB_8888);
                try (FileOutputStream output = new FileOutputStream(file)) {
                    image.eraseColor(color);
                    assertTrue(image.compress(Bitmap.CompressFormat.JPEG, 90, output));
                } finally { image.recycle(); }
            }
            List<String> uris = new ArrayList<>();
            for (File file : files) uris.add(Uri.fromFile(file).toString());
            assertTrue(context.getSharedPreferences(draftName, Context.MODE_PRIVATE).edit()
                    .putString("type", "DO_CU").putString("title", title)
                    .putString("description", "Tin thử dùng ảnh sản phẩm từ Firebase Emulator.")
                    .putString("price", "1250000").putString("location", "Đà Nẵng")
                    .putString("name", "Người bán kiểm thử").putString("phone", "0901234567")
                    .putString("images", new org.json.JSONArray(uris).toString())
                    .putString("cloud_listing_uid", uid).putString("cloud_listing_id", id).commit());
            fixture = Class.forName(FIXTURE, true, context.getClassLoader());
            fixture.getField("namedAppName").set(null, app.getName());
            fixture.getField("storageEmulatorConfigured").setBoolean(null, true);
            activity = FeatureUiTestSupport.open(new Intent().setClassName(context, FIXTURE));
            Activity initial = activity;
            FeatureUiTestSupport.instrumentation().runOnMainSync(() -> thumbnails(initial).getChildAt(1).performClick());
            onView(withText(R.string.post_photo_make_cover)).inRoot(isDialog()).perform(click());
            FeatureUiTestSupport.instrumentation().runOnMainSync(() -> thumbnails(initial).getChildAt(2).performClick());
            onView(withText(R.string.post_photo_remove)).inRoot(isDialog()).perform(click());
            assertEquals(2, thumbnails(activity).getChildCount());
            FeatureUiTestSupport.capture("listing-photo-form");
            activity = FeatureUiTestSupport.recreate(activity);
            assertEquals("Selected photos and cover must survive recreation", 2, thumbnails(activity).getChildCount());
            Activity recreated = activity;
            byte[] coverBytes = java.nio.file.Files.readAllBytes(files.get(1).toPath());
            assertTrue("Temporarily remove only the fixture cover file", files.get(1).delete());
            FeatureUiTestSupport.instrumentation().runOnMainSync(() -> recreated.findViewById(R.id.btnSubmitPost).performClick());
            onView(withText("Đăng tin")).inRoot(isDialog()).perform(click());
            long failureDeadline = SystemClock.elapsedRealtime() + 20000;
            AtomicBoolean failed = new AtomicBoolean();
            do {
                FeatureUiTestSupport.instrumentation().runOnMainSync(() -> {
                    String message = ((TextView) recreated.findViewById(R.id.tvPostUploadStatus)).getText().toString();
                    failed.set(!recreated.isFinishing() && recreated.findViewById(R.id.btnSubmitPost).isEnabled()
                            && message.contains("Bản nháp được giữ lại"));
                });
                if (failed.get()) break;
                Thread.sleep(100);
            } while (SystemClock.elapsedRealtime() < failureDeadline);
            assertTrue("A missing source photo must show an error and restore an editable form", failed.get());
            assertEquals("Failed upload preserves selected photos", 2, thumbnails(recreated).getChildCount());
            assertEquals(title, context.getSharedPreferences(draftName, Context.MODE_PRIVATE)
                    .getString("title", ""));
            assertFalse("An upload failure must not publish an incomplete listing",
                    await(database.collection("listings").document(id).get(Source.SERVER)).exists());
            assertFalse("An upload failure must not mark the listing as already published",
                    ContentModerationFilter.isRapidDuplicateListing(context, title, System.currentTimeMillis()));
            try (FileOutputStream output = new FileOutputStream(files.get(1))) { output.write(coverBytes); }
            FeatureUiTestSupport.instrumentation().runOnMainSync(() -> recreated.findViewById(R.id.btnSubmitPost).performClick());
            onView(withText("Đăng tin")).inRoot(isDialog()).perform(click());
            long deadline = SystemClock.elapsedRealtime() + 45000;
            AtomicBoolean finished = new AtomicBoolean();
            do {
                FeatureUiTestSupport.instrumentation().runOnMainSync(() -> finished.set(recreated.isFinishing()));
                if (finished.get()) break;
                Thread.sleep(100);
            } while (SystemClock.elapsedRealtime() < deadline);
            if (!finished.get()) {
                String message = ((TextView) recreated.findViewById(R.id.tvPostUploadStatus)).getText().toString();
                fail("Form must finish only after cloud images and listing succeed: " + message);
            }
            DocumentSnapshot saved = await(database.collection("listings").document(id).get(Source.SERVER));
            assertTrue(saved.exists());
            assertEquals(uid, saved.getString("sellerUid"));
            assertEquals(title, saved.getString("title"));
            assertTrue("Successful publishing still records the duplicate guard",
                    ContentModerationFilter.isRapidDuplicateListing(context, title, System.currentTimeMillis()));
            @SuppressWarnings("unchecked") List<String> paths = (List<String>) saved.get("imagePaths");
            assertNotNull(paths);
            uploadedPaths.addAll(paths);
            assertEquals(2, paths.size());
            assertPhotoColor(storage, paths.get(0), Color.GREEN);
            assertPhotoColor(storage, paths.get(1), Color.RED);
            // The named fixture must stay invisible to the default app's account-filtered feed.
            assertNull(MockDataRepository.findPostById(id));
            PostItem[] stored = new Gson().fromJson(context.getSharedPreferences(
                    "campus_share_data_prefs_v5", Context.MODE_PRIVATE)
                    .getString("key_second_hand_list", "[]"), PostItem[].class);
            PostItem local = null;
            for (PostItem candidate : stored) if (id.equals(candidate.getId())) local = candidate;
            assertNotNull(local);
            assertEquals(paths, local.getCloudImagePaths());
            assertTrue("Successful post clears only its scoped draft",
                    context.getSharedPreferences(draftName, Context.MODE_PRIVATE).getAll().isEmpty());
        } finally {
            FeatureUiTestSupport.close(activity);
            if (activity != null) {
                Activity closing = activity;
                long closeDeadline = SystemClock.elapsedRealtime() + 5000;
                AtomicBoolean destroyed = new AtomicBoolean();
                do {
                    FeatureUiTestSupport.instrumentation().runOnMainSync(() -> destroyed.set(closing.isDestroyed()));
                    if (destroyed.get()) break;
                    Thread.sleep(50);
                } while (SystemClock.elapsedRealtime() < closeDeadline);
            }
            if (fixture != null) {
                fixture.getField("namedAppName").set(null, null);
                fixture.getField("storageEmulatorConfigured").setBoolean(null, false);
            }
            try {
                if (uid != null && auth.getCurrentUser() != null && uid.equals(auth.getCurrentUser().getUid())) {
                    DocumentSnapshot remaining = await(database.collection("listings").document(id).get(Source.SERVER));
                    if (remaining.exists()) await(database.collection("listings").document(id).delete());
                    for (String path : uploadedPaths) await(storage.getReference(path).delete());
                    await(auth.getCurrentUser().delete());
                    auth.signOut();
                }
            } finally {
                FeatureUiTestSupport.instrumentation().runOnMainSync(() -> MockDataRepository.deletePost(id));
                List<NotificationEntry> notifications = NotificationCenterStore.getAll(context);
                if (notifications.removeIf(entry -> id.equals(entry.getPostId()))) {
                    context.getSharedPreferences("notification_center_v1", Context.MODE_PRIVATE).edit()
                            .putString("entries", new Gson().toJson(notifications)).commit();
                }
                if (draftName != null) context.deleteSharedPreferences(draftName);
                FeatureUiTestSupport.restorePreferences(spamGuardPrefs, priorSpamGuard);
                for (File file : files) assertTrue("Remove only this fixture's image files", !file.exists() || file.delete());
                await(database.terminate());
                app.delete();
                FirebaseUser currentDefault = FirebaseAuth.getInstance().getCurrentUser();
                assertEquals(defaultUid, currentDefault == null ? null : currentDefault.getUid());
                assertEquals(defaultEmail, currentDefault == null ? null : currentDefault.getEmail());
            }
        }
    }

    private static LinearLayout thumbnails(Activity activity) {
        return activity.findViewById(R.id.layoutPostPhotoThumbnails);
    }

    private static void assertPhotoColor(FirebaseStorage storage, String path, int expected) throws Exception {
        byte[] bytes = await(storage.getReference(path).getBytes(2L * 1024 * 1024));
        Bitmap image = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        assertNotNull(image);
        try {
            int actual = image.getPixel(image.getWidth() / 2, image.getHeight() / 2);
            assertTrue(Math.abs(Color.red(expected) - Color.red(actual)) < 12);
            assertTrue(Math.abs(Color.green(expected) - Color.green(actual)) < 12);
            assertTrue(Math.abs(Color.blue(expected) - Color.blue(actual)) < 12);
        } finally { image.recycle(); }
    }

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 35, TimeUnit.SECONDS);
    }
}
