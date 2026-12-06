package com.campus.share.auth;

/** Client-side guidance; Firebase remains authoritative for password requirements. */
public final class AuthPolicy {
    public static final int MIN_NEW_PASSWORD_LENGTH = 8;

    private AuthPolicy() {}

    public static String normalizeEmail(String email) {
        return email == null ? "" : email.trim();
    }

    public static boolean isNewPasswordValid(String password) {
        return password != null && password.length() >= MIN_NEW_PASSWORD_LENGTH;
    }
}
