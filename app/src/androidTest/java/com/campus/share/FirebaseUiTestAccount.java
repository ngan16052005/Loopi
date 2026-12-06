package com.campus.share;

import android.content.Context;
import android.os.Bundle;

import androidx.test.platform.app.InstrumentationRegistry;

import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.data.MarketplaceListingRepository;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.MemoryCacheSettings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** Owns a verified test account and the demo default app required by the production activities. */
final class FirebaseUiTestAccount implements AutoCloseable {
    private static final String PROJECT = "demo-loopi-rules";
    private static final String HOST = "127.0.0.1";

    private static FirebaseAuth auth;
    private static FirebaseFirestore firestore;

    private FirebaseUiTestAccount() {}

    static FirebaseUiTestAccount signIn() throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        assumeTrue("Run npm run test:android:ui to exercise the signed-in UI",
                "true".equals(args.getString("loopiLocalMarketplace"))
                        && "true".equals(args.getString("loopiSignedUi")));
        assertEquals(HOST, args.getString("loopiEmulatorHost"));

        Context context = FeatureUiTestSupport.context();
        if (auth == null) connect(context);
        assertNull("The previous test account must be signed out", auth.getCurrentUser());
        FirebaseUiTestAccount session = new FirebaseUiTestAccount();
        try {
            session.signInVerified(context);
            return session;
        } catch (Exception | AssertionError error) {
            try {
                session.close();
            } catch (Exception cleanupError) {
                error.addSuppressed(cleanupError);
            }
            throw error;
        }
    }

    private static void connect(Context context) {
        FirebaseApp original = FirebaseApp.getInstance();
        assertNull("Use an Android emulator without a signed-in account",
                FirebaseAuth.getInstance(original).getCurrentUser());
        String runId = UUID.randomUUID().toString().replace("-", "");
        FirebaseOptions options = new FirebaseOptions.Builder()
                .setProjectId(PROJECT)
                .setApplicationId("com.campus.share.ui.test." + runId)
                .setApiKey("AIzaSy" + runId + "0")
                .build();

        // The runner gives this group a separate process. Keep one default Firebase app
        // for its lifetime so Firebase's heartbeat DataStore is never recreated in place.
        original.delete();
        FirebaseApp demoApp = FirebaseApp.initializeApp(context, options);
        FirebaseAuth localAuth = FirebaseAuth.getInstance(demoApp);
        localAuth.useEmulator(HOST, 9099);
        firestore = FirebaseFirestore.getInstance(demoApp);
        firestore.useEmulator(HOST, 8080);
        firestore.setFirestoreSettings(new FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build());
        auth = localAuth;
    }

    private void signInVerified(Context context) throws Exception {
        String unique = UUID.randomUUID().toString();
        String email = "ui-flow-" + unique + "@loopi.test";
        String password = "UiFlow!" + unique;
        FirebaseUser newUser = await(auth.createUserWithEmailAndPassword(email, password)).getUser();
        assertNotNull(newUser);
        await(newUser.sendEmailVerification());
        await(auth.applyActionCode(verificationCode(email)));
        auth.signOut();

        FirebaseUser signedIn = await(new FirebaseAuthGateway(context).signIn(email, password)).getUser();
        assertNotNull(signedIn);
        assertEquals(newUser.getUid(), signedIn.getUid());
        assertTrue("Posting requires a verified email", signedIn.isEmailVerified());
    }

    String uid() {
        return auth.getCurrentUser().getUid();
    }

    MarketplaceListingRepository listings() {
        return new MarketplaceListingRepository(firestore);
    }

    @Override
    public void close() throws Exception {
        try {
            FirebaseUser user = auth.getCurrentUser();
            if (user != null) await(user.delete());
        } finally {
            auth.signOut();
        }
    }

    private static String verificationCode(String email) throws Exception {
        URL url = new URL("http://" + HOST + ":9099/emulator/v1/projects/" + PROJECT + "/oobCodes");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        try (InputStream stream = connection.getInputStream();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int size; (size = stream.read(buffer)) != -1; ) bytes.write(buffer, 0, size);
            JSONArray codes = new JSONObject(bytes.toString("UTF-8")).getJSONArray("oobCodes");
            for (int index = 0; index < codes.length(); index++) {
                JSONObject code = codes.getJSONObject(index);
                if (email.equals(code.optString("email"))) return code.getString("oobCode");
            }
            throw new IllegalStateException("Firebase Auth Emulator did not return the verification code");
        } finally {
            connection.disconnect();
        }
    }

    static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 20, TimeUnit.SECONDS);
    }
}
