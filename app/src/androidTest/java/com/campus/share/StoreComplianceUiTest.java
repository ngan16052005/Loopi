package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Base64;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.auth.AuthErrorMessages;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.MockDataRepository;
import com.campus.share.databinding.ActivityAccountStatusBinding;
import com.campus.share.ui.auth.DeleteAccountDialog;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.auth.RegisterActivity;
import com.campus.share.ui.common.LoopiLegalDialogFragment;
import com.google.android.gms.tasks.TaskCompletionSource;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.FirebaseUser;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.charset.StandardCharsets;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isSelected;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/**
 * Verifies Google Play Store mandatory UI compliance (Cluster 4):
 * - In-app Terms of Use & Privacy Policy accessible from RegisterActivity and SettingFragment
 * - In-app Account Deletion confirmation, reauthentication validation, rotation safety, and local UID data cleanup
 */
@RunWith(AndroidJUnit4.class)
public class StoreComplianceUiTest {

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @Before
    public void preserveAnyExistingRealSession() {
        assumeTrue("Store compliance UI tests preserve any existing Firebase session",
                new FirebaseAuthGateway(context).getCurrentUser() == null);
    }

    @Test
    public void registerAndSettingExposeInAppTermsAndPrivacyPolicyAndRetainStateOnRotation() throws Exception {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        String originalUid = currentUid();
        Activity register = null;
        Activity main = null;
        try {
            register = FeatureUiTestSupport.open(RegisterActivity.class);
            Activity initialRegister = register;
            int minTouchPx = Math.round(48 * context.getResources().getDisplayMetrics().density);
            View registerLegalBtn = initialRegister.findViewById(R.id.btnRegisterLegal);
            assertNotNull("RegisterActivity must expose an in-app Terms & Privacy action", registerLegalBtn);
            assertTrue("Legal action touch target must be at least 48dp high",
                    registerLegalBtn.getHeight() >= minTouchPx);

            instrumentation.runOnMainSync(() -> {
                ((EditText) initialRegister.findViewById(R.id.etEmail)).setText("sinh-vien@example.com");
            });
            FeatureUiTestSupport.capture("cluster4-register-form");

            instrumentation.runOnMainSync(registerLegalBtn::performClick);
            instrumentation.waitForIdleSync();

            onView(withId(R.id.chipLegalTerms)).inRoot(isDialog()).check(matches(isSelected()));
            onView(withId(R.id.tvLegalBody)).inRoot(isDialog()).check((view, noViewException) -> {
                if (noViewException != null) throw noViewException;
                String body = ((TextView) view).getText().toString();
                assertTrue("Terms content must describe Loopi community rules",
                        body.contains("Loopi") && body.contains("bài đăng"));
            });
            FeatureUiTestSupport.capture("cluster4-register-terms");

            onView(withId(R.id.chipLegalPrivacy)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.chipLegalPrivacy)).inRoot(isDialog()).check(matches(isSelected()));
            onView(withId(R.id.tvLegalBody)).inRoot(isDialog()).check((view, noViewException) -> {
                if (noViewException != null) throw noViewException;
                String body = ((TextView) view).getText().toString();
                assertTrue("Privacy content must disclose data usage and account deletion",
                        body.contains("Xóa tài khoản") || body.contains("xóa tài khoản"));
            });

            register = FeatureUiTestSupport.recreate(register);
            onView(withId(R.id.chipLegalPrivacy)).inRoot(isDialog()).check(matches(isSelected()));
            assertEquals("sinh-vien@example.com",
                    ((EditText) register.findViewById(R.id.etEmail)).getText().toString());
            onView(withId(R.id.btnCloseLegalDialog)).inRoot(isDialog()).perform(click());
            instrumentation.waitForIdleSync();
            assertFalse(register.isFinishing());
            FeatureUiTestSupport.close(register);
            register = null;

            main = FeatureUiTestSupport.open(new Intent(context, MainActivity.class)
                    .putExtra("OPEN_TAB", 4));
            onView(withId(R.id.menuLegalPrivacy)).perform(scrollTo(), click());
            onView(withId(R.id.chipLegalPrivacy)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.chipLegalPrivacy)).inRoot(isDialog()).check(matches(isSelected()));
            FeatureUiTestSupport.capture("cluster4-setting-privacy");
            onView(withId(R.id.btnCloseLegalDialog)).inRoot(isDialog()).perform(click());
            Activity finalMain = main;
            instrumentation.runOnMainSync(() -> {
                androidx.core.widget.NestedScrollView scroll = finalMain.findViewById(R.id.accountScroll);
                if (scroll != null && scroll.getChildCount() > 0) {
                    scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
                }
            });
            FeatureUiTestSupport.capture("cluster4-setting-row");
            assertEquals(originalUid, currentUid());
        } finally {
            FeatureUiTestSupport.close(main);
            FeatureUiTestSupport.close(register);
        }
    }

    @Test
    public void deleteAccountDialogValidatesPasswordSurvivesRotationAndClearsScopedLocalData() throws Exception {
        FirebaseApp defaultApp = FirebaseApp.getInstance();
        String projectId = defaultApp.getOptions().getProjectId();
        String syntheticUid = "ui_compliance_test_uid_never_real";
        String otherUid = "ui_compliance_other_uid_untouched";

        String syntheticAvatarKey = Base64.encodeToString(
                (projectId + "\n" + syntheticUid).getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP | Base64.URL_SAFE);
        String otherAvatarKey = Base64.encodeToString(
                (projectId + "\n" + otherUid).getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP | Base64.URL_SAFE);
        String syntheticDraftPrefsName = "post_draft_v1_" + Base64.encodeToString(
                (projectId + ":" + syntheticUid).getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP | Base64.URL_SAFE);

        SharedPreferences avatarPrefs = context.getSharedPreferences("account_avatars_v1", Context.MODE_PRIVATE);
        SharedPreferences cooldownPrefs = context.getSharedPreferences("email_verification_resend_v1", Context.MODE_PRIVATE);
        SharedPreferences syntheticDraftPrefs = context.getSharedPreferences(syntheticDraftPrefsName, Context.MODE_PRIVATE);
        String otherDraftName = "post_draft_v1_" + Base64.encodeToString(
                (projectId + ":" + otherUid).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP | Base64.URL_SAFE);
        String editDraftName = "post_edit_draft_cleanup_fixture_" + syntheticDraftPrefsName;
        SharedPreferences otherDraft = context.getSharedPreferences(otherDraftName, Context.MODE_PRIVATE);
        SharedPreferences editDraft = context.getSharedPreferences(editDraftName, Context.MODE_PRIVATE);
        SharedPreferences chat = context.getSharedPreferences("loopi_chat_ui", Context.MODE_PRIVATE);
        SharedPreferences moderation = context.getSharedPreferences("loopi_ugc_moderation", Context.MODE_PRIVATE);
        String fixture = "delete_fixture_" + java.util.UUID.randomUUID();
        String ownChat = "cloud:" + projectId + ":" + syntheticUid + ":" + fixture;
        String otherChat = "cloud:" + projectId + ":" + otherUid + ":" + fixture;
        String otherProjectChat = "cloud:other-cleanup-project:" + syntheticUid + ":" + fixture;
        java.io.File avatarFile = java.io.File.createTempFile("avatar_", ".jpg", context.getFilesDir());
        java.io.File ownPhoto = java.io.File.createTempFile("post_img_", ".img", context.getFilesDir());
        java.io.File editPhoto = java.io.File.createTempFile("post_img_", ".img", context.getFilesDir());
        java.io.File sharedPhoto = java.io.File.createTempFile("post_img_", ".img", context.getFilesDir());
        java.io.File outsidePhoto = java.io.File.createTempFile("post_img_", ".img", context.getCacheDir());
        String sharedUri = android.net.Uri.fromFile(sharedPhoto).toString();

        try {
            avatarPrefs.edit()
                    .putString(syntheticAvatarKey, android.net.Uri.fromFile(avatarFile).toString())
                    .putString(otherAvatarKey, "file:///tmp/other_avatar.jpg")
                    .commit();
            cooldownPrefs.edit()
                    .putLong("sent_at_" + syntheticUid, 123456789L)
                    .putLong("sent_at_" + otherUid, 987654321L)
                    .commit();
            syntheticDraftPrefs.edit().putString("draft_title", "Nháp cần dọn khi xóa tài khoản").commit();
            syntheticDraftPrefs.edit().putString("images", new org.json.JSONArray(java.util.Arrays.asList(
                    android.net.Uri.fromFile(ownPhoto).toString(), sharedUri,
                    android.net.Uri.fromFile(outsidePhoto).toString())).toString()).commit();
            editDraft.edit().putString("images", new org.json.JSONArray(java.util.Collections.singletonList(
                    android.net.Uri.fromFile(editPhoto).toString())).toString()).commit();
            otherDraft.edit().putString("images", new org.json.JSONArray(
                    java.util.Collections.singletonList(sharedUri)).toString()).commit();
            chat.edit().putString("draft_" + ownChat, "private draft").putLong("seen_at_" + ownChat, 20L)
                    .putString("hidden_" + ownChat, "hidden").putString("draft_" + otherChat, "keep other uid")
                    .putLong("seen_at_" + otherProjectChat, 30L).putString("draft_" + fixture, "keep guest").commit();
            moderation.edit().putString(fixture, "keep shared moderation").commit();

            FirebaseAuthGateway.clearLocalAccountData(context, defaultApp, syntheticUid);

            assertFalse("Deleted UID avatar entry must be removed", avatarPrefs.contains(syntheticAvatarKey));
            assertEquals("Other UID avatar entry must stay untouched",
                    "file:///tmp/other_avatar.jpg", avatarPrefs.getString(otherAvatarKey, ""));
            assertFalse("Deleted UID resend cooldown must be removed",
                    cooldownPrefs.contains("sent_at_" + syntheticUid));
            assertEquals(987654321L, cooldownPrefs.getLong("sent_at_" + otherUid, 0L));
            assertTrue("Deleted UID post draft preferences must be cleared",
                    syntheticDraftPrefs.getAll().isEmpty());
            assertTrue("Scoped edit drafts must be cleared", editDraft.getAll().isEmpty());
            assertFalse("Scoped chat draft must be removed", chat.contains("draft_" + ownChat));
            assertFalse("Scoped chat read state must be removed", chat.contains("seen_at_" + ownChat));
            assertFalse("Scoped chat hidden state must be removed", chat.contains("hidden_" + ownChat));
            assertEquals("keep other uid", chat.getString("draft_" + otherChat, ""));
            assertEquals(30L, chat.getLong("seen_at_" + otherProjectChat, 0L));
            assertEquals("keep guest", chat.getString("draft_" + fixture, ""));
            assertEquals("keep shared moderation", moderation.getString(fixture, ""));
            assertFalse("Exact app-private avatar reference can be removed", avatarFile.exists());
            assertFalse("Exact owned draft photo can be removed", ownPhoto.exists());
            assertFalse("Exact owned edit-draft photo can be removed", editPhoto.exists());
            assertTrue("Photo referenced by another account must remain", sharedPhoto.exists());
            assertTrue("A URI outside filesDir must never authorize deletion", outsidePhoto.exists());
        } finally {
            avatarPrefs.edit().remove(syntheticAvatarKey).remove(otherAvatarKey).commit();
            cooldownPrefs.edit().remove("sent_at_" + syntheticUid).remove("sent_at_" + otherUid).commit();
            syntheticDraftPrefs.edit().clear().commit();
            editDraft.edit().clear().commit();
            otherDraft.edit().clear().commit();
            chat.edit().remove("draft_" + ownChat).remove("seen_at_" + ownChat).remove("hidden_" + ownChat)
                    .remove("draft_" + otherChat).remove("seen_at_" + otherProjectChat).remove("draft_" + fixture).commit();
            moderation.edit().remove(fixture).commit();
            avatarFile.delete(); ownPhoto.delete(); editPhoto.delete(); sharedPhoto.delete(); outsidePhoto.delete();
        }

        Activity host = null;
        TaskCompletionSource<Void> pendingDelete = new TaskCompletionSource<>();
        try {
            host = FeatureUiTestSupport.open(LoginActivity.class);
            FragmentActivity fragmentHost = (FragmentActivity) host;

            instrumentation.runOnMainSync(() -> {
                ActivityAccountStatusBinding statusBinding =
                        ActivityAccountStatusBinding.inflate(LayoutInflater.from(fragmentHost));
                assertNotNull("AccountStatusActivity layout must expose btnDeleteAccount",
                        statusBinding.btnDeleteAccount);
                assertEquals("Xóa tài khoản vĩnh viễn",
                        statusBinding.btnDeleteAccount.getText().toString());

                DeleteAccountDialog.newInstance(FirebaseApp.DEFAULT_APP_NAME, "nguoiban.loopi@example.com")
                        .show(fragmentHost.getSupportFragmentManager(), DeleteAccountDialog.TAG);
            });
            instrumentation.waitForIdleSync();

            DeleteAccountDialog initialDialog = findDeleteDialog(fragmentHost);
            assertNotNull(initialDialog);
            EditText initialPassword = initialDialog.requireDialog().findViewById(R.id.etDeleteAccountPassword);
            assertFalse("Account deletion password field must never save view state",
                    initialPassword.isSaveEnabled());

            onView(withId(R.id.btnConfirmDeleteAccount)).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.tvDeleteAccountError)).inRoot(isDialog()).check(matches(isDisplayed()));
            DeleteAccountDialog.DeleteAccountState originalState =
                    new ViewModelProvider(initialDialog).get(DeleteAccountDialog.DeleteAccountState.class);
            assertNull("Empty password must not dispatch an account deletion request",
                    originalState.getRequest());

            instrumentation.runOnMainSync(() -> {
                initialDialog.requireDialog().findViewById(R.id.tvDeleteAccountError).setVisibility(View.GONE);
            });
            FeatureUiTestSupport.capture("cluster4-delete-account-dialog");

            instrumentation.runOnMainSync(() -> {
                initialPassword.setText("MatKhauXacNhan123");
                originalState.setRequestForTest(pendingDelete.getTask());
            });

            host = FeatureUiTestSupport.recreate(fragmentHost);
            FragmentActivity recreatedHost = (FragmentActivity) host;
            DeleteAccountDialog recreatedDialog = findDeleteDialog(recreatedHost);
            assertNotNull("DeleteAccountDialog must survive Activity recreation", recreatedDialog);

            EditText recreatedPassword = recreatedDialog.requireDialog().findViewById(R.id.etDeleteAccountPassword);
            assertEquals("Password must not be restored after rotation",
                    "", recreatedPassword.getText().toString());
            assertFalse("Confirm button must stay disabled while deletion is in flight",
                    recreatedDialog.requireDialog().findViewById(R.id.btnConfirmDeleteAccount).isEnabled());

            instrumentation.runOnMainSync(() ->
                    pendingDelete.setException(new FirebaseNetworkException("Controlled offline test")));
            instrumentation.waitForIdleSync();

            TextView errorView = recreatedDialog.requireDialog().findViewById(R.id.tvDeleteAccountError);
            assertEquals(View.VISIBLE, errorView.getVisibility());
            assertEquals(AuthErrorMessages.forCode("ERROR_NETWORK_REQUEST_FAILED",
                    AuthErrorMessages.Operation.DELETE_ACCOUNT), errorView.getText().toString());
            assertTrue(recreatedDialog.requireDialog().findViewById(R.id.btnConfirmDeleteAccount).isEnabled());

            onView(withId(R.id.btnCancelDeleteAccount)).inRoot(isDialog()).perform(scrollTo(), click());
            instrumentation.waitForIdleSync();
            assertNull(findDeleteDialog(recreatedHost));
            instrumentation.runOnMainSync(() -> DeleteAccountDialog.newInstance(
                    "missing-deletion-app-" + java.util.UUID.randomUUID(), "unavailable@example.com")
                    .show(recreatedHost.getSupportFragmentManager(), DeleteAccountDialog.TAG));
            instrumentation.waitForIdleSync();
            DeleteAccountDialog missingAppDialog = findDeleteDialog(recreatedHost);
            instrumentation.runOnMainSync(() -> ((EditText) missingAppDialog.requireDialog()
                    .findViewById(R.id.etDeleteAccountPassword)).setText("PasswordNeverDispatched123"));
            onView(withId(R.id.btnConfirmDeleteAccount)).inRoot(isDialog()).perform(scrollTo(), click());
            assertNull("Missing named app must never fall back to a default deletion request",
                    new ViewModelProvider(missingAppDialog).get(DeleteAccountDialog.DeleteAccountState.class).getRequest());
            assertEquals("", ((EditText) missingAppDialog.requireDialog()
                    .findViewById(R.id.etDeleteAccountPassword)).getText().toString());
            onView(withId(R.id.btnCancelDeleteAccount)).inRoot(isDialog()).perform(scrollTo(), click());
            assertEquals("", currentUid());
        } finally {
            FeatureUiTestSupport.close(host);
        }
    }

    private DeleteAccountDialog findDeleteDialog(FragmentActivity host) {
        Fragment found = host.getSupportFragmentManager().findFragmentByTag(DeleteAccountDialog.TAG);
        return found instanceof DeleteAccountDialog ? (DeleteAccountDialog) found : null;
    }

    private String currentUid() {
        FirebaseUser user = new FirebaseAuthGateway(context).getCurrentUser();
        return user == null ? "" : user.getUid();
    }
}
