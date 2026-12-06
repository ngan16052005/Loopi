package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.ui.post.CreatePostActivity;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.Map;

import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Checks invalid input and draft recovery without creating a marketplace post. */
@RunWith(AndroidJUnit4.class)
public class PostFormUiTest {
    @org.junit.Before
    public void requireGuestFixture() {
        org.junit.Assume.assumeTrue("Local draft tests must preserve any signed-in account",
                com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() == null);
    }

    @Test
    public void validationAndCategoryChangesPreserveTheDraft() throws Exception {
        Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
        SharedPreferences draft = FeatureUiTestSupport.context()
                .getSharedPreferences("post_draft_v1", Context.MODE_PRIVATE);
        Map<String, ?> originalDraft = new HashMap<>(draft.getAll());
        Activity activity = null;
        try {
            assertTrue(draft.edit().clear().commit());
            activity = FeatureUiTestSupport.open(CreatePostActivity.class);
            FeatureUiTestSupport.capture("post-form");
            Activity form = activity;
            instrumentation.runOnMainSync(() -> {
                assertEquals(View.GONE, form.findViewById(R.id.btnSelectSamplePhoto).getVisibility());
                assertEquals(View.GONE, form.findViewById(R.id.btnChangeSamplePhoto).getVisibility());
                assertEquals(View.GONE, form.findViewById(R.id.layoutRoomStatusChoice).getVisibility());
                assertEquals("Ví dụ: Tủ lạnh Aqua 90L", field(form, R.id.etPostTitle).getHint().toString());
                form.findViewById(R.id.btnSubmitPost).performClick();
                assertEquals(View.VISIBLE, form.findViewById(R.id.tvErrorTitle).getVisibility());
                assertTrue(field(form, R.id.etPostTitle).hasFocus());
                assertTrue(field(form, R.id.etPostTitle).isActivated());
                assertEquals(View.GONE, form.findViewById(R.id.btnSelectSamplePhoto).getVisibility());
                assertEquals(View.GONE, form.findViewById(R.id.btnChangeSamplePhoto).getVisibility());
                assertFalse(form.isFinishing());
            });
            instrumentation.waitForIdleSync();
            FeatureUiTestSupport.capture("post-form-error");

            instrumentation.runOnMainSync(() -> {
                field(form, R.id.etPostTitle).setText("Phòng trọ nháp kiểm tra giao diện");
                assertEquals(View.GONE, form.findViewById(R.id.tvErrorTitle).getVisibility());
                assertFalse(field(form, R.id.etPostTitle).isActivated());
            });
            closeSoftKeyboard();
            chooseCategory(instrumentation, form, "Cần tìm đồ thất lạc");
            instrumentation.runOnMainSync(() -> {
                assertEquals("", field(form, R.id.etPostPrice).getText().toString());
                assertEquals("Ví dụ: Xin cảm ơn và hậu tạ / 500.000 đ",
                        field(form, R.id.etPostPrice).getHint().toString());
            });
            chooseCategory(instrumentation, form, "Thanh lý đồ cũ");
            instrumentation.runOnMainSync(() -> field(form, R.id.etPostPrice).setText("2500000"));
            chooseCategory(instrumentation, form, "Phòng trọ");
            instrumentation.runOnMainSync(() -> {
                assertEquals("Phòng trọ", label(form, R.id.btnChoosePostType));
                assertEquals(View.VISIBLE, form.findViewById(R.id.layoutRoomStatusChoice).getVisibility());
                assertTrue(field(form, R.id.etPostPrice).isEnabled());
                assertEquals("2500000", field(form, R.id.etPostPrice).getText().toString());
                assertEquals("Giá thuê / tháng (VNĐ) *", label(form, R.id.tvPriceLabel));
            });
            chooseCategory(instrumentation, form, "Cần tìm đồ thất lạc");
            instrumentation.runOnMainSync(() -> {
                assertEquals("Cần tìm đồ thất lạc", label(form, R.id.btnChoosePostType));
                assertEquals(View.GONE, form.findViewById(R.id.layoutRoomStatusChoice).getVisibility());
                assertTrue(field(form, R.id.etPostPrice).isEnabled());
                assertEquals("2500000", field(form, R.id.etPostPrice).getText().toString());
                assertFalse("Xin cảm ơn và hậu tạ".equals(field(form, R.id.etPostPrice).getText().toString()));
                assertEquals("Ví dụ: Xin cảm ơn và hậu tạ / 500.000 đ",
                        field(form, R.id.etPostPrice).getHint().toString());
            });
            chooseCategory(instrumentation, form, "Phòng trọ");
            instrumentation.runOnMainSync(() -> {
                assertEquals("2500000", field(form, R.id.etPostPrice).getText().toString());
                assertEquals("Giá thuê / tháng (VNĐ) *", label(form, R.id.tvPriceLabel));
                assertEquals(View.VISIBLE, form.findViewById(R.id.layoutRoomStatusChoice).getVisibility());
            });

            activity = FeatureUiTestSupport.recreate(activity);
            Activity restoredForm = activity;
            instrumentation.runOnMainSync(() -> {
                assertEquals("Phòng trọ nháp kiểm tra giao diện",
                        field(restoredForm, R.id.etPostTitle).getText().toString());
                assertEquals("2500000", field(restoredForm, R.id.etPostPrice).getText().toString());
                assertEquals("Phòng trọ", label(restoredForm, R.id.btnChoosePostType));
                assertEquals("Giá thuê / tháng (VNĐ) *", label(restoredForm, R.id.tvPriceLabel));
                assertEquals(View.VISIBLE, restoredForm.findViewById(R.id.layoutRoomStatusChoice).getVisibility());
                assertEquals(View.GONE, restoredForm.findViewById(R.id.btnSelectSamplePhoto).getVisibility());
                assertEquals(View.GONE, restoredForm.findViewById(R.id.btnChangeSamplePhoto).getVisibility());
                assertFalse(restoredForm.isFinishing());
            });
        } finally {
            try {
                FeatureUiTestSupport.close(activity);
            } finally {
                FeatureUiTestSupport.restorePreferences("post_draft_v1", originalDraft);
            }
        }
    }

