package com.campus.share.ui.post;

import com.google.firebase.FirebaseApp;
import com.google.firebase.firestore.FirebaseFirestore;

/** Debug-only form using an explicitly configured named local Auth/Firestore/Storage app. */
public final class CreatePostEmulatorFixtureActivity extends CreatePostActivity {
    public static String namedAppName;
    public static boolean storageEmulatorConfigured;
    private FirebaseApp fixtureApp;

    @Override
    protected boolean useFirebasePhotoEmulator() { return true; }

    @Override
    protected FirebaseApp postFirebaseApp() {
        if (fixtureApp != null) return fixtureApp;
        if (namedAppName == null || !namedAppName.startsWith("loopi-listing-photo-form-")
                || !storageEmulatorConfigured) {
            throw new IllegalStateException("A named local photo form fixture is required.");
        }
        FirebaseApp app = FirebaseApp.getInstance(namedAppName);
        FirebaseFirestore database = FirebaseFirestore.getInstance(app);
        if (!"demo-loopi-rules".equals(app.getOptions().getProjectId())
                || !"demo-loopi-rules.appspot.com".equals(app.getOptions().getStorageBucket())
                || !"127.0.0.1:8080".equals(database.getFirestoreSettings().getHost())
                || database.getFirestoreSettings().isSslEnabled()) {
            throw new IllegalStateException("Photo form fixture must use the local demo emulators.");
        }
        fixtureApp = app;
        return fixtureApp;
    }
}
