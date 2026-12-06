package com.campus.share.data;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.campus.share.FeatureUiTestSupport;
import com.campus.share.MainActivity;
import com.campus.share.R;
import com.campus.share.model.PostItem;
import com.campus.share.ui.post.CreatePostActivity;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.ui.search.SavedPostsActivity;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.Source;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/**
 * Opt-in, phased UI check across TWO independent staging installations.
 * The runner selects loopiUiPhase and passes seller's loopiListingId to buyerOpen.
 * Default SDK sessions persist between phases; only fixture UID/IDs and local preference
 * backups are stored here, never credentials. Run cleanup on BOTH devices, even on failure.
 * Create/edit/save use UI; SOLD/delete use repository. No verification email is sent.
 * buyerOpen may explicitly borrow the verified email-test session; cleanup preserves that account.
 */
@RunWith(AndroidJUnit4.class)
public class MarketplaceStagingUiTest {
    private static final String MARKER = "loopi_staging_ui_fixture_v1";
    private static final String[] LOCAL_PREFS = {
            "campus_share_data_prefs_v5", "post_draft_v1", "notification_center_v1"};
    private final Instrumentation instrument = InstrumentationRegistry.getInstrumentation();
    private final Context context = instrument.getTargetContext();
    private SharedPreferences marker;
    private FirebaseAuth auth;
    private FirebaseFirestore database;
    private MarketplaceListingRepository repository;
    private Task<?> observedSubmission;

