package com.campus.share.ui.splash;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class LaunchRoutePolicyTest {

    @Test
    public void firstLaunchGuestOpensOnboarding() {
        assertEquals(
                LaunchRoutePolicy.Destination.ONBOARDING,
                LaunchRoutePolicy.resolve(false, false, false)
        );
    }

    @Test
    public void returningGuestSkipsOnboardingToLogin() {
        assertEquals(
                LaunchRoutePolicy.Destination.LOGIN,
                LaunchRoutePolicy.resolve(false, false, true)
        );
    }

    @Test
    public void unverifiedSignedInUserOpensAccountStatus() {
        assertEquals(
                LaunchRoutePolicy.Destination.ACCOUNT_STATUS,
                LaunchRoutePolicy.resolve(true, false, false)
        );
        assertEquals(
                LaunchRoutePolicy.Destination.ACCOUNT_STATUS,
                LaunchRoutePolicy.resolve(true, false, true)
        );
        assertEquals(
                LaunchRoutePolicy.Destination.ACCOUNT_STATUS,
                LaunchRoutePolicy.resolveSignedIn(false)
        );
    }

    @Test
    public void verifiedSignedInUserOpensMainMarketplaceDirectly() {
        assertEquals(
                LaunchRoutePolicy.Destination.MAIN,
                LaunchRoutePolicy.resolve(true, true, false)
        );
        assertEquals(
                LaunchRoutePolicy.Destination.MAIN,
                LaunchRoutePolicy.resolve(true, true, true)
        );
        assertEquals(
                LaunchRoutePolicy.Destination.MAIN,
                LaunchRoutePolicy.resolveSignedIn(true)
        );
    }
}
