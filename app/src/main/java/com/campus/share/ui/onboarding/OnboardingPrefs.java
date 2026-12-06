package com.campus.share.ui.onboarding;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

/**
 * Stores whether the user has already seen or skipped the first-launch onboarding flow.
 */
public final class OnboardingPrefs {

    public static final String PREFS_NAME = "loopi_onboarding_v1";
    private static final String KEY_COMPLETED = "completed";

    private OnboardingPrefs() {
    }

    public static boolean hasCompleted(@NonNull Context context) {
        return hasCompleted(context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE));
    }

    public static boolean hasCompleted(@NonNull SharedPreferences preferences) {
        return preferences.getBoolean(KEY_COMPLETED, false);
    }

    public static void markCompleted(@NonNull Context context) {
        markCompleted(context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE));
    }

    public static void markCompleted(@NonNull SharedPreferences preferences) {
        preferences.edit().putBoolean(KEY_COMPLETED, true).apply();
    }
}