    @Test
    public void runPhase() throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        assumeTrue("Live staging UI requires opt-in", "true".equals(args.getString("loopiStagingUi")));
        assertEquals("com.campus.share.staging", context.getPackageName());
        FirebaseOptions options = FirebaseOptions.fromResource(context);
        assertNotNull(options);
        assertEquals("loopi-staging", options.getProjectId());
        assertFalse(args.containsKey("loopiLocalMarketplace"));
        for (String key : args.keySet()) assertFalse(key.toLowerCase(java.util.Locale.ROOT).contains("emulator"));
        assertTrue(System.getenv("FIRESTORE_EMULATOR_HOST") == null);
        assertTrue(System.getenv("FIREBASE_AUTH_EMULATOR_HOST") == null);
        assertEquals("loopi-staging", FirebaseApp.getInstance().getOptions().getProjectId());
        auth = FirebaseAuth.getInstance();
        database = FirebaseFirestore.getInstance();
        assertEquals("firestore.googleapis.com", database.getFirestoreSettings().getHost());
        assertTrue(database.getFirestoreSettings().isSslEnabled());
        repository = new MarketplaceListingRepository();
        marker = context.getSharedPreferences(MARKER, Context.MODE_PRIVATE);
        String phase = args.getString("loopiUiPhase", "");
        boolean useVerificationSession = "true".equals(args.getString("loopiUseVerificationSession"));
        if (useVerificationSession) assertEquals("Only buyerOpen can borrow a verified session", "buyerOpen", phase);
        switch (phase) {
            case "sellerCreate": begin("seller"); create(); break;
            case "buyerOpen":
                if (useVerificationSession) beginVerifiedBuyer(); else begin("buyer");
                attachListing(args.getString("loopiListingId")); buyer(false, true); break;
            case "sellerEdit": requireFixture("seller"); edit(false); break;
            case "buyerEdited": requireFixture("buyer"); buyer(true, false); break;
            case "sellerOfflineEdit": requireFixture("seller"); edit(true); break;
            case "sellerSold": requireFixture("seller"); await(repository.updateStatus(id(), "SOLD")); break;
            case "buyerSold": requireFixture("buyer"); unavailable(); break;
            case "sellerDelete": requireFixture("seller"); await(repository.deleteListing(id())); break;
            case "buyerDeleted": requireFixture("buyer"); unavailable(); break;
            case "diagnose": diagnoseSession(); break;
            case "cleanupStaleSession": cleanStaleSession(args); break;
            case "cleanup": cleanUp(); break;
            default: fail("Unknown loopiUiPhase: " + phase);
        }
        Bundle status = new Bundle();
        status.putString("loopiUiPhase", phase);
        status.putString("loopiListingId", marker.getString("listingId", ""));
        instrument.sendStatus(2, status);
    }

    private void begin(String role) throws Exception {
        assertFalse("Finish/clean an earlier fixture first", marker.contains("backup"));
        assertNull("Never replace an existing real session", auth.getCurrentUser());
        JSONObject backup = new JSONObject();
        for (String name : LOCAL_PREFS) backup.put(name, snapshot(name));
        String unique = UUID.randomUUID().toString().replace("-", "");
        String email = "loopi-ui-" + role + "-" + unique + "@example.invalid";
        assertTrue(marker.edit().putString("backup", backup.toString()).putString("role", role)
                .putBoolean("borrowedSession", false)
                .putString("email", email).putString("title", "Loopi UI QA " + unique.substring(0, 8)).commit());
        FirebaseUser user = await(auth.createUserWithEmailAndPassword(email, "Loopi7!" + unique)).getUser();
        assertNotNull(user);
        assertTrue(marker.edit().putString("uid", user.getUid()).commit());
        instrument.runOnMainSync(() -> MockDataRepository.init(context));
    }

    private void beginVerifiedBuyer() throws Exception {
        assertFalse("Finish/clean an earlier fixture first", marker.contains("backup"));
        FirebaseUser user = requireVerifiedSession();
        JSONObject backup = new JSONObject();
        for (String name : LOCAL_PREFS) backup.put(name, snapshot(name));
        assertTrue(marker.edit().putString("backup", backup.toString()).putString("role", "buyer")
                .putBoolean("borrowedSession", true).putString("uid", user.getUid())
                .putString("email", user.getEmail()).commit());
        instrument.runOnMainSync(() -> MockDataRepository.init(context));
    }

    private FirebaseUser requireVerifiedSession() {
        SharedPreferences verification = context.getSharedPreferences("staging_verification_test", Context.MODE_PRIVATE);
        FirebaseUser user = auth.getCurrentUser();
        assertNotNull("Verified email-test session must remain signed in", user);
        assertFalse(verification.getString("uid", "").isEmpty());
        assertEquals(verification.getString("uid", ""), user.getUid());
        assertEquals(verification.getString("email", ""), user.getEmail());
        assertTrue("Borrow only the successfully verified session", user.isEmailVerified());
        return user;
    }

    private void requireFixture(String role) {
        assertEquals(role, marker.getString("role", ""));
        FirebaseUser user = auth.getCurrentUser();
        assertNotNull("Fixture session must still be present", user);
        assertEquals(marker.getString("uid", ""), user.getUid());
        assertEquals(marker.getString("email", ""), user.getEmail());
        if (marker.getBoolean("borrowedSession", false)) {
            assertEquals("buyer", role);
            requireVerifiedSession();
            return;
        }
        assertTrue(user.getEmail().startsWith("loopi-ui-" + role + "-"));
        assertTrue(user.getEmail().endsWith("@example.invalid"));
    }

    private void create() throws Exception {
        requireFixture("seller");
        String listingId = "listing_" + UUID.randomUUID().toString().replace("-", "");
        assertTrue(marker.edit().putString("listingId", listingId).commit());
        // The form already supports stable draft IDs; use a fixture ID for recoverable cleanup.
        assertTrue(context.getSharedPreferences("post_draft_v1", Context.MODE_PRIVATE).edit().clear()
                .putString("cloud_listing_uid", auth.getUid()).putString("cloud_listing_id", listingId).commit());
        Activity form = FeatureUiTestSupport.open(CreatePostActivity.class);
        try {
            fill(form, title(false));
            submit(form, false);
            waitForOnlineSubmission(form, false, title(false));
            DocumentSnapshot created = await(database.collection("listings").document(id()).get(Source.SERVER));
            assertEquals(auth.getUid(), created.getString("sellerUid"));
            assertEquals(title(false), created.getString("title"));
            assertFalse(created.contains("contactPhone"));
            assertFalse(created.contains("imageUris"));
        } finally { FeatureUiTestSupport.close(form); }
    }

    private void attachListing(String listingId) throws Exception {
        assertNotNull("Pass seller's loopiListingId", listingId);
        assertTrue(listingId.matches("listing_[a-f0-9]{32}"));
        DocumentSnapshot source = readSetupListing(listingId);
        assertTrue(source.exists());
        String title = source.getString("title");
        assertNotNull(title);
        assertTrue(title.startsWith("Loopi UI QA "));
        assertFalse(auth.getUid().equals(source.getString("sellerUid")));
        assertTrue(marker.edit().putString("listingId", listingId).putString("title", title).commit());
    }

    /** A new emulator may need another connection attempt; retry only transient setup reads. */
    private DocumentSnapshot readSetupListing(String listingId) throws Exception {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return await(database.collection("listings").document(listingId).get(Source.SERVER));
            } catch (ExecutionException error) {
                Throwable cause = error.getCause();
                if (!(cause instanceof FirebaseFirestoreException)
                        || ((FirebaseFirestoreException) cause).getCode() != FirebaseFirestoreException.Code.UNAVAILABLE
                        || attempt == 2) throw error;
                android.util.Log.i("LoopiStagingUiTest", "Retry transient setup read " + (attempt + 1));
                SystemClock.sleep(500L * (attempt + 1));
            }
        }
        throw new AssertionError("Unreachable setup retry state");
    }

    private void buyer(boolean edited, boolean save) throws Exception {
        requireFixture("buyer");
        Activity home = FeatureUiTestSupport.open(MainActivity.class);
        Activity detail = null;
        try {
            RecyclerView list = home.findViewById(R.id.rvSocialFeed);
            waitForWithUiRetry(home, "Home must display the other device's listing", () -> card(list, title(edited)) != null);
            View product = card(list, title(edited));
            instrument.runOnMainSync(() -> product.requestRectangleOnScreen(new Rect(0, 0, product.getWidth(), product.getHeight()), true));
            FeatureUiTestSupport.capture(edited ? "staging-buyer-edited-home" : "staging-buyer-home");
            Instrumentation.ActivityMonitor monitor = instrument.addMonitor(ProductDetailsActivity.class.getName(), null, false);
            try {
                instrument.runOnMainSync(product::performClick);
                detail = instrument.waitForMonitorWithTimeout(monitor, 5000);
            } finally { instrument.removeMonitor(monitor); }
            assertNotNull("Home card must open detail", detail);
            assertEquals(title(edited), text(detail, R.id.tvProductDetailTitle));
            assertEquals(View.GONE, detail.findViewById(R.id.tvContactPhoneDisplay).getVisibility());
            PostItem passed = (PostItem) detail.getIntent().getSerializableExtra("POST_ITEM");
            assertEquals(id(), passed.getId());
            assertFalse(passed.isOwnedByCurrentUser());
            assertTrue(passed.getContactPhone().isEmpty());
            assertTrue(passed.getImageUris().isEmpty());
            if (save) {
                Activity screen = detail;
                assertFalse(MockDataRepository.isPostSaved(id()));
                instrument.runOnMainSync(() -> screen.findViewById(R.id.btnTopCart).performClick());
                assertTrue(MockDataRepository.isPostSaved(id()));
                assertEquals("Đã lưu tin", text(detail, R.id.tvSavePostBtnLabel));
            }
            FeatureUiTestSupport.capture(edited ? "staging-buyer-edited-detail" : "staging-buyer-detail");
        } finally { FeatureUiTestSupport.close(detail); FeatureUiTestSupport.close(home); }
        Activity saved = FeatureUiTestSupport.open(SavedPostsActivity.class);
        try {
            RecyclerView list = saved.findViewById(R.id.rvSavedList);
            waitForWithUiRetry(saved, "Saved screen must hydrate current public listing", () -> card(list, title(edited)) != null);
            FeatureUiTestSupport.capture(edited ? "staging-buyer-edited-saved" : "staging-buyer-saved");
        } finally { FeatureUiTestSupport.close(saved); }
    }

    private void edit(boolean offline) throws Exception {
        List<PostItem> owned = await(repository.loadOwnedListings(auth.getUid()));
        PostItem post = null;
        for (PostItem value : owned) if (id().equals(value.getId())) post = value;
        assertNotNull(post);
        Intent intent = new Intent(context, CreatePostActivity.class).putExtra("EDIT_POST_ID", id())
                .putExtra("EDIT_POST_ITEM", post);
        if (offline) await(database.disableNetwork());
        Activity form = FeatureUiTestSupport.open(intent);
        try {
            String value = offline ? "Bản nháp khi mất mạng " + marker.getString("title", "") : title(true);
            fill(form, value);
            submit(form, true);
            if (offline) {
                // Rotate immediately after submission so onPause must save even while a write is pending.
                form = FeatureUiTestSupport.recreate(form);
                Activity restored = form;
                assertEquals(value, text(form, R.id.etPostTitle));
                assertEquals(value, context.getSharedPreferences("post_edit_draft_" + id(), Context.MODE_PRIVATE).getString("title", ""));
                waitForForm(form, "Offline request must fail and restore the recreated screen's retry controls",
                        () -> restored.findViewById(R.id.btnSubmitPost).isEnabled());
                assertFalse(form.isFinishing());
                assertTrue(form.findViewById(R.id.btnSubmitPost).isEnabled());
                FeatureUiTestSupport.capture("staging-offline-edit-draft");
            } else waitForOnlineSubmission(form, true, value);
        } finally {
            FeatureUiTestSupport.close(form);
            if (offline) await(database.enableNetwork());
        }
        DocumentSnapshot server = await(database.collection("listings").document(id()).get(Source.SERVER));
        assertEquals("Offline draft must not later publish itself", title(true), server.getString("title"));
        if (offline) context.getSharedPreferences("post_edit_draft_" + id(), Context.MODE_PRIVATE).edit().clear().commit();
    }

    private void unavailable() throws Exception {
        assertTrue(await(repository.loadByIds(java.util.Collections.singletonList(id()))).isEmpty());
        Activity home = FeatureUiTestSupport.open(MainActivity.class);
        try {
            RecyclerView list = home.findViewById(R.id.rvSocialFeed);
            // Synchronize with the screen's actual request, not its initially empty/local list.
            Object fragment = ((MainActivity) home).getSupportFragmentManager().findFragmentByTag("tab_0");
            waitFor("Home must finish a successful cloud refresh", () -> Boolean.TRUE.equals(state(fragment, "remoteSecondHandLoaded")));
            assertNull(card(list, title(false)));
            assertNull(card(list, title(true)));
            assertNotNull(list.getAdapter());
        } finally { FeatureUiTestSupport.close(home); }
        Activity saved = FeatureUiTestSupport.open(SavedPostsActivity.class);
        try {
            instrument.runOnMainSync(() -> ((EditText) saved.findViewById(R.id.etSearchSaved)).setText(marker.getString("title", "")));
            RecyclerView list = saved.findViewById(R.id.rvSavedList);
            waitFor("Saved screen must finish a successful refresh", () -> (Long) state(saved, "cloudSavedPostsLoadedAt") > 0L);
            waitFor("Closed listing must not appear in saved UI", () -> list.getAdapter().getItemCount() == 0);
            assertTrue("Saved ID is retained; availability alone changed", MockDataRepository.isPostSaved(id()));
            FeatureUiTestSupport.capture("staging-buyer-unavailable-saved");
        } finally { FeatureUiTestSupport.close(saved); }
    }

    private void fill(Activity form, String title) {
        instrument.runOnMainSync(() -> {
            ((EditText) form.findViewById(R.id.etPostTitle)).setText(title);
            ((EditText) form.findViewById(R.id.etPostPrice)).setText("900000");
            ((EditText) form.findViewById(R.id.etPostDesc)).setText("Tin kiểm thử giao diện staging trên hai thiết bị, sẽ được dọn sau kiểm thử.");
            ((EditText) form.findViewById(R.id.etPostLocation)).setText("Hà Nội");
            ((EditText) form.findViewById(R.id.etContactName)).setText("Loopi UI QA");
            ((EditText) form.findViewById(R.id.etContactPhone)).setText("0900000000");
            form.findViewById(R.id.btnSelectSamplePhoto).performClick();
        });
    }

    private void submit(Activity form, boolean editing) throws Exception {
        instrument.runOnMainSync(() -> form.findViewById(R.id.btnSubmitPost).performClick());
        FeatureUiTestSupport.capture(editing ? "staging-edit-preview" : "staging-create-preview");
        onView(withText(editing ? "Lưu thay đổi" : "Đăng tin")).inRoot(isDialog()).perform(click());
        instrument.runOnMainSync(() -> observedSubmission = (Task<?>) state(state(form, "submissionState"), "request"));
    }

    /** Retry a reported connection failure through the form, never an unknown or pending write. */
    private void waitForOnlineSubmission(Activity form, boolean editing, String expectedTitle) throws Exception {
        for (int attempt = 0; attempt < 3; attempt++) {
            waitForForm(form, "Online submission must finish or report a retryable failure", () -> {
                Object submission = state(form, "submissionState");
                return form.isFinishing() || (state(submission, "request") == null
                        && state(submission, "lastFailure") != null);
            });
            if (form.isFinishing()) return;
            Throwable[] failed = {null};
            instrument.runOnMainSync(() -> {
                failed[0] = (Throwable) state(state(form, "submissionState"), "lastFailure");
                assertEquals("Retry must retain the intended draft", expectedTitle, text(form, R.id.etPostTitle));
                assertTrue("Reported failure must enable retry", form.findViewById(R.id.btnSubmitPost).isEnabled());
            });
            Throwable cause = failed[0];
            for (int depth = 0; cause != null && depth < 5 && !(cause instanceof FirebaseFirestoreException); depth++) cause = cause.getCause();
            boolean transientFailure = cause instanceof FirebaseFirestoreException
                    && ((FirebaseFirestoreException) cause).getCode() == FirebaseFirestoreException.Code.UNAVAILABLE;
            if (!transientFailure || attempt == 2) {
                FeatureUiTestSupport.capture("staging-online-submission-failed");
                String code = cause instanceof FirebaseFirestoreException
                        ? ((FirebaseFirestoreException) cause).getCode().name() : "NON_FIRESTORE_FAILURE";
                fail("Online submission failed after " + (attempt + 1) + " attempt(s), code=" + code
                        + ", exceptionClass=" + (failed[0] == null ? "none" : failed[0].getClass().getName()));
            }
            Bundle retry = new Bundle();
            retry.putInt("loopiOnlineUiRetry", attempt + 1);
            retry.putString("loopiRetryCode", "UNAVAILABLE");
            instrument.sendStatus(2, retry);
            android.util.Log.i("LoopiStagingUiTest", "Retrying unavailable online form via preview, attempt " + (attempt + 2));
            submit(form, editing);
        }
    }

    private void cleanUp() throws Exception {
        if (!marker.contains("backup")) { assertNull(auth.getCurrentUser()); return; }
        if (marker.getBoolean("borrowedSession", false)) {
            requireFixture("buyer");
            JSONObject backup = new JSONObject(marker.getString("backup", "{}"));
            for (String name : LOCAL_PREFS) restore(name, backup.getJSONObject(name));
            assertTrue(marker.edit().clear().commit());
            requireVerifiedSession();
            return;
        }
        // A failed/aborted offline phase must not prevent scoped cleanup from reaching the server.
        await(database.enableNetwork());
        FirebaseUser user = auth.getCurrentUser();
        String cleanedUid = marker.getString("lastCleanedUid", "");
        String cleanedEmail = marker.getString("lastCleanedEmail", "");
        if (user != null) {
            String role = marker.getString("role", "");
            // A failed creation may have returned a session before recording its UID.
            assertEquals(marker.getString("email", ""), user.getEmail());
            if (marker.contains("uid")) assertEquals(marker.getString("uid", ""), user.getUid());
            assertTrue(user.getEmail().startsWith("loopi-ui-" + role + "-"));
            assertTrue(user.getEmail().endsWith("@example.invalid"));
            if ("seller".equals(role) && !id().isEmpty()) {
                DocumentSnapshot doc = await(database.collection("listings").document(id()).get(Source.SERVER));
                if (doc.exists()) {
                    assertEquals(user.getUid(), doc.getString("sellerUid"));
                    await(repository.deleteListing(id()));
                }
            }
            cleanedUid = user.getUid();
            cleanedEmail = user.getEmail();
            await(user.delete());
            signOutFixture();
        } else {
            assertFalse("Missing fixture session; clean cloud UID manually before restoring", marker.contains("uid"));
            String pendingEmail = marker.getString("email", "");
            assertTrue("Only an exact pending QA registration can use external absence confirmation",
                    pendingEmail.matches("loopi-ui-(seller|buyer)-[a-f0-9]{32}@example\\.invalid"));
            assertTrue("Registration result unknown; verify exact fixture email on staging before cleanup",
                    "true".equals(InstrumentationRegistry.getArguments().getString("loopiFixtureConfirmedAbsent")));
        }
        if (!id().isEmpty()) context.getSharedPreferences("post_edit_draft_" + id(), Context.MODE_PRIVATE).edit().clear().commit();
        JSONObject backup = new JSONObject(marker.getString("backup", "{}"));
        for (String name : LOCAL_PREFS) restore(name, backup.getJSONObject(name));
        assertTrue(marker.edit().clear().putString("lastCleanedUid", cleanedUid)
                .putString("lastCleanedEmail", cleanedEmail).commit());
    }

    private void diagnoseSession() {
        FirebaseUser user = auth.getCurrentUser();
        Bundle report = new Bundle();
        report.putString("loopiCurrentUid", user == null ? "" : user.getUid());
        report.putString("loopiCurrentEmail", user == null ? "" : user.getEmail());
        instrument.sendStatus(2, report);
    }

    /** Resume only an already-deleted/revoked QA identity, never a live or unrelated account. */
    private void cleanStaleSession(Bundle args) throws Exception {
        assertFalse("Use regular cleanup while a fixture backup exists", marker.contains("backup"));
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) return;
        String expectedUid = marker.getString("lastCleanedUid", "");
        String expectedEmail = marker.getString("lastCleanedEmail", "");
        // Recovery of older test builds requires exact UID/email from documented cleanup evidence.
        if (expectedUid.isEmpty()) {
            expectedUid = args.getString("loopiExpectedFixtureUid", "");
            expectedEmail = args.getString("loopiExpectedFixtureEmail", "");
        }
        assertFalse("An exact previously cleaned fixture UID is required", expectedUid.isEmpty());
        assertEquals(expectedUid, user.getUid());
        assertEquals(expectedEmail, user.getEmail());
        assertTrue(expectedEmail.matches("loopi-ui-(seller|buyer)-[a-f0-9]{32}@example\\.invalid"));
        // The runner may independently confirm this exact UID/email is absent through
        // the staging admin API when a deleted SDK session cannot refresh its token.
        if (!"true".equals(args.getString("loopiFixtureConfirmedAbsent"))) try {
            await(user.reload());
            fail("Refusing to sign out a fixture that still exists; investigate regular cleanup");
        } catch (ExecutionException error) {
            assertTrue("Only an authoritative invalid-user response permits stale cleanup",
                    error.getCause() instanceof FirebaseAuthException);
            String code = ((FirebaseAuthException) error.getCause()).getErrorCode();
            assertTrue("Unexpected Auth response: " + code, "ERROR_USER_NOT_FOUND".equals(code)
                    || "ERROR_USER_TOKEN_EXPIRED".equals(code) || "ERROR_INVALID_USER_TOKEN".equals(code));
        }
        FirebaseUser remaining = auth.getCurrentUser();
        if (remaining != null) assertEquals(expectedUid, remaining.getUid());
        signOutFixture();
        assertTrue(marker.edit().putString("lastCleanedUid", expectedUid)
                .putString("lastCleanedEmail", expectedEmail).commit());
    }

    private void signOutFixture() {
        instrument.runOnMainSync(auth::signOut);
        waitFor("Fixture session must clear", () -> auth.getCurrentUser() == null);
        instrument.waitForIdleSync();
        // Give SDK asynchronous preference writes a chance to settle before instrumentation exits.
        SystemClock.sleep(300);
    }

    private String id() { return marker.getString("listingId", ""); }
    private String title(boolean edited) { return marker.getString("title", "") + (edited ? " đã sửa" : ""); }
    private String text(Activity activity, int id) { return ((TextView) activity.findViewById(id)).getText().toString(); }
    // Request-state access is used only for synchronization; outcomes are asserted on rendered UI.
    private Object state(Object target, String name) {
        try {
            java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    private View card(RecyclerView list, String title) {
        if (list == null || list.getAdapter() == null) return null;
        for (int i = 0; i < list.getChildCount(); i++) {
            View view = list.getChildAt(i);
            TextView label = view.findViewById(R.id.tvPostTitle);
            if (label == null) label = view.findViewById(R.id.tvFeedTitle);
            if (label != null && title.contentEquals(label.getText())) return view;
        }
        return null;
    }
    private void waitFor(String message, BooleanSupplier condition) {
        long deadline = SystemClock.elapsedRealtime() + 45_000;
        boolean[] ready = {false};
        do {
            instrument.runOnMainSync(() -> ready[0] = condition.getAsBoolean());
            if (ready[0]) return;
            SystemClock.sleep(150);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail(message);
    }

    private void waitForForm(Activity form, String message, BooleanSupplier condition) throws Exception {
        try { waitFor(message, condition); }
        catch (AssertionError timeout) {
            Bundle diagnostic = new Bundle();
            instrument.runOnMainSync(() -> {
                diagnostic.putString("formLifecycle", ((androidx.lifecycle.LifecycleOwner) form).getLifecycle().getCurrentState().name());
                diagnostic.putBoolean("formFinishing", form.isFinishing());
                diagnostic.putBoolean("formDestroyed", form.isDestroyed());
                diagnostic.putBoolean("formChangingConfigurations", form.isChangingConfigurations());
                diagnostic.putBoolean("formWindowFocus", form.hasWindowFocus());
                diagnostic.putString("formTitle", text(form, R.id.etPostTitle));
                diagnostic.putString("submitLabel", text(form, R.id.btnSubmitPost));
                diagnostic.putBoolean("submitEnabled", form.findViewById(R.id.btnSubmitPost).isEnabled());
                diagnostic.putString("submissionInFlight", String.valueOf(state(form, "submissionInFlight")));
                diagnostic.putString("observingSubmission", String.valueOf(state(form, "observingSubmission")));
                diagnostic.putString("submitted", String.valueOf(state(form, "submitted")));
                Task<?> current = (Task<?>) state(state(form, "submissionState"), "request");
                taskDiagnostic(diagnostic, "currentRequest", current);
                taskDiagnostic(diagnostic, "observedRequest", observedSubmission);
                exceptionDiagnostic(diagnostic, "lastFailure", (Throwable) state(state(form, "submissionState"), "lastFailure"));
            });
            instrument.sendStatus(2, diagnostic);
            try { FeatureUiTestSupport.capture("staging-timeout-" + InstrumentationRegistry.getArguments().getString("loopiUiPhase", "form")); }
            catch (Exception screenshotFailure) { timeout.addSuppressed(screenshotFailure); }
            throw timeout;
        }
    }

    private void taskDiagnostic(Bundle diagnostic, String prefix, Task<?> task) {
        diagnostic.putBoolean(prefix + "Present", task != null);
        if (task == null) return;
        diagnostic.putBoolean(prefix + "Complete", task.isComplete());
        diagnostic.putBoolean(prefix + "Successful", task.isSuccessful());
        exceptionDiagnostic(diagnostic, prefix, task.getException());
    }

    private void exceptionDiagnostic(Bundle diagnostic, String prefix, Throwable error) {
        diagnostic.putString(prefix + "ExceptionClass", error == null ? "" : error.getClass().getName());
        for (int depth = 0; error != null && depth < 5; depth++, error = error.getCause()) {
            if (error instanceof FirebaseFirestoreException) {
                diagnostic.putString(prefix + "FirebaseCode", ((FirebaseFirestoreException) error).getCode().name());
                break;
            }
            if (error instanceof FirebaseAuthException) {
                diagnostic.putString(prefix + "FirebaseCode", ((FirebaseAuthException) error).getErrorCode());
                break;
            }
        }
    }

    /** Exercise the screen's visible recovery action, without replacing its data loader. */
    private void waitForWithUiRetry(Activity screen, String message, BooleanSupplier condition) {
        int[] clicks = {0};
        long[] lastRetry = {0};
        waitFor(message, () -> {
            if (condition.getAsBoolean()) return true;
            TextView action = screen.findViewById(com.google.android.material.R.id.snackbar_action);
            if (clicks[0] < 2 && action != null && action.isShown() && action.isEnabled()
                    && "Thử lại".contentEquals(action.getText())
                    && SystemClock.elapsedRealtime() - lastRetry[0] >= 2000) {
                clicks[0]++;
                lastRetry[0] = SystemClock.elapsedRealtime();
                action.performClick();
                android.util.Log.i("LoopiStagingUiTest", "Tapped visible retry action " + clicks[0]);
            }
            return false;
        });
    }
    private static <T> T await(Task<T> task) throws Exception { return Tasks.await(task, 45, TimeUnit.SECONDS); }

    private JSONObject snapshot(String name) throws Exception {
        JSONObject result = new JSONObject();
        for (Map.Entry<String, ?> entry : context.getSharedPreferences(name, Context.MODE_PRIVATE).getAll().entrySet()) {
            // Preserve the app's password migration; never copy obsolete local credentials.
            if (entry.getKey().equals("key_user_password") || entry.getKey().equals("key_user_password_demo")) continue;
            Object value = entry.getValue();
            String type = value instanceof Set ? "Set" : value.getClass().getSimpleName();
            result.put(entry.getKey(), new JSONObject().put("type", type)
                    .put("value", value instanceof Set ? new JSONArray((Set<?>) value) : value));
        }
        return result;
    }
    private void restore(String name, JSONObject snapshot) throws Exception {
        SharedPreferences.Editor editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear();
        for (Iterator<String> keys = snapshot.keys(); keys.hasNext();) {
            String key = keys.next(); JSONObject entry = snapshot.getJSONObject(key);
            switch (entry.getString("type")) {
                case "String": editor.putString(key, entry.getString("value")); break;
                case "Integer": editor.putInt(key, entry.getInt("value")); break;
                case "Long": editor.putLong(key, entry.getLong("value")); break;
                case "Float": editor.putFloat(key, (float) entry.getDouble("value")); break;
                case "Boolean": editor.putBoolean(key, entry.getBoolean("value")); break;
                case "Set":
                    Set<String> set = new HashSet<>(); JSONArray values = entry.getJSONArray("value");
                    for (int i = 0; i < values.length(); i++) set.add(values.getString(i));
                    editor.putStringSet(key, set); break;
                default: throw new AssertionError("Unsupported preference type");
            }
        }
        assertTrue(editor.commit());
    }
}
