package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.widget.EditText;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.data.MockDataRepository;
import com.campus.share.ui.profile.ProfileActivity;
import com.google.android.material.textfield.TextInputLayout;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Profile validation and unsaved form restoration without changing account data. */
@RunWith(AndroidJUnit4.class)
public class ProfileUiTest {
    @org.junit.Before
    public void requireGuestFixture() {
        org.junit.Assume.assumeTrue("Local profile tests must preserve any signed-in account",
                com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() == null);
    }

    @Test
    public void invalidFieldsStayEditableAndUnsavedFormSurvivesRecreation() throws Exception {
        Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
        instrumentation.runOnMainSync(() -> MockDataRepository.init(FeatureUiTestSupport.context()));
        String originalName = MockDataRepository.getUserName();
        String originalPhone = MockDataRepository.getUserPhone();
        String originalEmail = MockDataRepository.getUserEmail();
        String originalAddress = MockDataRepository.getUserAddress();
        String originalCity = MockDataRepository.getUserCity();
        Activity activity = FeatureUiTestSupport.open(ProfileActivity.class);
        try {
            FeatureUiTestSupport.capture("profile-form");
            Activity form = activity;
            instrumentation.runOnMainSync(() -> {
                field(form, R.id.etAccountHolder).setText("");
                form.findViewById(R.id.btnSaveProfile).performClick();
                assertEquals("Vui lòng nhập tên hiển thị", error(form, R.id.inputProfileName));
                assertTrue(field(form, R.id.etAccountHolder).hasFocus());
                assertFalse(form.isFinishing());
            });
            instrumentation.waitForIdleSync();
            FeatureUiTestSupport.capture("profile-form-error");

            instrumentation.runOnMainSync(() -> {
                field(form, R.id.etAccountHolder).setText("Loopi UI Test");
                assertNull(error(form, R.id.inputProfileName));
                field(form, R.id.etPincode).setText("12");
                form.findViewById(R.id.btnSaveProfile).performClick();
                assertEquals("Số điện thoại cần từ 9 đến 11 chữ số", error(form, R.id.inputProfilePhone));
                assertTrue(field(form, R.id.etPincode).hasFocus());
                field(form, R.id.etPincode).setText("0900000000");
                assertNull(error(form, R.id.inputProfilePhone));
                field(form, R.id.etProfileEmail).setText("invalid-email");
                form.findViewById(R.id.btnSaveProfile).performClick();
                assertEquals("Vui lòng nhập email hợp lệ", error(form, R.id.inputProfileEmail));
                assertTrue(field(form, R.id.etProfileEmail).hasFocus());
                assertFalse(form.isFinishing());
                field(form, R.id.etProfileEmail).setText("draft@example.test");
                assertNull(error(form, R.id.inputProfileEmail));
                field(form, R.id.etAddress).setText("Địa chỉ nháp chưa lưu");
                field(form, R.id.etCity).setText("Thành phố nháp");
            });

            activity = FeatureUiTestSupport.recreate(activity);
            Activity restoredForm = activity;
            instrumentation.runOnMainSync(() -> {
                assertEquals("Loopi UI Test", field(restoredForm, R.id.etAccountHolder).getText().toString());
                assertEquals("0900000000", field(restoredForm, R.id.etPincode).getText().toString());
                assertEquals("draft@example.test", field(restoredForm, R.id.etProfileEmail).getText().toString());
                assertEquals("Địa chỉ nháp chưa lưu", field(restoredForm, R.id.etAddress).getText().toString());
                assertEquals("Thành phố nháp", field(restoredForm, R.id.etCity).getText().toString());
            });
            assertEquals(originalName, MockDataRepository.getUserName());
            assertEquals(originalPhone, MockDataRepository.getUserPhone());
            assertEquals(originalEmail, MockDataRepository.getUserEmail());
            assertEquals(originalAddress, MockDataRepository.getUserAddress());
            assertEquals(originalCity, MockDataRepository.getUserCity());
        } finally {
            FeatureUiTestSupport.close(activity);
        }
    }

    private EditText field(Activity activity, int id) {
        return activity.findViewById(id);
    }

    private CharSequence error(Activity activity, int id) {
        return ((TextInputLayout) activity.findViewById(id)).getError();
    }
}
