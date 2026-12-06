package com.campus.share.ui.auth;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;

import static org.junit.Assert.assertEquals;

/** No network or real account: exercise persisted resend decisions with a controlled clock. */
@RunWith(AndroidJUnit4.class)
public class EmailVerificationCooldownTest {
    private static final long SENT_AT = 1_800_000_000_000L;
    private Context context;
    private String preferencesName;
    private SharedPreferences preferences;

    @Before
    public void isolatedPreferences() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        preferencesName = "verification-cooldown-test-" + UUID.randomUUID();
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE);
    }

    @After
    public void cleanUpOnlyTestPreferences() {
        context.deleteSharedPreferences(preferencesName);
    }

    @Test
    public void successfulSendSurvivesRecreationUntilExactlySixtySeconds() {
        AccountStatusActivity.VerificationResendCooldown original = cooldown();
        original.onSendFinished("seller-a", true, SENT_AT);
        // Commit the pending disk write before opening another preference holder.
        preferences.edit().commit();
        AccountStatusActivity.VerificationResendCooldown recreated = cooldown();
        assertEquals(60, recreated.remainingSeconds("seller-a", SENT_AT));
        assertEquals(1, recreated.remainingSeconds("seller-a", SENT_AT + 59_999));
        assertEquals(0, recreated.remainingSeconds("seller-a", SENT_AT + 60_000));
    }

    @Test
    public void failedDeliveryAllowsRetryAndOtherAccountsHaveTheirOwnCooldown() {
        AccountStatusActivity.VerificationResendCooldown cooldown = cooldown();
        cooldown.onSendFinished("seller-a", false, SENT_AT);
        assertEquals(0, cooldown.remainingSeconds("seller-a", SENT_AT));
        cooldown.onSendFinished("seller-a", true, SENT_AT);
        assertEquals(60, cooldown.remainingSeconds("seller-a", SENT_AT));
        assertEquals(0, cooldown.remainingSeconds("buyer-b", SENT_AT));
        cooldown.onSendFinished("seller-a", false, SENT_AT + 61_000);
        assertEquals(0, cooldown.remainingSeconds("seller-a", SENT_AT + 61_000));
    }

    @Test
    public void clockCorrectionDoesNotCauseAnUnboundedResendLockout() {
        AccountStatusActivity.VerificationResendCooldown cooldown = cooldown();
        cooldown.onSendFinished("seller-a", true, SENT_AT);
        assertEquals(0, cooldown.remainingSeconds("seller-a", SENT_AT - 3_600_000));
        assertEquals(0, cooldown.remainingSeconds(null, SENT_AT));
    }

    private AccountStatusActivity.VerificationResendCooldown cooldown() {
        return new AccountStatusActivity.VerificationResendCooldown(
                context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE));
    }
}
