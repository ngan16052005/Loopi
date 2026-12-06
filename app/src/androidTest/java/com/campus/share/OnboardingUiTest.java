package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.getstarted.GetStartedActivity;
import com.campus.share.ui.onboarding.OnboardingActivity;
import com.campus.share.ui.onboarding.OnboardingPrefs;
import com.google.firebase.auth.FirebaseUser;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.Map;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Verifies Loopi onboarding navigation, recreation state, and completion persistence
 * without altering any signed-in Firebase session.
 */
@RunWith(AndroidJUnit4.class)
public class OnboardingUiTest {

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @Test
    public void pagingSurvivesRecreationAndFinishMarksOnboardingCompleted() throws Exception {
        String originalUid = currentUid();
        Map<String, ?> originalPrefs = snapshotOnboardingPrefs();
        clearOnboardingPrefs();
        Activity onboarding = null;
        Instrumentation.ActivityMonitor loginMonitor = instrumentation.addMonitor(
                LoginActivity.class.getName(),
                new Instrumentation.ActivityResult(Activity.RESULT_OK, null),
                true);
        try {
            assertFalse(OnboardingPrefs.hasCompleted(context));
            onboarding = FeatureUiTestSupport.open(OnboardingActivity.class);
            FeatureUiTestSupport.capture("onboarding-page1");

            onView(withId(R.id.tvPageCurrent)).check(matches(withText("1")));
            onView(withId(R.id.tvNext)).check(matches(withText("Tiếp tục")));
            onView(withText(context.getString(R.string.onboarding_page1_title))).check(matches(isDisplayed()));
            assertFalse("First page must hide back button",
                    onboarding.findViewById(R.id.tvPrev).isShown());

            onView(withId(R.id.tvNext)).perform(click());
            instrumentation.waitForIdleSync();
            onView(withId(R.id.tvPageCurrent)).check(matches(withText("2")));
            onView(withText(context.getString(R.string.onboarding_page2_title))).check(matches(isDisplayed()));
            assertTrue("Middle page must show back button",
                    onboarding.findViewById(R.id.tvPrev).isShown());
            FeatureUiTestSupport.capture("onboarding-page2");

            onboarding = FeatureUiTestSupport.recreate(onboarding);
            onView(withId(R.id.tvPageCurrent)).check(matches(withText("2")));
            onView(withText(context.getString(R.string.onboarding_page2_title))).check(matches(isDisplayed()));

            onView(withId(R.id.tvNext)).perform(click());
            instrumentation.waitForIdleSync();
            onView(withId(R.id.tvPageCurrent)).check(matches(withText("3")));
            onView(withId(R.id.tvNext)).check(matches(withText("Bắt đầu ngay")));
            onView(withText(context.getString(R.string.onboarding_page3_title))).check(matches(isDisplayed()));
            FeatureUiTestSupport.capture("onboarding-page3");

            onView(withId(R.id.tvNext)).perform(click());
            instrumentation.waitForIdleSync();
            assertEquals("Finishing onboarding must navigate to LoginActivity", 1, loginMonitor.getHits());
            assertTrue("Finishing onboarding must persist completed flag",
                    OnboardingPrefs.hasCompleted(context));
            assertEquals(originalUid, currentUid());
        } finally {
            instrumentation.removeMonitor(loginMonitor);
            FeatureUiTestSupport.close(onboarding);
            FeatureUiTestSupport.restorePreferences(OnboardingPrefs.PREFS_NAME, originalPrefs);
        }
    }

    @Test
    public void skipMarksOnboardingCompletedAndGetStartedUsesLoopiButton() throws Exception {
        String originalUid = currentUid();
        Map<String, ?> originalPrefs = snapshotOnboardingPrefs();
        clearOnboardingPrefs();
        Activity onboarding = null;
        Activity getStarted = null;
        Instrumentation.ActivityMonitor loginMonitor = instrumentation.addMonitor(
                LoginActivity.class.getName(),
                new Instrumentation.ActivityResult(Activity.RESULT_OK, null),
                true);
        try {
            onboarding = FeatureUiTestSupport.open(OnboardingActivity.class);
            onView(withId(R.id.tvSkip)).perform(click());
            instrumentation.waitForIdleSync();
            assertEquals("Skipping onboarding must navigate to LoginActivity", 1, loginMonitor.getHits());
            assertTrue("Skipping onboarding must persist completed flag",
                    OnboardingPrefs.hasCompleted(context));

            getStarted = FeatureUiTestSupport.open(GetStartedActivity.class);
            onView(withId(R.id.btnGetStarted)).check(matches(isDisplayed()));
            assertEquals("Khám phá ngay",
                    ((TextView) getStarted.findViewById(R.id.btnGetStarted)).getText().toString());
            FeatureUiTestSupport.capture("get-started");
            assertEquals(originalUid, currentUid());
        } finally {
            instrumentation.removeMonitor(loginMonitor);
            FeatureUiTestSupport.close(onboarding);
            FeatureUiTestSupport.close(getStarted);
            FeatureUiTestSupport.restorePreferences(OnboardingPrefs.PREFS_NAME, originalPrefs);
        }
    }

    private Map<String, ?> snapshotOnboardingPrefs() {
        SharedPreferences prefs = context.getSharedPreferences(OnboardingPrefs.PREFS_NAME, Context.MODE_PRIVATE);
        return new HashMap<>(prefs.getAll());
    }

    private void clearOnboardingPrefs() {
        context.getSharedPreferences(OnboardingPrefs.PREFS_NAME, Context.MODE_PRIVATE)
                .edit().clear().commit();
    }

    private String currentUid() {
        FirebaseUser user = new FirebaseAuthGateway(context).getCurrentUser();
        return user == null ? "" : user.getUid();
    }
}
