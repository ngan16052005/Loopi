package com.campus.share.data;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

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

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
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
 * Opt-in check of deployed staging Auth, Rules, indexes and the Android repository.
 * Build with -PloopiTestBuildType=staging and run with loopiLiveStaging=true.
 * Only two disposable accounts and this run's listing are created. Named Firebase
 * apps and memory caches isolate the test from the user's default app session.
 */
@RunWith(AndroidJUnit4.class)
public class MarketplaceStagingIntegrationTest {
    private static final String PROJECT_ID = "loopi-staging";
    private static final String PACKAGE_NAME = "com.campus.share.staging";
    private static final String TAG = "LoopiStagingTest";
    private final List<Client> clients = new ArrayList<>();

    @Test
    public void twoAccountsCompleteListingLifecycleAgainstDeployedStaging() throws Throwable {
        Bundle arguments = InstrumentationRegistry.getArguments();
        assumeTrue("Real Firebase staging checks require explicit opt-in",
                "true".equals(arguments.getString("loopiLiveStaging")));

        // Check every target guard before initializing Auth or issuing any request.
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("Live checks may run only in the staging APK", PACKAGE_NAME, context.getPackageName());
        FirebaseOptions options = FirebaseOptions.fromResource(context);
        assertNotNull("The staging APK must contain Firebase configuration", options);
        assertEquals("Never run these fixtures in production", PROJECT_ID, options.getProjectId());
        assertFalse("Do not combine live and local checks", arguments.containsKey("loopiLocalMarketplace"));
        for (String key : arguments.keySet()) {
            assertFalse("Emulator arguments are not allowed in live checks: " + key,
                    key.toLowerCase(Locale.ROOT).contains("emulator"));
        }
        assertTrue("Remove FIREBASE_AUTH_EMULATOR_HOST before live checks",
                isEmpty(System.getenv("FIREBASE_AUTH_EMULATOR_HOST")));
        assertTrue("Remove FIRESTORE_EMULATOR_HOST before live checks",
                isEmpty(System.getenv("FIRESTORE_EMULATOR_HOST")));

        Throwable failure = null;
        try {
            Client seller = createClient(context, options, "seller");
            Client buyer = createClient(context, options, "buyer");
            assertFalse(seller.fixtureUid.equals(buyer.fixtureUid));
            verifyListingLifecycle(seller, buyer);
        } catch (Throwable error) {
            failure = error;
        } finally {
            Throwable cleanupFailure = cleanUpFixtures();
            if (failure == null) failure = cleanupFailure;
            else if (cleanupFailure != null) failure.addSuppressed(cleanupFailure);
        }
        if (failure != null) throw failure;
    }

    private void verifyListingLifecycle(Client seller, Client buyer) throws Exception {
        String id = "loopi-staging-qa-" + UUID.randomUUID();
        seller.ownedIds.add(id);
        Log.i(TAG, "Staging fixture listing: " + id);
        PostItem ownerCopy = new PostItem(id, "Loopi QA - máy ảnh thử nghiệm",
                "Tin kiểm thử tự động, sẽ được xóa sau khi hoàn tất.", "1.250.000 đ", "",
                "Hà Nội", "Vừa đăng", "Còn hàng", 0xFF2E7D32, R.drawable.ic_cat_secondhand,
                PostItem.PostType.DO_CU, "0900000000", "Loopi QA", true,
                Collections.singletonList("file:///loopi-staging-qa/private-photo.jpg"), 0.5f);
        assertEquals(id, await(seller.repository.createListing(ownerCopy, seller.fixtureUid)));
        ownerCopy.markCloudBacked(seller.fixtureUid);

        DocumentSnapshot created = await(buyer.database.collection("listings").document(id).get(Source.SERVER));
        assertEquals(seller.fixtureUid, created.getString("sellerUid"));
        assertNotNull(created.getData());
        assertEquals(10, created.getData().size());
        assertFalse(created.contains("contactPhone"));
        assertFalse(created.contains("imageUris"));
        assertNotNull(created.getTimestamp("createdAt"));

        // Both repository queries need their real deployed composite indexes.
        assertTrue(find(await(seller.repository.loadOwnedListings(seller.fixtureUid)), id).isOwnedByCurrentUser());
        PostItem buyerView = find(await(buyer.repository.loadActiveListings()), id);
        assertFalse(buyerView.isOwnedByCurrentUser());
        assertTrue(buyerView.getContactPhone().isEmpty());
        assertTrue(buyerView.getImageUris().isEmpty());
        List<String> savedIds = Arrays.asList(id, id);
        List<PostItem> saved = await(buyer.repository.loadByIds(savedIds));
        assertEquals(1, saved.size());
        assertEquals(id, saved.get(0).getId());
        assertTrue(saved.get(0).getContactPhone().isEmpty());
        assertTrue(saved.get(0).getImageUris().isEmpty());

        assertPermissionDenied(buyer.repository.updateListing(buyerView));
        assertPermissionDenied(buyer.repository.updateStatus(id, "SOLD"));
        assertPermissionDenied(buyer.repository.deleteListing(id));

        ownerCopy.updateListing("Loopi QA - máy ảnh đã cập nhật", "Đã cập nhật nội dung kiểm thử.",
                "900.000 đ", "", "Đà Nẵng", PostItem.PostType.DO_CU, "0900000000", "Loopi QA",
                R.drawable.ic_cat_secondhand, Collections.singletonList("file:///loopi-staging-qa/private-photo.jpg"));
        await(seller.repository.updateListing(ownerCopy));
        PostItem edited = find(await(buyer.repository.loadActiveListings()), id);
        assertEquals("Loopi QA - máy ảnh đã cập nhật", edited.getTitle());
        assertEquals("Đã cập nhật nội dung kiểm thử.", edited.getDescription());
        assertEquals("900.000 đ", edited.getPrice());
        assertEquals("Đà Nẵng", edited.getLocation());
        assertTrue(edited.getContactPhone().isEmpty());
        assertTrue(edited.getImageUris().isEmpty());

        await(seller.repository.updateStatus(id, "SOLD"));
        assertFalse(contains(await(buyer.repository.loadActiveListings()), id));
        assertTrue(await(buyer.repository.loadByIds(savedIds)).isEmpty());
        PostItem sold = find(await(seller.repository.loadOwnedListings(seller.fixtureUid)), id);
        assertTrue(sold.isOwnedByCurrentUser());
        assertEquals("Đã bán / Đã pass", sold.getStatusTag());
        assertPermissionDenied(buyer.database.collection("listings").document(id).get(Source.SERVER));

        await(seller.repository.deleteListing(id));
        assertFalse(contains(await(seller.repository.loadOwnedListings(seller.fixtureUid)), id));
        assertTrue(await(buyer.repository.loadByIds(savedIds)).isEmpty());
        assertFalse(await(seller.database.collection("listings").document(id).get(Source.SERVER)).exists());
    }