    @Test
    public void guestCommunityPillarSubmitPromptsLoginAndPreservesDraft() throws Exception {
        Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
        SharedPreferences draft = FeatureUiTestSupport.context()
                .getSharedPreferences("post_draft_v1", Context.MODE_PRIVATE);
        Map<String, ?> originalDraft = new HashMap<>(draft.getAll());
        Activity activity = null;
        try {
            assertTrue(draft.edit().clear().commit());
            activity = FeatureUiTestSupport.open(CreatePostActivity.class);
            Activity form = activity;
            chooseCategory(instrumentation, form, "Phòng trọ");
            instrumentation.runOnMainSync(() -> {
                field(form, R.id.etPostTitle).setText("Phòng trọ khép kín kiểm thử đăng nhập");
                field(form, R.id.etPostPrice).setText("2400000");
                field(form, R.id.etPostDesc).setText("Phòng rộng rãi có ban công và chỗ để xe miễn phí.");
                field(form, R.id.etPostLocation).setText("Cầu Giấy, Hà Nội");
                field(form, R.id.etContactName).setText("Khách kiểm thử");
                field(form, R.id.etContactPhone).setText("0912345678");
                form.findViewById(R.id.btnSubmitPost).performClick();
            });
            onView(withText("Đăng tin")).inRoot(isDialog()).perform(click());
            instrumentation.waitForIdleSync();

            onView(withText("Đăng nhập để đăng tin")).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText("Để sau")).inRoot(isDialog()).perform(click());
            instrumentation.waitForIdleSync();
            assertFalse(form.isFinishing());
            assertEquals("Phòng trọ khép kín kiểm thử đăng nhập",
                    field(form, R.id.etPostTitle).getText().toString());
        } finally {
            try {
                FeatureUiTestSupport.close(activity);
            } finally {
                FeatureUiTestSupport.restorePreferences("post_draft_v1", originalDraft);
            }
        }
    }

    private void chooseCategory(Instrumentation instrumentation, Activity form, String categoryLabel) {
        instrumentation.runOnMainSync(() -> form.findViewById(R.id.btnChoosePostType).performClick());
        onView(withText(categoryLabel)).inRoot(isDialog()).perform(click());
        instrumentation.waitForIdleSync();
    }

    private EditText field(Activity activity, int id) {
        return activity.findViewById(id);
    }

    private String label(Activity activity, int id) {
        return ((TextView) activity.findViewById(id)).getText().toString();
    }
}
