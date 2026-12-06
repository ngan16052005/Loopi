package com.campus.share.auth;

/** Stable codes only: never retain HTTP payloads, credentials or provider exception messages. */
public final class AccountDeletionFailure extends IllegalStateException {
    private final String code;

    public AccountDeletionFailure(String code) {
        super(code);
        this.code = code;
    }

    public String getCode() { return code; }
}
