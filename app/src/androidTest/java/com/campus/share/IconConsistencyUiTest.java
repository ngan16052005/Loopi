package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.MockDataRepository;
import com.campus.share.model.ChatMessage;
import com.campus.share.model.PostItem;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.chat.ChatInboxActivity;
import com.campus.share.ui.chat.ChatUiState;
import com.campus.share.ui.notification.NotificationCenterActivity;
import com.campus.share.ui.post.CreatePostActivity;
import com.campus.share.ui.search.SavedPostsActivity;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseUser;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assume.assumeTrue;

/**
 * Verifies Loopi Cluster 8 icon consistency across empty states, password toggles,
 * and post photo picker surfaces without leaving behind test state mutations.
 */
@RunWith(AndroidJUnit4.class)
public class IconConsistencyUiTest {

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @Test
    public void chatInboxEmptyAndSearchStatesDisplayConsistentIcons() throws Exception {
        SharedPreferences chatUiPrefs = context.getSharedPreferences("loopi_chat_ui", Context.MODE_PRIVATE);
        Map<String, ?> originalUi = new HashMap<>(chatUiPrefs.getAll());
        Activity inbox = null;
        try {
            inbox = FeatureUiTestSupport.open(ChatInboxActivity.class);
            Activity host = inbox;
            if (new FirebaseAuthGateway(context).getCurrentUser() == null) {
                assertEquals(View.VISIBLE, host.findViewById(R.id.layoutEmptyInbox).getVisibility());
                assertEquals(View.VISIBLE, host.findViewById(R.id.ivEmptyInboxIcon).getVisibility());
                assertEquals("Đăng nhập để nhắn tin",
                        ((TextView) host.findViewById(R.id.tvEmptyInboxTitle)).getText().toString());
                assertEquals("Đăng nhập ngay",
                        ((TextView) host.findViewById(R.id.btnResetInboxFilter)).getText().toString());
                onView(withId(R.id.ivEmptyInboxIcon)).check(matches(isDisplayed()));
                FeatureUiTestSupport.capture("cluster8-empty-inbox-chat");
                return;
            }

            instrumentation.runOnMainSync(() ->
                    ((EditText) host.findViewById(R.id.etSearchInbox)).setText("khong_co_ket_qua_xyz"));
            instrumentation.waitForIdleSync();

            assertEquals(View.VISIBLE, host.findViewById(R.id.layoutEmptyInbox).getVisibility());
            assertEquals(View.VISIBLE, host.findViewById(R.id.ivEmptyInboxIcon).getVisibility());
            assertEquals(context.getString(R.string.inbox_no_results_title),
                    ((TextView) host.findViewById(R.id.tvEmptyInboxTitle)).getText().toString());
            onView(withId(R.id.ivEmptyInboxIcon)).check(matches(isDisplayed()));
            FeatureUiTestSupport.capture("cluster8-empty-inbox-search");
        } finally {
            try {
                FeatureUiTestSupport.close(inbox);
            } finally {
                FeatureUiTestSupport.restorePreferences("loopi_chat_ui", originalUi);
            }
        }
    }

    @Test
    public void notificationCenterEmptyStateDisplaysSproutBellIcon() throws Exception {
        SharedPreferences notificationPrefs = context.getSharedPreferences(
                "notification_center_v1", Context.MODE_PRIVATE);
        Map<String, ?> originalNotifications = new HashMap<>(notificationPrefs.getAll());
        Activity notifications = null;
        try {
            notifications = FeatureUiTestSupport.open(NotificationCenterActivity.class);
            View markAllRead = notifications.findViewById(R.id.btnMarkAllRead);
            if (markAllRead != null && markAllRead.getVisibility() == View.VISIBLE) {
                onView(withId(R.id.btnMarkAllRead)).perform(click());
                instrumentation.waitForIdleSync();
            }

            onView(withId(R.id.chipUnreadNotifications)).perform(click());
            instrumentation.waitForIdleSync();

            assertEquals(View.VISIBLE,
                    notifications.findViewById(R.id.layoutNotificationsEmpty).getVisibility());
            assertEquals(View.VISIBLE,
                    notifications.findViewById(R.id.ivEmptyNotificationsIcon).getVisibility());
            onView(withId(R.id.layoutNotificationsEmpty)).check(matches(isDisplayed()));
            onView(withId(R.id.ivEmptyNotificationsIcon)).check(matches(isDisplayed()));
            FeatureUiTestSupport.capture("cluster8-empty-notifications");
        } finally {
            try {
                FeatureUiTestSupport.close(notifications);
            } finally {
                FeatureUiTestSupport.restorePreferences("notification_center_v1", originalNotifications);
            }
        }
    }

