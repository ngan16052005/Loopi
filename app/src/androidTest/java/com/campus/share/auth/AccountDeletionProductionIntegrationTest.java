package com.campus.share.auth;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Production opt-in; only a newly created named QA session is deleted. */
@RunWith(AndroidJUnit4.class)
public final class AccountDeletionProductionIntegrationTest {
    @Test public void freshNamedQaAccountWaitsForServerCleanupAndPreservesDefaultSession() throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        assumeTrue("Production account deletion requires both explicit opt-ins",
                "true".equals(args.getString("loopiLiveProduction"))
                        && "true".equals(args.getString("loopiLiveAccountDeletion")));
        assertFalse(args.containsKey("loopiLiveStaging"));
        assertFalse(args.containsKey("loopiLocalMarketplace"));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("com.campus.share", context.getPackageName());
        FirebaseOptions options = FirebaseOptions.fromResource(context);
        assertNotNull(options);
        assertEquals("campusshare-bfa0b", options.getProjectId());
        FirebaseUser defaultUser = FirebaseAuth.getInstance().getCurrentUser();
        String appName = "qa-account-delete-android-" + UUID.randomUUID();
        FirebaseApp app = FirebaseApp.initializeApp(context, options, appName);
        FirebaseAuth namedAuth = FirebaseAuth.getInstance(app);
        String password = "Loopi7!" + UUID.randomUUID();
        FirebaseUser user = await(namedAuth.createUserWithEmailAndPassword(appName + "@example.invalid", password)).getUser();
        assertNotNull(user);
        String uid = user.getUid();
        Log.i("LoopiDeletionLive", new JSONObject().put("projectId", options.getProjectId())
                .put("appName", appName).put("uid", uid).put("email", user.getEmail()).toString());
        boolean deleted = false;
        try {
            assertSame(defaultUser, FirebaseAuth.getInstance().getCurrentUser());
            FirebaseAuthGateway gateway = new FirebaseAuthGateway(context, app);
            await(gateway.deleteAccount(password));
            deleted = true;
            assertNull("Auth should be removed only after the server drain succeeds", namedAuth.getCurrentUser());
            assertSame("Deleting the named QA account must preserve the default user",
                    defaultUser, FirebaseAuth.getInstance().getCurrentUser());
            Log.i("LoopiDeletionLive", "Completed server cleanup and Auth deletion for QA uid=" + uid);
        } finally {
            assertSame(defaultUser, FirebaseAuth.getInstance().getCurrentUser());
            // Never bypass a failed server drain by calling user.delete() in teardown.
            if (deleted) app.delete();
            else Log.w("LoopiDeletionLive", "Incomplete disposable QA deletion retained for safe recovery; uid=" + uid);
        }
    }

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 100, TimeUnit.SECONDS);
    }
}
