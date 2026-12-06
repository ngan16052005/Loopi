package com.campus.share;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.EditText;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.ui.post.CreatePostActivity;
import com.google.firebase.auth.FirebaseAuth;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

/** Uses only guest UI; never signs out or changes the device's Firebase account. */
@RunWith(AndroidJUnit4.class)
public class PostDraftScopeUiTest {
    @Test
    public void viewRestorationAcceptsOnlyTheDraftOwner() throws Exception {
        assumeTrue("Leave any existing account session untouched",
                FirebaseAuth.getInstance().getCurrentUser() == null);
        SharedPreferences preferences = FeatureUiTestSupport.context()
                .getSharedPreferences("post_draft_v1", Context.MODE_PRIVATE);
        Map<String, ?> original = new HashMap<>(preferences.getAll());
        Activity activity = null;
        try {
            activity = FeatureUiTestSupport.open(CreatePostActivity.class);
            Activity form = activity;
            Method save = CreatePostActivity.class.getDeclaredMethod("onSaveInstanceState", Bundle.class);
            Method restore = CreatePostActivity.class.getDeclaredMethod("onRestoreInstanceState", Bundle.class);
            save.setAccessible(true);
            restore.setAccessible(true);
            FeatureUiTestSupport.instrumentation().runOnMainSync(() -> {
                EditText title = form.findViewById(R.id.etPostTitle);
                EditText phone = form.findViewById(R.id.etContactPhone);
                Bundle state = new Bundle();
                try {
                    title.setText("Bản nháp đã lưu");
                    phone.setText("0901234567");
                    save.invoke(form, state);
                    title.setText("Nội dung hiện tại");
                    phone.setText("0987654321");
                    restore.invoke(form, state);
                    assertEquals("Bản nháp đã lưu", title.getText().toString());
                    assertEquals("0901234567", phone.getText().toString());

                    title.setText("Bản nháp của tài khoản hiện tại");
                    phone.setText("0987654321");
                    state.putString("post_owner_scope", "another-account-draft");
                    restore.invoke(form, state);
                    assertEquals("Bản nháp của tài khoản hiện tại", title.getText().toString());
                    assertEquals("0987654321", phone.getText().toString());
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError(error);
                }
            });
        } finally {
            try {
                FeatureUiTestSupport.close(activity);
            } finally {
                FeatureUiTestSupport.restorePreferences("post_draft_v1", original);
            }
        }
    }
}
