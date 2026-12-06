package com.campus.share.data;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.campus.share.model.UserProfile;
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
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Private-profile SDK checks use isolated Firebase apps and disposable local emulator data only. */
@RunWith(AndroidJUnit4.class)
public class UserProfileEmulatorIntegrationTest {
    private static final String PROJECT_ID = "demo-loopi-rules";
    private static final String HOST = "127.0.0.1";
    private final List<Client> clients = new ArrayList<>();
    private Client accountA;
    private Client accountB;

    @Before
    public void useOnlyExplicitLocalEmulators() throws Exception {
        assumeTrue("Private-profile emulator integration is opt-in",
                "true".equals(InstrumentationRegistry.getArguments().getString("loopiLocalMarketplace")));
        assertEquals(HOST, InstrumentationRegistry.getArguments().getString("loopiEmulatorHost", HOST));
        accountA = createClient("profile-a");
        accountB = createClient("profile-b");
        assertNotEquals(accountA.uid, accountB.uid);
    }

    @Test
    public void profilesBelongToUidAndAreNeverVisibleToOtherAccounts() throws Exception {
        assertNull(await(accountA.repository.load(accountA.uid)));
        UserProfile saved = await(accountA.repository.save(accountA.uid,
                profile("Người bán A", "090 123 45 67", 0)));
        assertEquals(1, saved.getRevision());
        assertEquals("0901234567", saved.getPhone());
        DocumentSnapshot stored = snapshot(accountA);
        assertEquals(new HashSet<>(Arrays.asList("displayName", "contactEmail", "phone", "address",
                "city", "revision", "createdAt", "updatedAt")), stored.getData().keySet());
        assertNotNull(stored.getTimestamp("createdAt"));
        assertEquals(stored.getTimestamp("createdAt"), stored.getTimestamp("updatedAt"));
        assertNull("B must not receive A's cached profile", await(accountB.repository.load(accountB.uid)));
        assertFailure(accountB.repository.load(accountA.uid));
        assertFailure(accountB.repository.save(accountA.uid, profile("Ghi sai tài khoản", "", 1)));
        assertFirestoreCode(accountB.database.collection("userProfiles").document(accountA.uid).get(Source.SERVER),
                FirebaseFirestoreException.Code.PERMISSION_DENIED);
        assertFirestoreCode(accountB.database.collection("userProfiles").document(accountA.uid)
                .update("displayName", "Ghi trái phép"), FirebaseFirestoreException.Code.PERMISSION_DENIED);
        assertFirestoreCode(accountA.database.collection("userProfiles").get(Source.SERVER),
                FirebaseFirestoreException.Code.PERMISSION_DENIED);
        assertFirestoreCode(accountA.database.collection("userProfiles").document(accountA.uid).delete(),
                FirebaseFirestoreException.Code.PERMISSION_DENIED);
        await(accountB.repository.save(accountB.uid, profile("Người mua B", "", 0)));
        assertEquals("Người bán A", await(accountA.repository.load(accountA.uid)).getDisplayName());
        assertEquals("Người mua B", await(accountB.repository.load(accountB.uid)).getDisplayName());

        // Session changes inside one Firebase app may not expose an earlier user's profile.
        accountA.auth.signOut();
        await(accountA.auth.signInWithEmailAndPassword(accountB.email, accountB.password));
        assertFailure(accountA.repository.load(accountA.uid));
        assertFailure(accountA.repository.save(accountA.uid, profile("Tên không được lưu", "", 1)));
        assertEquals("Người mua B", await(accountA.repository.load(accountB.uid)).getDisplayName());
        accountA.auth.signOut();
        assertFailure(accountA.repository.load(accountB.uid));
        assertFirestoreCode(accountA.database.collection("userProfiles").document(accountB.uid).get(Source.SERVER),
                FirebaseFirestoreException.Code.PERMISSION_DENIED);
    }

