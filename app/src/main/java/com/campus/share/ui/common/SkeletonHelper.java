package com.campus.share.ui.common;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Lightweight zero-dependency skeleton pulse controller for loading states.
 * Automatically stops animations when hidden or detached from the window.
 */
public final class SkeletonHelper {

    private static final float MIN_ALPHA = 0.42f;
    private static final float MAX_ALPHA = 1.0f;
    private static final long PULSE_DURATION_MS = 760L;
    private static final AccelerateDecelerateInterpolator PULSE_INTERPOLATOR =
            new AccelerateDecelerateInterpolator();

    private static final Map<View, ObjectAnimator> ACTIVE_ANIMATORS = new WeakHashMap<>();
    private static final View.OnAttachStateChangeListener DETACH_CLEANUP =
            new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(@NonNull View v) {}

                @Override
                public void onViewDetachedFromWindow(@NonNull View v) {
                    v.removeOnAttachStateChangeListener(this);
                    stop(v);
                }
            };

    private SkeletonHelper() {}

    /** Shows or hides a skeleton container and starts/stops its subtle breathing pulse. */
    public static void setVisible(@Nullable View skeletonView, boolean visible) {
        if (skeletonView == null) return;
        if (!visible) {
            stop(skeletonView);
            skeletonView.setVisibility(View.GONE);
            return;
        }
        skeletonView.setVisibility(View.VISIBLE);
        boolean animationsEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? ValueAnimator.areAnimatorsEnabled()
                : Settings.Global.getFloat(skeletonView.getContext().getContentResolver(),
                        Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
        if (!animationsEnabled) {
            stop(skeletonView);
            return;
        }
        ObjectAnimator existing = ACTIVE_ANIMATORS.get(skeletonView);
        if (existing != null && existing.isStarted()) return;

        ObjectAnimator pulse = ObjectAnimator.ofFloat(skeletonView, View.ALPHA, MAX_ALPHA, MIN_ALPHA);
        pulse.setDuration(PULSE_DURATION_MS);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.setInterpolator(PULSE_INTERPOLATOR);
        ACTIVE_ANIMATORS.put(skeletonView, pulse);

        skeletonView.removeOnAttachStateChangeListener(DETACH_CLEANUP);
        skeletonView.addOnAttachStateChangeListener(DETACH_CLEANUP);
        pulse.start();
    }

    /** Cancels any active skeleton animation and restores full alpha. */
    public static void stop(@Nullable View skeletonView) {
        if (skeletonView == null) return;
        skeletonView.removeOnAttachStateChangeListener(DETACH_CLEANUP);
        ObjectAnimator animator = ACTIVE_ANIMATORS.remove(skeletonView);
        if (animator != null) {
            animator.cancel();
        }
        skeletonView.setAlpha(MAX_ALPHA);
    }
}
