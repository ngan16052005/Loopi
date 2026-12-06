package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.SystemClock;

import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.test.espresso.Espresso;
import androidx.test.espresso.action.ViewActions;
import androidx.test.espresso.matcher.ViewMatchers;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.material.appbar.AppBarLayout;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public final class FeatureUiTestSupport {
    private FeatureUiTestSupport() {}
    public static Instrumentation instrumentation() {
        return InstrumentationRegistry.getInstrumentation();
    }
    public static Context context() { return instrumentation().getTargetContext(); }
    public static Activity open(Class<? extends Activity> type) {
        return open(new Intent(context(), type));
    }
    public static Activity open(Intent intent) {
        Activity activity = instrumentation().startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation().waitForIdleSync();
        return activity;
    }
    public static void close(Activity activity) {
        if (activity == null) return;
        instrumentation().runOnMainSync(activity::finish);
        // finish() only queues destruction. Named Firebase fixtures must stay alive until
        // onStop/onDestroy have removed their listeners and the main queue is drained.
        AtomicBoolean destroyed = new AtomicBoolean();
        long deadline = SystemClock.elapsedRealtime() + 5000;
        do {
            instrumentation().waitForIdleSync();
            instrumentation().runOnMainSync(() -> destroyed.set(activity.isDestroyed()));
            if (destroyed.get()) break;
            SystemClock.sleep(25);
        } while (SystemClock.elapsedRealtime() < deadline);
        assertTrue("Activity must be destroyed before its test fixture is deleted", destroyed.get());
        instrumentation().waitForIdleSync();
    }
    public static Activity recreate(Activity activity) {
        Instrumentation.ActivityMonitor monitor = instrumentation().addMonitor(activity.getClass().getName(), null, false);
        instrumentation().runOnMainSync(activity::recreate);
        Activity recreated = instrumentation().waitForMonitorWithTimeout(monitor, 5000);
        instrumentation().removeMonitor(monitor);
        assertNotNull("Activity must survive recreation", recreated);
        instrumentation().waitForIdleSync();
        return recreated;
    }
    public static void capture(String name) throws Exception {
        instrumentation().waitForIdleSync();
        Bitmap bitmap = instrumentation().getUiAutomation().takeScreenshot();
        assertNotNull(bitmap);
        String suffix = context().getResources().getConfiguration().fontScale >= 1.3f ? "-large" : "";
        File directory = context().getExternalFilesDir("feature-ui-review");
        try (FileOutputStream output = new FileOutputStream(new File(directory, name + suffix + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
        } finally { bitmap.recycle(); }
    }
    @SuppressWarnings("unchecked")
    public static void restorePreferences(String name, Map<String, ?> original) {
        SharedPreferences.Editor editor = context().getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear();
        for (Map.Entry<String, ?> entry : original.entrySet()) {
            String key = entry.getKey(); Object value = entry.getValue();
            if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Integer) editor.putInt(key, (Integer) value);
            else if (value instanceof Long) editor.putLong(key, (Long) value);
            else if (value instanceof Float) editor.putFloat(key, (Float) value);
            else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Set) editor.putStringSet(key, new HashSet<>((Set<String>) value));
        }
        editor.commit();
    }

    public static void waitForItems(RecyclerView recycler, long timeoutMs) {
        assertNotNull(recycler);
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        AtomicBoolean populated = new AtomicBoolean(false);
        while (SystemClock.elapsedRealtime() < deadline) {
            instrumentation().waitForIdleSync();
            instrumentation().runOnMainSync(() -> populated.set(
                    recycler.getAdapter() != null
                            && recycler.getAdapter().getItemCount() > 0
                            && recycler.findViewHolderForAdapterPosition(0) != null));
            if (populated.get()) return;
            SystemClock.sleep(100);
        }
        instrumentation().waitForIdleSync();
    }

    public static void assertPullToRefreshScrollGuardAndCycle(Activity host,
                                                             int appBarId,
                                                             int swipeId,
                                                             int recyclerId) {
        SwipeRefreshLayout swipe = host.findViewById(swipeId);
        RecyclerView recycler = host.findViewById(recyclerId);
        assertNotNull(swipe);
        assertNotNull(recycler);
        waitForItems(recycler, 15_000);

        AtomicBoolean scrolledDownCanScrollUp = new AtomicBoolean(false);
        instrumentation().runOnMainSync(() -> {
            recycler.scrollBy(0, 600);
            if (recycler.canScrollVertically(-1)) {
                scrolledDownCanScrollUp.set(swipe.canChildScrollUp());
            }
        });
        instrumentation().waitForIdleSync();
        AtomicBoolean canScrollUpNow = new AtomicBoolean(false);
        instrumentation().runOnMainSync(() -> canScrollUpNow.set(recycler.canScrollVertically(-1)));
        if (canScrollUpNow.get() || scrolledDownCanScrollUp.get()) {
            assertTrue("SwipeRefreshLayout must defer while RecyclerView can scroll up",
                    scrolledDownCanScrollUp.get());
        }

        instrumentation().runOnMainSync(() -> {
            if (appBarId != 0) {
                AppBarLayout appBar = host.findViewById(appBarId);
                if (appBar != null) appBar.setExpanded(true, false);
            }
            recycler.scrollToPosition(0);
        });
        instrumentation().waitForIdleSync();
        AtomicBoolean blockedAtTop = new AtomicBoolean(true);
        instrumentation().runOnMainSync(() -> blockedAtTop.set(swipe.canChildScrollUp()));
        org.junit.Assert.assertFalse("SwipeRefreshLayout must allow pull-to-refresh at top",
                blockedAtTop.get());

        Espresso.onView(ViewMatchers.withId(recyclerId)).perform(ViewActions.swipeDown());
        long deadline = SystemClock.elapsedRealtime() + 25_000;
        AtomicBoolean settled = new AtomicBoolean(false);
        while (SystemClock.elapsedRealtime() < deadline) {
            instrumentation().waitForIdleSync();
            instrumentation().runOnMainSync(() -> settled.set(!swipe.isRefreshing()
                    && recycler.getAdapter() != null
                    && recycler.getAdapter().getItemCount() > 0));
            if (settled.get()) break;
            SystemClock.sleep(150);
        }
        assertTrue("SwipeRefreshLayout must finish refreshing and keep feed items", settled.get());
    }
}
