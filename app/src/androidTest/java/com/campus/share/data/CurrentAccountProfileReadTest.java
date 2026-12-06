package com.campus.share.data;

import android.app.Activity;
import android.os.SystemClock;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.campus.share.FeatureUiTestSupport;
import com.campus.share.R;
import com.campus.share.model.UserProfile;
import com.campus.share.ui.profile.ProfileActivity;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Explicit read-only check for the current account; never creates or saves a profile. */
@RunWith(AndroidJUnit4.class)
public class CurrentAccountProfileReadTest {
    @Test public void currentAccountCanLoadItsProfileAndSeeItsLoginEmail() throws Exception {
        assumeTrue("Read-only live account checks require opt-in", "true".equals(
                InstrumentationRegistry.getArguments().getString("loopiReadCurrentProfile")));
        assertEquals("com.campus.share", FeatureUiTestSupport.context().getPackageName());
        assertEquals("campusshare-bfa0b", FirebaseApp.getInstance().getOptions().getProjectId());
        FirebaseAuth auth = FirebaseAuth.getInstance();
        FirebaseUser user = auth.getCurrentUser();
        assumeTrue("Leave the login screen unchanged when no current account exists", user != null);
        String uid = user.getUid();
        String email = user.getEmail();
        UserProfile profile = Tasks.await(new UserProfileRepository().load(uid), 35, TimeUnit.SECONDS);
        Activity activity = FeatureUiTestSupport.open(ProfileActivity.class);
        try {
            AtomicBoolean loaded = new AtomicBoolean();
            long deadline = SystemClock.elapsedRealtime() + 35000;
            do {
                FeatureUiTestSupport.instrumentation().runOnMainSync(() -> {
                    TextView identity = activity.findViewById(R.id.tvProfileAuthEmail);
                    assertTrue(identity.getText().toString().contains(email));
                    String button = ((TextView) activity.findViewById(R.id.btnSaveProfile)).getText().toString();
                    loaded.set((profile == null ? "Tạo hồ sơ" : "Lưu thay đổi").equals(button));
                });
                if (!loaded.get()) Thread.sleep(100);
            } while (!loaded.get() && SystemClock.elapsedRealtime() < deadline);
            assertTrue("The current account must load its own profile from the server", loaded.get());
            assertEquals(uid, auth.getCurrentUser().getUid());
            assertEquals(email, auth.getCurrentUser().getEmail());
        } finally {
            FeatureUiTestSupport.close(activity);
        }
    }
}
