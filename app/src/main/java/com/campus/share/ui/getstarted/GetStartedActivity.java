package com.campus.share.ui.getstarted;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.campus.share.MainActivity;
import com.campus.share.databinding.ActivityGetStartedBinding;
import com.campus.share.ui.onboarding.OnboardingPrefs;

public class GetStartedActivity extends AppCompatActivity {

    private ActivityGetStartedBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityGetStartedBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        float density = getResources().getDisplayMetrics().density;
        Configuration config = getResources().getConfiguration();
        boolean compact = config.screenWidthDp <= 360 || config.fontScale >= 1.3f;
        int horizontalPad = Math.round((compact ? 18 : 24) * density);
        int verticalPad = Math.round((compact ? 18 : 24) * density);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getStartedContent, (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(
                    horizontalPad + insets.left,
                    insets.top + verticalPad,
                    horizontalPad + insets.right,
                    insets.bottom + verticalPad);
            return windowInsets;
        });

        binding.btnGetStarted.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            OnboardingPrefs.markCompleted(this);
            startActivity(new Intent(this, MainActivity.class));
            finish();
        });
    }
}