    @Test
    public void staleRevisionAndConcurrentEditsCannotOverwriteEachOther() throws Exception {
        await(accountA.repository.save(accountA.uid, profile("Bản ban đầu", "", 0)));
        DocumentSnapshot initial = snapshot(accountA);
        UserProfile firstRead = await(accountA.repository.load(accountA.uid));
        UserProfile secondRead = await(accountA.repository.load(accountA.uid));
        UserProfile updated = await(accountA.repository.save(accountA.uid,
                profile("Bản sửa trên thiết bị một", "", firstRead.getRevision())));
        assertEquals(2, updated.getRevision());
        Exception stale = assertFailure(accountA.repository.save(accountA.uid,
                profile("Bản sửa cũ không được đè", "", secondRead.getRevision())));
        assertTrue(UserProfileRepository.isConflict(stale));
        assertEquals("Bản sửa trên thiết bị một", await(accountA.repository.load(accountA.uid)).getDisplayName());
        assertEquals(initial.getTimestamp("createdAt"), snapshot(accountA).getTimestamp("createdAt"));

        Task<UserProfile> left = accountA.repository.save(accountA.uid, profile("Sửa đồng thời A", "", 2));
        Task<UserProfile> right = accountA.repository.save(accountA.uid, profile("Sửa đồng thời B", "", 2));
        await(Tasks.whenAllComplete(left, right));
        assertTrue("Exactly one optimistic write may commit", left.isSuccessful() ^ right.isSuccessful());
        Exception concurrentFailure = left.isSuccessful() ? right.getException() : left.getException();
        assertTrue("Concurrent loser must report a conflict: " + concurrentFailure,
                UserProfileRepository.isConflict(concurrentFailure));
        UserProfile finalProfile = await(accountA.repository.load(accountA.uid));
        assertEquals(3, finalProfile.getRevision());
        assertEquals(left.isSuccessful() ? "Sửa đồng thời A" : "Sửa đồng thời B", finalProfile.getDisplayName());
    }

    @Test
    public void offlineFailureKeepsServerProfileAndDoesNotQueueALateWrite() throws Exception {
        await(accountA.repository.save(accountA.uid, profile("Tên đã lưu", "", 0)));
        await(accountA.repository.load(accountA.uid));
        await(accountA.database.disableNetwork());
        try {
            assertFirestoreCode(accountA.repository.load(accountA.uid), FirebaseFirestoreException.Code.UNAVAILABLE);
            assertFirestoreCode(accountA.repository.save(accountA.uid, profile("Tên chưa lưu", "", 1)),
                    FirebaseFirestoreException.Code.UNAVAILABLE);
        } finally {
            await(accountA.database.enableNetwork());
        }
        await(accountA.database.waitForPendingWrites());
        UserProfile unchanged = await(accountA.repository.load(accountA.uid));
        assertEquals("Tên đã lưu", unchanged.getDisplayName());
        assertEquals(1, unchanged.getRevision());
        UserProfile retry = await(accountA.repository.save(accountA.uid, profile("Tên thử lại", "", 1)));
        assertEquals(2, retry.getRevision());
    }

    @Test
    public void malformedInputsDoNotCreateOrMutatePrivateDocuments() throws Exception {
        List<UserProfile> invalid = Arrays.asList(
                profile(" ", "", 0), profile("Tên hợp lệ", "123", 0),
                new UserProfile("Tên hợp lệ", "khong-phai-email", "", "", "", 0),
                new UserProfile("Tên hợp lệ", "", "", "", "ắ".repeat(161), 0),
                profile("Tên hợp lệ", "", -1));
        for (UserProfile draft : invalid) assertFailure(accountA.repository.save(accountA.uid, draft));
        assertNull(await(accountA.repository.load(accountA.uid)));
        await(accountA.repository.save(accountA.uid, profile("Tên thật", "", 0)));
        assertFailure(accountA.repository.save(accountA.uid, profile("", "", 1)));
        assertEquals("Tên thật", await(accountA.repository.load(accountA.uid)).getDisplayName());
        assertEquals(1, await(accountA.repository.load(accountA.uid)).getRevision());
    }

