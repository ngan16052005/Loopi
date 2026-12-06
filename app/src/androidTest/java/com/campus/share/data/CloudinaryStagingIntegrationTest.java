package com.campus.share.data;

import android.os.Bundle;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertFalse;
import static org.junit.Assume.assumeTrue;

/** Real staging only; both live flags are required before creating any QA data. */
@RunWith(AndroidJUnit4.class)
public class CloudinaryStagingIntegrationTest {
    @Test public void publishesAndCleansUpPhotosWithIsolatedStagingAccounts() throws Throwable {
        Bundle args = InstrumentationRegistry.getArguments();
        assumeTrue("Real photo uploads require both explicit staging opt-ins",
                "true".equals(args.getString("loopiLiveStaging"))
                        && "true".equals(args.getString("loopiLivePhotos")));
        assertFalse("Do not mix production and staging opt-ins", args.containsKey("loopiLiveProduction"));
        new CloudinaryLivePhotoScenario().run(
                InstrumentationRegistry.getInstrumentation().getTargetContext(), args,
                "loopi-staging", "com.campus.share.staging",
                "https://loopi-photos-staging.loopi-firestore-tests.workers.dev");
    }
}
