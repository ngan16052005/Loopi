package com.campus.share;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.EditText;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.data.MockDataRepository;
import com.campus.share.data.NotificationCenterStore;
import com.campus.share.model.NotificationEntry;
import com.campus.share.model.PostItem;
import com.campus.share.ui.post.CreatePostActivity;
import com.google.gson.Gson;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class EditPostUiTest {
    @org.junit.Before
    public void requireGuestFixture() {
        org.junit.Assume.assumeTrue("Local listing tests must preserve any signed-in account",
                com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() == null);
    }

    private static final String POST_ID = "ui_edit_post_test";
    private static final String EDIT_DRAFT = "post_edit_draft_" + POST_ID;

    @Test
    public void editPreviewUpdatesExistingPostAndKeepsRelatedState() throws Exception {
        android.app.Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
        Context context = FeatureUiTestSupport.context();
        SharedPreferences chatPrefs = context.getSharedPreferences("loopi_chat_ui", Context.MODE_PRIVATE);
        Map<String, ?> originalChatPrefs = new HashMap<>(chatPrefs.getAll());
        Map<String, ?> originalEditDraft = new HashMap<>(
                context.getSharedPreferences(EDIT_DRAFT, Context.MODE_PRIVATE).getAll());
        SharedPreferences notificationPrefs = context.getSharedPreferences(
                "notification_center_v1", Context.MODE_PRIVATE);
        List<NotificationEntry> notifications = NotificationCenterStore.getAll(context);
        // Remove only notifications left by an older run of this dedicated fixture.
        if (notifications.removeIf(entry -> POST_ID.equals(entry.getPostId())
                && "Bài đăng của bạn đã được cập nhật".equals(entry.getTitle())
                && "Phòng gần công viên • Khu vực: Bình Thạnh, TP.HCM".equals(entry.getBody()))) {
            notificationPrefs.edit().putString("entries", new Gson().toJson(notifications)).commit();
        }
        Map<String, ?> originalNotifications = new HashMap<>(notificationPrefs.getAll());
        List<String> photoUris = Arrays.asList(
                "android.resource://com.campus.share/" + R.drawable.figma_asset_08,
                "android.resource://com.campus.share/" + R.drawable.figma_asset_17);
        PostItem original = new PostItem(POST_ID, "Máy chơi game Sony PS4 Slim",
                "Máy còn tốt, kèm một tay cầm và dây nguồn.", "3.200.000 đ", "4.500.000 đ",
                "Quận 3, TP.HCM", "Hôm qua", "Còn hàng", 0xFF2E7D32,
                R.drawable.figma_asset_08, PostItem.PostType.DO_CU,
                "0900000000", "Người đăng kiểm thử", true, photoUris, 1.2f, true, 58);
        Activity form = null;
        boolean postSeeded = false;
        try {
            context.getSharedPreferences(EDIT_DRAFT, Context.MODE_PRIVATE).edit().clear().commit();
            instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
            PostItem leftover = MockDataRepository.findPostById(POST_ID);
            if (leftover != null) {
                assertTrue("A leftover record must be one of this test's own fixtures",
                        "Máy chơi game Sony PS4 Slim".equals(leftover.getTitle())
                                || "Phòng gần công viên".equals(leftover.getTitle()));
                instrumentation.runOnMainSync(() -> {
                    MockDataRepository.deleteConversation(POST_ID);
                    MockDataRepository.deletePost(POST_ID);
                });
            }
            assertTrue("Dedicated edit test ID must be unused",
                    MockDataRepository.findPostById(POST_ID) == null);
            instrumentation.runOnMainSync(() -> {
                MockDataRepository.addPost(original);
                MockDataRepository.toggleSavedPost(original);
                MockDataRepository.getChatMessages(POST_ID, original.getContactName(), original.getTitle());
            });
            postSeeded = true;
            int messageCount = MockDataRepository.getChatMessages(
                    POST_ID, original.getContactName(), original.getTitle()).size();

            Intent intent = new Intent(context, CreatePostActivity.class).putExtra("EDIT_POST_ID", POST_ID);
            form = FeatureUiTestSupport.open(intent);
            Activity editForm = form;
            assertEquals("Chỉnh sửa tin", ((android.widget.TextView)
                    form.findViewById(R.id.tvCreatePostHeader)).getText().toString());
            assertEquals(original.getTitle(), field(form, R.id.etPostTitle).getText().toString());
            assertEquals(original.getLocation(), field(form, R.id.etPostLocation).getText().toString());
            assertEquals(original.getContactPhone(), field(form, R.id.etContactPhone).getText().toString());
            assertEquals(2, original.getImageUris().size());
            FeatureUiTestSupport.capture("edit-post-form");

            onView(withId(R.id.btnChoosePostType)).perform(scrollTo(), click());
            onView(withText("Phòng trọ")).inRoot(isDialog()).perform(click());
            instrumentation.runOnMainSync(() -> {
                field(editForm, R.id.etPostTitle).setText("Phòng gần công viên");
                field(editForm, R.id.etPostPrice).setText("2500000");
                field(editForm, R.id.etPostDesc).setText("Phòng khép kín, có ban công và chỗ để xe.");
                field(editForm, R.id.etPostLocation).setText("Bình Thạnh, TP.HCM");
            });
            closeSoftKeyboard();
            assertEquals("Editing should not mutate the original listing before confirmation",
                    "Máy chơi game Sony PS4 Slim", MockDataRepository.findPostById(POST_ID).getTitle());

            instrumentation.runOnMainSync(() -> editForm.findViewById(R.id.btnSubmitPost).performClick());
            onView(withText("Lưu thay đổi")).inRoot(isDialog()).perform(click());
            instrumentation.waitForIdleSync();

            PostItem updated = MockDataRepository.findPostById(POST_ID);
            assertNotNull(updated);
            assertEquals("Editing must preserve the listing ID", POST_ID, updated.getId());
            assertEquals("Phòng gần công viên", updated.getTitle());
            assertEquals("2500000 đ/tháng", updated.getPrice());
            assertEquals("Changing a listing category must clear its old category price", "", updated.getOldPrice());
            assertEquals(PostItem.PostType.NHA_TRO, updated.getPostType());
            assertEquals("Còn phòng", updated.getStatusTag());
            assertTrue(updated.isOwnedByCurrentUser());
            assertEquals(58, updated.getViewCount());
            assertTrue(updated.isVipPost());
            assertEquals(photoUris, updated.getImageUris());
            assertTrue(MockDataRepository.isPostSaved(POST_ID));
            assertEquals(messageCount, MockDataRepository.getChatMessages(
                    POST_ID, updated.getContactName(), updated.getTitle()).size());
            MockDataRepository.boostPostToTop(POST_ID);
            assertEquals("Moving a post must not fabricate views", 58,
                    MockDataRepository.findPostById(POST_ID).getViewCount());
            assertTrue(MockDataRepository.getRoomRentalPosts().stream()
                    .anyMatch(post -> POST_ID.equals(post.getId())));
            assertFalse(MockDataRepository.getSecondHandPosts().stream()
                    .anyMatch(post -> POST_ID.equals(post.getId())));
            assertEquals(1, (int) MockDataRepository.getAllPosts().stream()
                    .filter(post -> POST_ID.equals(post.getId())).count());
        } finally {
            FeatureUiTestSupport.close(form);
            if (postSeeded) {
                instrumentation.runOnMainSync(() -> {
                    MockDataRepository.deleteConversation(POST_ID);
                    MockDataRepository.deletePost(POST_ID);
                });
            }
            FeatureUiTestSupport.restorePreferences("loopi_chat_ui", originalChatPrefs);
            FeatureUiTestSupport.restorePreferences(EDIT_DRAFT, originalEditDraft);
            FeatureUiTestSupport.restorePreferences("notification_center_v1", originalNotifications);
        }
    }

    @Test
    public void invalidEditRequestsLeaveCreateDraftUntouched() {
        android.app.Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
        Context context = FeatureUiTestSupport.context();
        SharedPreferences draft = context.getSharedPreferences("post_draft_v1", Context.MODE_PRIVATE);
        Map<String, ?> originalDraft = new HashMap<>(draft.getAll());
        Activity form = null;
        try {
            instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
            draft.edit().putString("title", "Bản nháp cần giữ lại")
                    .putString("description", "Nội dung đang soạn chưa đăng").commit();
            Map<String, ?> expectedDraft = new HashMap<>(draft.getAll());
            String missingId = "ui_edit_post_missing_test";
            assertTrue(MockDataRepository.findPostById(missingId) == null);
            PostItem unowned = MockDataRepository.getAllPosts().stream()
                    .filter(post -> !post.isOwnedByCurrentUser()).findFirst().orElse(null);
            assertNotNull("A public listing is needed to verify edit permissions", unowned);
            for (String postId : Arrays.asList(missingId, unowned.getId())) {
                form = FeatureUiTestSupport.open(new Intent(context, CreatePostActivity.class)
                        .putExtra("EDIT_POST_ID", postId));
                assertTrue("Invalid edit request must close the form", form.isFinishing()
                        || form.isDestroyed());
                FeatureUiTestSupport.close(form);
                form = null;
                assertEquals("Rejected edit must not overwrite the new-post draft",
                        expectedDraft, draft.getAll());
            }
        } finally {
            FeatureUiTestSupport.close(form);
            FeatureUiTestSupport.restorePreferences("post_draft_v1", originalDraft);
        }
    }

    private EditText field(Activity activity, int id) {
        return activity.findViewById(id);
    }
}