    private Client createClient(Context context, FirebaseOptions options, String label) throws Exception {
        String unique = UUID.randomUUID().toString().replace("-", "");
        FirebaseApp app = FirebaseApp.initializeApp(context, options, "loopi-staging-qa-" + label + "-" + unique);
        FirebaseAuth auth = FirebaseAuth.getInstance(app);
        FirebaseFirestore database = FirebaseFirestore.getInstance(app);
        database.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build());
        Client client = new Client(app, auth, database, "loopi-staging-qa-" + label + "-" + unique + "@example.invalid");
        clients.add(client);
        assertEquals(PROJECT_ID, app.getOptions().getProjectId());
        assertEquals("firestore.googleapis.com", database.getFirestoreSettings().getHost());
        assertTrue(database.getFirestoreSettings().isSslEnabled());
        assertTrue("A new isolated app must not contain a previous session", auth.getCurrentUser() == null);
        FirebaseUser user = await(auth.createUserWithEmailAndPassword(client.email, "Loopi7!" + unique)).getUser();
        assertNotNull(user);
        client.fixtureUid = user.getUid();
        Log.i(TAG, "Staging fixture " + label + " UID: " + client.fixtureUid);
        return client;
    }

    /** Try all fixtures even if one operation fails; never enumerate or bulk-delete data. */
    private Throwable cleanUpFixtures() {
        Throwable failure = null;
        for (Client client : clients) {
            FirebaseUser user = client.auth.getCurrentUser();
            boolean fixtureAccount = user != null && client.email.equals(user.getEmail())
                    && (client.fixtureUid == null || client.fixtureUid.equals(user.getUid()));
            if (user != null && !fixtureAccount) {
                failure = addFailure(failure, new AssertionError("Refusing cleanup of an unexpected account in " + client.app.getName()));
            }
            if (fixtureAccount) {
                for (String id : client.ownedIds) {
                    try {
                        DocumentSnapshot snapshot = await(client.database.collection("listings").document(id).get(Source.SERVER));
                        if (snapshot.exists()) {
                            assertEquals("Only this fixture owner's listing may be deleted", user.getUid(), snapshot.getString("sellerUid"));
                            await(client.repository.deleteListing(id));
                        }
                    } catch (Throwable error) {
                        failure = addFailure(failure, new AssertionError("Could not clean staging listing " + id, error));
                    }
                }
                try {
                    await(user.delete());
                    Log.i(TAG, "Deleted staging fixture UID: " + user.getUid());
                } catch (Throwable error) {
                    failure = addFailure(failure, new AssertionError("Could not clean staging UID " + user.getUid(), error));
                }
            }
            try {
                client.auth.signOut();
                await(client.database.terminate());
            } catch (Throwable error) {
                failure = addFailure(failure, error);
            }
            try {
                client.app.delete();
            } catch (Throwable error) {
                failure = addFailure(failure, error);
            }
        }
        return failure;
    }

    private static Throwable addFailure(Throwable first, Throwable next) {
        if (first == null) return next;
        first.addSuppressed(next);
        return first;
    }

    private static boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static PostItem find(List<PostItem> posts, String id) {
        for (PostItem post : posts) if (id.equals(post.getId())) return post;
        throw new AssertionError("Expected staging fixture in query result: " + id);
    }

    private static boolean contains(List<PostItem> posts, String id) {
        for (PostItem post : posts) if (id.equals(post.getId())) return true;
        return false;
    }

    private static void assertPermissionDenied(Task<?> task) throws Exception {
        try {
            await(task);
            fail("Deployed Rules must reject another account's operation");
        } catch (ExecutionException error) {
            assertTrue("Expected a Firestore Rules rejection", error.getCause() instanceof FirebaseFirestoreException);
            assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED,
                    ((FirebaseFirestoreException) error.getCause()).getCode());
        }
    }

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 45, TimeUnit.SECONDS);
    }

    private static final class Client {
        final FirebaseApp app;
        final FirebaseAuth auth;
        final FirebaseFirestore database;
        final MarketplaceListingRepository repository;
        final String email;
        final List<String> ownedIds = new ArrayList<>();
        String fixtureUid;

        Client(FirebaseApp app, FirebaseAuth auth, FirebaseFirestore database, String email) {
            this.app = app;
            this.auth = auth;
            this.database = database;
            this.repository = new MarketplaceListingRepository(database);
            this.email = email;
        }
    }
}
