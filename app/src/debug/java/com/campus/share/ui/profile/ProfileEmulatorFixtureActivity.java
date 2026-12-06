package com.campus.share.ui.profile;

import android.widget.TextView;

import com.campus.share.R;
import com.google.firebase.FirebaseApp;
import com.google.firebase.firestore.FirebaseFirestore;

/** Debug-only, non-exported entry point for a named local-emulator account. */
public final class ProfileEmulatorFixtureActivity extends ProfileActivity {
    public static String namedAppName;
    public static String authEmailBeforeStart;

    @Override
    protected FirebaseApp profileFirebaseApp() {
        if (namedAppName == null || !namedAppName.startsWith("loopi-profile-ui-")) {
            throw new IllegalStateException("A named profile UI emulator fixture is required.");
        }
        FirebaseApp app = FirebaseApp.getInstance(namedAppName);
        FirebaseFirestore database = FirebaseFirestore.getInstance(app);
        if (!"demo-loopi-rules".equals(app.getOptions().getProjectId())
                || !"127.0.0.1:8080".equals(database.getFirestoreSettings().getHost())
                || database.getFirestoreSettings().isSslEnabled()) {
            throw new IllegalStateException("Profile UI fixture must use the local Firestore emulator.");
        }
        return app;
    }

    @Override
    protected void onStart() {
        TextView email = findViewById(R.id.tvProfileAuthEmail);
        authEmailBeforeStart = email == null ? null : email.getText().toString();
        super.onStart();
    }
}
