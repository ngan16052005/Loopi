package com.campus.share.ui.splash;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.splashscreen.SplashScreen;

import com.campus.share.MainActivity;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.ui.auth.AccountStatusActivity;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.onboarding.OnboardingActivity;
import com.campus.share.ui.onboarding.OnboardingPrefs;

public class LaunchActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen splashScreen = SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        splashScreen.setKeepOnScreenCondition(() -> true);
        FirebaseAuthGateway auth = new FirebaseAuthGateway(this);
        boolean hasSignedInUser = auth.getCurrentUser() != null;
        boolean hasVerifiedEmail = auth.hasVerifiedEmail();
        boolean hasCompletedOnboarding = OnboardingPrefs.hasCompleted(this);
        LaunchRoutePolicy.Destination destination = LaunchRoutePolicy.resolve(
                hasSignedInUser, hasVerifiedEmail, hasCompletedOnboarding);
        Class<?> next;
        switch (destination) {
            case MAIN:
                next = MainActivity.class;
                break;
            case ACCOUNT_STATUS:
                next = AccountStatusActivity.class;
                break;
            case LOGIN:
                next = LoginActivity.class;
                break;
            case ONBOARDING:
            default:
                next = OnboardingActivity.class;
                break;
        }
        startActivity(new Intent(this, next));
        finish();
    }
}
