package com.campus.share.ui.common;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import com.campus.share.R;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.ui.auth.LoginActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** Shared surface, typography and actions for Loopi forms and confirmations. */
public final class LoopiDialogs {
    private LoopiDialogs() {}

    public static MaterialAlertDialogBuilder builder(Context context) {
        return new MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Loopi_Dialog);
    }

    public static MaterialAlertDialogBuilder destructive(Context context) {
        return new MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Loopi_Dialog_Destructive);
    }

    public static boolean isSignedIn(Context context) {
        if (context == null) return false;
        try {
            return new FirebaseAuthGateway(context).getCurrentUser() != null;
        } catch (IllegalStateException ignored) {
            return false;
        }
    }

    /** Returns true if signed in; otherwise presents a login-required prompt and returns false. */
    public static boolean requireSignIn(Context context, String title, String message) {
        if (isSignedIn(context)) return true;
        showSignInPrompt(context, title, message);
        return false;
    }

    public static void showSignInPrompt(Context context, String title, String message) {
        if (context == null) return;
        if (context instanceof Activity) {
            Activity activity = (Activity) context;
            if (activity.isFinishing() || activity.isDestroyed()) return;
        }
        builder(context)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Đăng nhập", (dialog, which) ->
                        context.startActivity(new Intent(context, LoginActivity.class)))
                .setNegativeButton("Để sau", null)
                .show();
    }
}
