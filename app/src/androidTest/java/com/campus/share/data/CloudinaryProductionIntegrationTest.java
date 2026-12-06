package com.campus.share.data;

import android.os.Bundle;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertFalse;
import static org.junit.Assume.assumeTrue;

/** Explicitly authorized production checks use only disposable named Firebase sessions. */
@RunWith(AndroidJUnit4.class)
public class CloudinaryProductionIntegrationTest {
    @Test public void publishesAndCleansUpPhotosWithIsolatedProductionAccounts() throws Throwable {
        Bundle args = InstrumentationRegistry.getArguments();
        assumeTrue("Real production photo checks require both explicit opt-ins",
                "true".equals(args.getString("loopiLiveProduction"))
                        && "true".equals(args.getString("loopiLivePhotos")));
        assertFalse("Do not mix production and staging opt-ins", args.containsKey("loopiLiveStaging"));
        new CloudinaryLivePhotoScenario().run(
                InstrumentationRegistry.getInstrumentation().getTargetContext(), args,
                "campusshare-bfa0b", "com.campus.share",
                "https://loopi-photos.loopi-firestore-tests.workers.dev");
    }
}