    @Test
    public void savedPostsEmptyStateDisplaysSproutHeartIconAndVisibleAction() throws Exception {
        assumeTrue("Guest empty-saved fixture test preserves any signed-in account",
                new FirebaseAuthGateway(context).getCurrentUser() == null);
        List<String> originallySavedIds = new ArrayList<>();
        Activity saved = null;
        try {
            instrumentation.runOnMainSync(() -> {
                MockDataRepository.init(context);
                originallySavedIds.addAll(MockDataRepository.getSavedPostIds());
                for (String id : originallySavedIds) {
                    if (MockDataRepository.isPostSaved(id)) {
                        MockDataRepository.toggleSavedPost(new PostItem(
                                id, "", "", "", "", "", "", "", 0,
                                R.drawable.ic_cat_secondhand, PostItem.PostType.DO_CU, "", ""));
                    }
                }
            });

            saved = FeatureUiTestSupport.open(SavedPostsActivity.class);
            instrumentation.waitForIdleSync();

            assertEquals(View.VISIBLE, saved.findViewById(R.id.layoutEmptySaved).getVisibility());
            assertEquals(View.VISIBLE, saved.findViewById(R.id.ivSavedEmptyIcon).getVisibility());
            assertEquals(View.VISIBLE, saved.findViewById(R.id.btnSavedEmptyAction).getVisibility());
            assertEquals("Đăng nhập để xem tin đã lưu",
                    ((TextView) saved.findViewById(R.id.tvSavedEmptyTitle)).getText().toString());
            assertEquals("Đăng nhập ngay",
                    ((TextView) saved.findViewById(R.id.btnSavedEmptyAction)).getText().toString());
            onView(withId(R.id.ivSavedEmptyIcon)).check(matches(isDisplayed()));
            onView(withId(R.id.btnSavedEmptyAction)).check(matches(isDisplayed()));
            FeatureUiTestSupport.capture("cluster8-empty-saved");
        } finally {
            try {
                FeatureUiTestSupport.close(saved);
            } finally {
                instrumentation.runOnMainSync(() -> {
                    for (String id : originallySavedIds) {
                        if (!MockDataRepository.isPostSaved(id)) {
                            MockDataRepository.toggleSavedPost(new PostItem(
                                    id, "", "", "", "", "", "", "", 0,
                                    R.drawable.ic_cat_secondhand, PostItem.PostType.DO_CU, "", ""));
                        }
                    }
                });
            }
        }
    }

    @Test
    public void loginPasswordToggleSwitchesToVisiblePasswordEyeOffIcon() throws Exception {
        assumeTrue("LoginActivity redirects when already signed in",
                new FirebaseAuthGateway(context).getCurrentUser() == null);
        Activity login = null;
        try {
            login = FeatureUiTestSupport.open(LoginActivity.class);
            View toggle = login.findViewById(R.id.ivPasswordToggle);
            assertNotNull(toggle);
            onView(withId(R.id.ivPasswordToggle)).check(matches(isDisplayed()));
            assertEquals("Hiện mật khẩu", toggle.getContentDescription().toString());

            onView(withId(R.id.ivPasswordToggle)).perform(click());
            instrumentation.waitForIdleSync();

            assertEquals("Ẩn mật khẩu", toggle.getContentDescription().toString());
            EditText password = login.findViewById(R.id.etPassword);
            assertEquals(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                    password.getInputType());
            FeatureUiTestSupport.capture("cluster8-login-eye");
        } finally {
            FeatureUiTestSupport.close(login);
        }
    }

    @Test
    public void createPostEmptyPhotoAreaDisplaysThinStrokeCameraIcon() throws Exception {
        String draftPrefsName = activeDraftPreferencesName();
        SharedPreferences draftPrefs = context.getSharedPreferences(draftPrefsName, Context.MODE_PRIVATE);
        Map<String, ?> originalDraft = new HashMap<>(draftPrefs.getAll());
        Activity createPost = null;
        try {
            draftPrefs.edit().clear().commit();
            createPost = FeatureUiTestSupport.open(CreatePostActivity.class);
            instrumentation.waitForIdleSync();

            assertEquals(View.VISIBLE, createPost.findViewById(R.id.cardPickImage).getVisibility());
            assertEquals(View.VISIBLE, createPost.findViewById(R.id.layoutPhotoEmpty).getVisibility());
            assertEquals(View.GONE, createPost.findViewById(R.id.cardPostPreview).getVisibility());
            onView(withId(R.id.cardPickImage)).check(matches(isDisplayed()));
            onView(withId(R.id.layoutPhotoEmpty)).check(matches(isDisplayed()));
            FeatureUiTestSupport.capture("cluster8-create-post-camera");
        } finally {
            try {
                FeatureUiTestSupport.close(createPost);
            } finally {
                FeatureUiTestSupport.restorePreferences(draftPrefsName, originalDraft);
            }
        }
    }

    private String activeDraftPreferencesName() {
        FirebaseUser user = new FirebaseAuthGateway(context).getCurrentUser();
        if (user == null || user.getUid().isEmpty()) {
            return "post_draft_v1";
        }
        String identity = FirebaseApp.getInstance().getOptions().getProjectId() + ":" + user.getUid();
        return "post_draft_v1_" + Base64.encodeToString(
                identity.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP | Base64.URL_SAFE);
    }
}
