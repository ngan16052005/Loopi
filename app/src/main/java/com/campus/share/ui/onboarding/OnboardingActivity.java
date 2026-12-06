package com.campus.share.ui.onboarding;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.viewpager2.widget.ViewPager2;

import com.campus.share.R;
import com.campus.share.databinding.ActivityOnboardingBinding;
import com.campus.share.ui.auth.LoginActivity;

public class OnboardingActivity extends AppCompatActivity {

    private static final String STATE_CURRENT_PAGE = "onboarding_current_page";
    private static final long DOT_ANIM_DURATION_MS = 180L;

    private ActivityOnboardingBinding binding;
    private OnboardingAdapter.PageItem[] pages;
    private final ValueAnimator[] dotAnimators = new ValueAnimator[3];
    private final AccelerateDecelerateInterpolator dotInterpolator = new AccelerateDecelerateInterpolator();
    private final ViewPager2.OnPageChangeCallback pageChangeCallback = new ViewPager2.OnPageChangeCallback() {
        @Override
        public void onPageSelected(int position) {
            updateIndicators(position, true);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityOnboardingBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        float density = getResources().getDisplayMetrics().density;
        boolean compact = getResources().getConfiguration().screenWidthDp < 360
                || getResources().getConfiguration().fontScale >= 1.3f;
        int horizontalPad = Math.round((compact ? 16 : 20) * density);
        int topBasePad = Math.round((compact ? 8 : 12) * density);
        int bottomBasePad = Math.round((compact ? 12 : 20) * density);
        ViewCompat.setOnApplyWindowInsetsListener(binding.onboardingRoot, (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(horizontalPad, insets.top + topBasePad, horizontalPad, insets.bottom + bottomBasePad);
            return windowInsets;
        });

        pages = new OnboardingAdapter.PageItem[]{
                new OnboardingAdapter.PageItem(
                        R.layout.view_onboarding_preview_feed,
                        getString(R.string.onboarding_page1_title),
                        getString(R.string.onboarding_page1_desc)
                ),
                new OnboardingAdapter.PageItem(
                        R.layout.view_onboarding_preview_groups,
                        getString(R.string.onboarding_page2_title),
                        getString(R.string.onboarding_page2_desc)
                ),
                new OnboardingAdapter.PageItem(
                        R.layout.view_onboarding_preview_chat,
                        getString(R.string.onboarding_page3_title),
                        getString(R.string.onboarding_page3_desc)
                )
        };

        OnboardingAdapter adapter = new OnboardingAdapter(pages);
        binding.viewPagerOnboarding.setAdapter(adapter);

        int initialPage = 0;
        if (savedInstanceState != null) {
            initialPage = Math.max(0, Math.min(pages.length - 1,
                    savedInstanceState.getInt(STATE_CURRENT_PAGE, 0)));
            binding.viewPagerOnboarding.setCurrentItem(initialPage, false);
        }
        updateIndicators(initialPage, false);

        binding.viewPagerOnboarding.registerOnPageChangeCallback(pageChangeCallback);

        binding.tvSkip.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            completeOnboardingAndOpenLogin();
        });

        binding.tvPrev.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            int current = binding.viewPagerOnboarding.getCurrentItem();
            if (current > 0) {
                binding.viewPagerOnboarding.setCurrentItem(current - 1, true);
            }
        });

        binding.tvNext.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            int current = binding.viewPagerOnboarding.getCurrentItem();
            if (current < pages.length - 1) {
                binding.viewPagerOnboarding.setCurrentItem(current + 1, true);
            } else {
                completeOnboardingAndOpenLogin();
            }
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        if (binding != null) {
            outState.putInt(STATE_CURRENT_PAGE, binding.viewPagerOnboarding.getCurrentItem());
        }
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        cancelDotAnimators();
        if (binding != null) {
            binding.viewPagerOnboarding.unregisterOnPageChangeCallback(pageChangeCallback);
            binding.viewPagerOnboarding.setAdapter(null);
            binding = null;
        }
        super.onDestroy();
    }

    private void updateIndicators(int position, boolean animate) {
        if (binding == null) return;
        boolean isLastPage = position == pages.length - 1;
        binding.tvPageCurrent.setText(String.valueOf(position + 1));
        binding.tvSkip.setVisibility(isLastPage ? View.INVISIBLE : View.VISIBLE);
        binding.tvPrev.setVisibility(position == 0 ? View.GONE : View.VISIBLE);
        binding.tvNext.setText(isLastPage ? R.string.onboarding_start : R.string.onboarding_next);

        View[] dots = new View[]{binding.dot1, binding.dot2, binding.dot3};
        float density = getResources().getDisplayMetrics().density;
        int activeWidth = Math.round(28 * density);
        int inactiveWidth = Math.round(8 * density);
        int dotHeight = Math.round(8 * density);

        for (int i = 0; i < dots.length; i++) {
            View dot = dots[i];
            int targetWidth = i == position ? activeWidth : inactiveWidth;
            dot.setBackgroundResource(i == position
                    ? R.drawable.bg_dot_active_loopi
                    : R.drawable.bg_fb_onboard_dot_inactive);

            if (dotAnimators[i] != null) {
                dotAnimators[i].cancel();
                dotAnimators[i] = null;
            }

            ViewGroup.LayoutParams params = dot.getLayoutParams();
            int startWidth = params.width > 0 ? params.width : inactiveWidth;
            params.height = dotHeight;
            if (!animate || startWidth == targetWidth) {
                params.width = targetWidth;
                dot.setLayoutParams(params);
            } else {
                ValueAnimator animator = ValueAnimator.ofInt(startWidth, targetWidth);
                animator.setDuration(DOT_ANIM_DURATION_MS);
                animator.setInterpolator(dotInterpolator);
                animator.addUpdateListener(value -> {
                    if (binding == null) return;
                    ViewGroup.LayoutParams lp = dot.getLayoutParams();
                    if (lp != null) {
                        lp.width = (Integer) value.getAnimatedValue();
                        dot.setLayoutParams(lp);
                    }
                });
                dotAnimators[i] = animator;
                animator.start();
            }
        }
    }

    private void cancelDotAnimators() {
        for (int i = 0; i < dotAnimators.length; i++) {
            if (dotAnimators[i] != null) {
                dotAnimators[i].cancel();
                dotAnimators[i] = null;
            }
        }
    }

    private void completeOnboardingAndOpenLogin() {
        OnboardingPrefs.markCompleted(this);
        startActivity(new Intent(this, LoginActivity.class));
        finish();
    }
}
