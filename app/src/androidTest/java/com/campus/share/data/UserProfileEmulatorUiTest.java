package com.campus.share.data;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Base64;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.campus.share.FeatureUiTestSupport;
import com.campus.share.R;
import com.campus.share.model.UserProfile;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.UserProfileChangeRequest;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.MemoryCacheSettings;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Real profile screen and repository with a named Auth/Firestore emulator app only. */
@RunWith(AndroidJUnit4.class)
public class UserProfileEmulatorUiTest {
    private static final String PROJECT_ID = "demo-loopi-rules";
    private static final String FIXTURE = "com.campus.share.ui.profile.ProfileEmulatorFixtureActivity";
    private static final String ACCOUNT_FIXTURE = "com.campus.share.ui.auth.AccountStatusEmulatorFixtureActivity";
    private FirebaseApp app;
    private FirebaseAuth auth;
    private FirebaseFirestore database;
    private UserProfileRepository repository;
    private Activity activity;
    private Activity accountActivity;
    private Class<?> fixtureClass;
    private Class<?> accountFixtureClass;
    private String email;
    private String uid;
    private String defaultUid;
    private String defaultEmail;
    private boolean defaultRecorded;

    @Before
    public void requireNamedLocalEmulators() throws Exception {
        assumeTrue("Signed profile UI emulator tests are opt-in",
                "true".equals(InstrumentationRegistry.getArguments().getString("loopiLocalMarketplace")));
        assertEquals("127.0.0.1", InstrumentationRegistry.getArguments().getString("loopiEmulatorHost"));
        Context context = FeatureUiTestSupport.context();
        assertEquals("com.campus.share", context.getPackageName());
        FirebaseUser defaultUser = FirebaseAuth.getInstance().getCurrentUser();
        defaultUid = defaultUser == null ? null : defaultUser.getUid();
        defaultEmail = defaultUser == null ? null : defaultUser.getEmail();
        defaultRecorded = true;
        String unique = UUID.randomUUID().toString().replace("-", "");
        FirebaseOptions options = new FirebaseOptions.Builder().setProjectId(PROJECT_ID)
                .setApplicationId("1:1234567890:android:0000000000000000000000")
                .setApiKey("AIzaSy" + unique + "0").build();
        app = FirebaseApp.initializeApp(context, options, "loopi-profile-ui-" + unique);
        auth = FirebaseAuth.getInstance(app);
        auth.useEmulator("127.0.0.1", 9099);
        database = FirebaseFirestore.getInstance(app);
        database.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build());
        database.useEmulator("127.0.0.1", 8080);
        repository = new UserProfileRepository(database);
        email = "profile-ui-" + unique + "@example.invalid";
        await(auth.createUserWithEmailAndPassword(email, "Loopi7!" + unique));
        assertNotNull(auth.getCurrentUser());
        uid = auth.getCurrentUser().getUid();
        await(auth.getCurrentUser().updateProfile(new UserProfileChangeRequest.Builder()
                .setDisplayName("Tên từ tài khoản đăng nhập").build()));
        // Reflection keeps this opt-in class compilable for staging, where the fixture is absent.
        fixtureClass = Class.forName(FIXTURE, true, context.getClassLoader());
        fixtureClass.getField("namedAppName").set(null, app.getName());
        fixtureClass.getField("authEmailBeforeStart").set(null, null);
        accountFixtureClass = Class.forName(ACCOUNT_FIXTURE, true, context.getClassLoader());
        accountFixtureClass.getField("namedAppName").set(null, app.getName());
    }

    @Test
    public void missingProfileShowsAccountThenCreatesAndReopensSavedDetails() throws Exception {
        assertNull(await(repository.load(uid)));
        openProfile();
        assertImmediateAuthEmail();
        awaitUi("Missing profile must offer creation", () ->
                "Tạo hồ sơ".equals(text(R.id.btnSaveProfile)) && field(R.id.etAccountHolder).isEnabled());
        runOnUi(() -> {
            assertEquals(View.VISIBLE, activity.findViewById(R.id.tvProfileStatus).getVisibility());
            assertFalse(text(R.id.tvProfileStatus).trim().isEmpty());
            assertEquals(email, text(R.id.etProfileEmail));
            field(R.id.etAccountHolder).setText("Người bán mới");
            field(R.id.etProfileEmail).setText("contact@example.com");
            field(R.id.etPincode).setText("0901234567");
            field(R.id.etAddress).setText("Địa chỉ riêng mới");
            field(R.id.etCity).setText("Đà Nẵng");
            activity.findViewById(R.id.btnSaveProfile).performClick();
        });
        awaitUi("Successful creation must complete the screen", () -> activity.isFinishing());
        UserProfile saved = await(repository.load(uid));
        assertEquals(1, saved.getRevision());
        assertEquals("Người bán mới", saved.getDisplayName());
        closeProfile();
        openProfile();
        awaitUi("Saved server details must reappear", () ->
                field(R.id.etAccountHolder).isEnabled() && "Người bán mới".equals(text(R.id.etAccountHolder)));
        runOnUi(() -> assertForm("Người bán mới", "contact@example.com", "0901234567", "Địa chỉ riêng mới", "Đà Nẵng"));
        assertDefaultSessionUnchanged();
    }

    @Test
    public void serverProfileWinsAndRecreationKeepsAnIntentionallyEmptyContactEmail() throws Exception {
        await(repository.save(uid, serverProfile()));
        openProfile();
        assertImmediateAuthEmail();
        awaitServerProfile();
        runOnUi(() -> {
            assertForm("Tên đã lưu trên Loopi", "private@example.com", "0912345678", "Địa chỉ đã lưu", "Hà Nội");
            field(R.id.etAccountHolder).setText("Tên nháp sau xoay");
            field(R.id.etProfileEmail).setText("");
            field(R.id.etAddress).setText("Địa chỉ nháp sau xoay");
        });
        activity = FeatureUiTestSupport.recreate(activity);
        runOnUi(() -> {
            assertForm("Tên nháp sau xoay", "", "0912345678", "Địa chỉ nháp sau xoay", "Hà Nội");
            assertTrue(text(R.id.tvProfileAuthEmail).contains(email));
            activity.findViewById(R.id.btnSaveProfile).performClick();
        });
        awaitUi("Saving the retained draft must finish", () -> activity.isFinishing());
        UserProfile saved = await(repository.load(uid));
        assertEquals(2, saved.getRevision());
        assertEquals("", saved.getContactEmail());
        assertEquals("Tên nháp sau xoay", saved.getDisplayName());
        closeProfile();
        openProfile();
        awaitUi("Stored empty contact email must not become the login email", () ->
                field(R.id.etAccountHolder).isEnabled() && "Tên nháp sau xoay".equals(text(R.id.etAccountHolder)));
        runOnUi(() -> {
            assertEquals("", text(R.id.etProfileEmail));
            assertTrue(text(R.id.tvProfileAuthEmail).contains(email));
        });
        assertDefaultSessionUnchanged();
    }

    @Test
    public void failedLoadKeepsAuthIdentityAndRetryWithoutWritingAProfile() throws Exception {
        await(repository.save(uid, serverProfile()));
        await(database.disableNetwork());
        openProfile();
        assertImmediateAuthEmail();
        awaitUi("Offline loading must expose retry", () -> "Thử tải lại".equals(text(R.id.btnSaveProfile)));
        runOnUi(() -> {
            assertTrue(text(R.id.tvProfileAuthEmail).contains(email));
            assertEquals(View.VISIBLE, activity.findViewById(R.id.tvProfileAuthEmail).getVisibility());
            assertEquals(View.VISIBLE, activity.findViewById(R.id.tvProfileStatus).getVisibility());
            assertFalse(text(R.id.tvProfileStatus).trim().isEmpty());
            assertFalse(field(R.id.etAccountHolder).isEnabled());
            assertTrue(activity.findViewById(R.id.btnSaveProfile).isEnabled());
        });
        await(database.enableNetwork());
        await(database.waitForPendingWrites());
        assertEquals(1, await(repository.load(uid)).getRevision());
        runOnUi(() -> activity.findViewById(R.id.btnSaveProfile).performClick());
        awaitServerProfile();
        runOnUi(() -> assertForm("Tên đã lưu trên Loopi", "private@example.com", "0912345678", "Địa chỉ đã lưu", "Hà Nội"));
        assertEquals(1, await(repository.load(uid)).getRevision());
        assertDefaultSessionUnchanged();
    }

    @Test
    public void accountSummaryOpensMissingProfileAndShowsSavedDetailsAfterReturnAndRecreation() throws Exception {
        assertNull(await(repository.load(uid)));
        openAccountSummary();
        awaitAccountAction("Hoàn thiện hồ sơ");
        runOnUi(() -> {
            assertEquals(email, accountText(R.id.tvAccountEmail));
            assertFalse(accountText(R.id.tvAccountProfileSummary).trim().isEmpty());
        });
        openProfileFromAccountSummary();
        assertImmediateAuthEmail();
        awaitUi("Profile completion must open the new-profile form", () ->
                "Tạo hồ sơ".equals(text(R.id.btnSaveProfile)) && field(R.id.etAccountHolder).isEnabled());
        runOnUi(() -> {
            field(R.id.etAccountHolder).setText("Hồ sơ từ trang tài khoản");
            field(R.id.etCity).setText("Đà Nẵng");
            activity.findViewById(R.id.btnSaveProfile).performClick();
        });
        awaitUi("Successful profile completion must return to the account summary", () -> activity.isFinishing());
        awaitAccountAction("Chỉnh sửa hồ sơ");
        assertAccountSummary("Hồ sơ từ trang tài khoản", "Đà Nẵng");
        UserProfile saved = await(repository.load(uid));
        assertEquals(1, saved.getRevision());
        assertEquals("Hồ sơ từ trang tài khoản", saved.getDisplayName());
        closeProfile();
        accountActivity = FeatureUiTestSupport.recreate(accountActivity);
        awaitAccountAction("Chỉnh sửa hồ sơ");
        assertAccountSummary("Hồ sơ từ trang tài khoản", "Đà Nẵng");
        assertEquals(uid, auth.getCurrentUser().getUid());
        assertDefaultSessionUnchanged();
    }

    @Test
    public void accountSummaryRetainsSavedDetailsDuringOfflineRefreshAndRetryDoesNotWrite() throws Exception {
        await(repository.save(uid, serverProfile()));
        openAccountSummary();
        awaitAccountAction("Chỉnh sửa hồ sơ");
        assertAccountSummary("Tên đã lưu trên Loopi", "Hà Nội");
        await(database.disableNetwork());
        accountActivity = FeatureUiTestSupport.recreate(accountActivity);
        awaitAccountAction("Thử tải hồ sơ");
        assertAccountSummary("Tên đã lưu trên Loopi", "Hà Nội");
        runOnUi(() -> assertEquals(email, accountText(R.id.tvAccountEmail)));
        await(database.enableNetwork());
        await(database.waitForPendingWrites());
        assertEquals(1, await(repository.load(uid)).getRevision());
        runOnUi(() -> accountActivity.findViewById(R.id.btnAccountProfile).performClick());
        awaitAccountAction("Chỉnh sửa hồ sơ");
        assertAccountSummary("Tên đã lưu trên Loopi", "Hà Nội");
        assertEquals(1, await(repository.load(uid)).getRevision());
        assertEquals(uid, auth.getCurrentUser().getUid());
        assertDefaultSessionUnchanged();
    }

    @After
    public void cleanOnlyNamedFixtureAndPreserveDefaultSession() throws Exception {
        Exception failure = null;
        try {
            closeProfile();
            FeatureUiTestSupport.close(accountActivity);
            accountActivity = null;
        } catch (Exception error) {
            failure = error;
        }
        if (fixtureClass != null) {
            fixtureClass.getField("namedAppName").set(null, null);
            fixtureClass.getField("authEmailBeforeStart").set(null, null);
        }
        if (accountFixtureClass != null) accountFixtureClass.getField("namedAppName").set(null, null);
        try {
            if (database != null) await(database.enableNetwork());
            if (auth != null && auth.getCurrentUser() != null) {
                FirebaseUser user = auth.getCurrentUser();
                if (uid != null) assertEquals(uid, user.getUid());
                assertEquals(email, user.getEmail());
                await(user.delete());
                auth.signOut();
            }
        } catch (Exception error) {
            if (failure == null) failure = error;
            else failure.addSuppressed(error);
        } finally {
            if (uid != null) {
                String avatarKey = Base64.encodeToString((PROJECT_ID + "\n" + uid)
                        .getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP | Base64.URL_SAFE);
                FeatureUiTestSupport.context().getSharedPreferences("account_avatars_v1", Context.MODE_PRIVATE)
                        .edit().remove(avatarKey).commit();
            }
            try {
                if (database != null) await(database.terminate());
            } catch (Exception error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
            if (app != null) app.delete();
        }
        if (defaultRecorded) assertDefaultSessionUnchanged();
        if (failure != null) throw failure;
    }

    private void openProfile() {
        activity = FeatureUiTestSupport.open(new Intent().setClassName(FeatureUiTestSupport.context(), FIXTURE));
    }

    private void openAccountSummary() {
        accountActivity = FeatureUiTestSupport.open(
                new Intent().setClassName(FeatureUiTestSupport.context(), ACCOUNT_FIXTURE));
    }

    private void openProfileFromAccountSummary() {
        Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(FIXTURE, null, false);
        try {
            runOnUi(() -> accountActivity.findViewById(R.id.btnAccountProfile).performClick());
            activity = instrumentation.waitForMonitorWithTimeout(monitor, 5000);
            assertNotNull("The completion action must open the real profile editor", activity);
            instrumentation.waitForIdleSync();
        } finally {
            instrumentation.removeMonitor(monitor);
        }
    }

    private void awaitAccountAction(String label) throws Exception {
        awaitUi("Account summary must offer: " + label, () ->
                label.equals(accountText(R.id.btnAccountProfile))
                        && accountActivity.findViewById(R.id.btnAccountProfile).isEnabled());
    }

    private String accountText(int id) {
        return ((TextView) accountActivity.findViewById(id)).getText().toString();
    }

    private void assertAccountSummary(String name, String city) {
        runOnUi(() -> {
            String summary = accountText(R.id.tvAccountProfileSummary);
            assertTrue("Saved name must appear on the account summary", summary.contains(name));
            assertTrue("Saved city must appear on the account summary", summary.contains(city));
            assertEquals(email, accountText(R.id.tvAccountEmail));
        });
    }

    private void closeProfile() {
        FeatureUiTestSupport.close(activity);
        activity = null;
    }

    private void assertImmediateAuthEmail() throws Exception {
        String initial = (String) fixtureClass.getField("authEmailBeforeStart").get(null);
        assertNotNull("Login identity must already exist before the profile load starts", initial);
        assertTrue("Login email must be visible before the server responds", initial.contains(email));
    }

    private void awaitServerProfile() throws Exception {
        awaitUi("Server profile must replace provisional Auth details", () ->
                field(R.id.etAccountHolder).isEnabled() && "Tên đã lưu trên Loopi".equals(text(R.id.etAccountHolder)));
    }

    private void assertDefaultSessionUnchanged() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        assertEquals(defaultUid, user == null ? null : user.getUid());
        assertEquals(defaultEmail, user == null ? null : user.getEmail());
    }

    private UserProfile serverProfile() {
        return new UserProfile("Tên đã lưu trên Loopi", "private@example.com", "0912345678",
                "Địa chỉ đã lưu", "Hà Nội", 0);
    }

    private void assertForm(String name, String contact, String phone, String address, String city) {
        assertEquals(name, text(R.id.etAccountHolder));
        assertEquals(contact, text(R.id.etProfileEmail));
        assertEquals(phone, text(R.id.etPincode));
        assertEquals(address, text(R.id.etAddress));
        assertEquals(city, text(R.id.etCity));
    }

    private EditText field(int id) { return activity.findViewById(id); }
    private String text(int id) { return ((TextView) activity.findViewById(id)).getText().toString(); }
    private void runOnUi(Runnable action) { FeatureUiTestSupport.instrumentation().runOnMainSync(action); }

    private void awaitUi(String message, BooleanSupplier condition) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 20000;
        do {
            AtomicBoolean ready = new AtomicBoolean();
            runOnUi(() -> ready.set(condition.getAsBoolean()));
            if (ready.get()) return;
            Thread.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail(message);
    }

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 35, TimeUnit.SECONDS);
    }
}
