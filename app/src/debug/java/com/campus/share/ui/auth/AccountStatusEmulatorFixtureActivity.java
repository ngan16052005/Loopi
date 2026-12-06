package com.campus.share.ui.auth;

import android.content.Intent;

import com.campus.share.ui.profile.ProfileEmulatorFixtureActivity;
import com.google.firebase.FirebaseApp;
import com.google.firebase.firestore.FirebaseFirestore;

/** Debug-only account summary; every account operation stays on a named local emulator app. */
public final class AccountStatusEmulatorFixtureActivity extends AccountStatusActivity {
    public static String namedAppName;

    @Override
    protected FirebaseApp accountFirebaseApp() {
        if (namedAppName == null || !namedAppName.startsWith("loopi-profile-ui-")) {
            throw new IllegalStateException("A named account UI emulator fixture is required.");
        }
        FirebaseApp app = FirebaseApp.getInstance(namedAppName);
        FirebaseFirestore database = FirebaseFirestore.getInstance(app);
        if (!"demo-loopi-rules".equals(app.getOptions().getProjectId())
                || !"127.0.0.1:8080".equals(database.getFirestoreSettings().getHost())
                || database.getFirestoreSettings().isSslEnabled()) {
            throw new IllegalStateException("Account UI fixture must use the local Firestore emulator.");
        }
        return app;
    }

    @Override
    protected Intent profileEditorIntent() {
        if (!accountFirebaseApp().getName().equals(ProfileEmulatorFixtureActivity.namedAppName)) {
            throw new IllegalStateException("The profile editor must use the same named account.");
        }
        return new Intent(this, ProfileEmulatorFixtureActivity.class);
    }
}