    @After
    public void closeOnlyNamedTestAppsAndAccounts() throws Exception {
        Exception failure = null;
        for (Client client : clients) {
            try {
                await(client.database.enableNetwork());
                // Restore only this named fixture session before deleting its own test Auth user.
                FirebaseUser user = client.auth.getCurrentUser();
                if (user == null || !client.uid.equals(user.getUid())) {
                    await(client.auth.signInWithEmailAndPassword(client.email, client.password));
                    user = client.auth.getCurrentUser();
                }
                assertNotNull(user);
                assertEquals(client.uid, user.getUid());
                // Private-profile deletion is intentionally denied to clients. Documents stay only
                // inside this disposable local emulator and disappear when the runner stops it.
                await(user.delete());
                client.auth.signOut();
            } catch (Exception error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            } finally {
                try {
                    await(client.database.terminate());
                } catch (Exception error) {
                    if (failure == null) failure = error;
                    else failure.addSuppressed(error);
                }
                client.app.delete();
            }
        }
        if (failure != null) throw failure;
    }

    private Client createClient(String label) throws Exception {
        String unique = UUID.randomUUID().toString().replace("-", "");
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        FirebaseOptions options = new FirebaseOptions.Builder().setProjectId(PROJECT_ID)
                .setApplicationId("1:1234567890:android:0000000000000000000000")
                .setApiKey("AIzaSy" + unique + "0").build();
        FirebaseApp app = FirebaseApp.initializeApp(context, options, "loopi-local-" + label + "-" + unique);
        FirebaseAuth auth = FirebaseAuth.getInstance(app);
        auth.useEmulator(HOST, 9099);
        FirebaseFirestore database = FirebaseFirestore.getInstance(app);
        database.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build());
        database.useEmulator(HOST, 8080);
        assertEquals(PROJECT_ID, app.getOptions().getProjectId());
        String email = label + "-" + unique + "@example.invalid";
        String password = "Loopi7!" + unique;
        try {
            await(auth.createUserWithEmailAndPassword(email, password));
            assertNotNull(auth.getCurrentUser());
            Client client = new Client(app, auth, database, email, password, auth.getCurrentUser().getUid());
            clients.add(client);
            return client;
        } catch (Exception | AssertionError failure) {
            // This fixture has not reached the @After cleanup list yet.
            try {
                FirebaseUser createdUser = auth.getCurrentUser();
                if (createdUser != null) await(createdUser.delete());
            } catch (Exception cleanupError) {
                failure.addSuppressed(cleanupError);
            }
            try {
                auth.signOut();
            } catch (Exception cleanupError) {
                failure.addSuppressed(cleanupError);
            }
            try {
                await(database.terminate());
            } catch (Exception cleanupError) {
                failure.addSuppressed(cleanupError);
            }
            try {
                app.delete();
            } catch (Exception cleanupError) {
                failure.addSuppressed(cleanupError);
            }
            throw failure;
        }
    }

    private static UserProfile profile(String name, String phone, long revision) {
        return new UserProfile(name, "contact@example.com", phone, "Địa chỉ riêng", "Hà Nội", revision);
    }

    private static DocumentSnapshot snapshot(Client client) throws Exception {
        return await(client.database.collection("userProfiles").document(client.uid).get(Source.SERVER));
    }

    private static Exception assertFailure(Task<?> task) throws Exception {
        try {
            await(task);
            fail("The invalid or unauthorized profile operation must fail.");
            return null;
        } catch (ExecutionException error) {
            assertTrue(error.getCause() instanceof Exception);
            return (Exception) error.getCause();
        }
    }

    private static void assertFirestoreCode(Task<?> task, FirebaseFirestoreException.Code code) throws Exception {
        Exception failure = assertFailure(task);
        assertTrue("Expected a Firestore failure but got " + failure, failure instanceof FirebaseFirestoreException);
        assertEquals(code, ((FirebaseFirestoreException) failure).getCode());
    }

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 35, TimeUnit.SECONDS);
    }

    private static final class Client {
        final FirebaseApp app;
        final FirebaseAuth auth;
        final FirebaseFirestore database;
        final UserProfileRepository repository;
        final String email;
        final String password;
        final String uid;
        Client(FirebaseApp app, FirebaseAuth auth, FirebaseFirestore database,
               String email, String password, String uid) {
            this.app = app;
            this.auth = auth;
            this.database = database;
            this.repository = new UserProfileRepository(database);
            this.email = email;
            this.password = password;
            this.uid = uid;
        }
    }
}
