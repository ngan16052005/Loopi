package com.campus.share.ui.splash;

/**
 * Pure launch and post-authentication destination policy.
 */
public final class LaunchRoutePolicy {

    public enum Destination {
        ONBOARDING,
        LOGIN,
        ACCOUNT_STATUS,
        MAIN
    }

    private LaunchRoutePolicy() {
    }

    public static Destination resolve(boolean hasSignedInUser, boolean hasCompletedOnboarding) {
        return resolve(hasSignedInUser, false, hasCompletedOnboarding);
    }

    public static Destination resolve(boolean hasSignedInUser,
                                      boolean hasVerifiedEmail,
                                      boolean hasCompletedOnboarding) {
        if (hasSignedInUser) {
            return resolveSignedIn(hasVerifiedEmail);
        }
        return hasCompletedOnboarding ? Destination.LOGIN : Destination.ONBOARDING;
    }

    public static Destination resolveSignedIn(boolean hasVerifiedEmail) {
        return hasVerifiedEmail ? Destination.MAIN : Destination.ACCOUNT_STATUS;
    }
}
