package com.campus.share.auth;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** A server-confirmed bounded drain step, pinned to one Firebase identity. */
public final class AccountDeletionStep {
    private static final Set<String> KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "projectId", "uid", "status", "phase", "retryAfterMs", "counts")));
    private static final Set<String> PHASES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "FREEZE", "WAITING_UPLOADS", "CHATS", "LISTINGS", "PHOTOS", "NAMESPACE", "LEASES",
            "PROFILE", "VERIFY")));
    private static final Pattern COUNT_KEY = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,39}");
    private final boolean ready;
    private final String phase;
    private final int retryAfterMs;

    private AccountDeletionStep(boolean ready, String phase, int retryAfterMs) {
        this.ready = ready;
        this.phase = phase;
        this.retryAfterMs = retryAfterMs;
    }

    public boolean isReady() { return ready; }
    public String getPhase() { return phase; }
    public int getRetryAfterMs() { return retryAfterMs; }

    static AccountDeletionStep parse(String payload, String projectId, String uid) {
        try {
            JsonElement parsed = JsonParser.parseString(payload);
            if (!parsed.isJsonObject()) throw invalid();
            JsonObject object = parsed.getAsJsonObject();
            if (!object.keySet().equals(KEYS)
                    || !isString(object.get("projectId")) || !isString(object.get("uid"))
                    || !isString(object.get("status")) || !isString(object.get("phase"))
                    || !projectId.equals(object.get("projectId").getAsString())
                    || !uid.equals(object.get("uid").getAsString())) throw invalid();
            String status = object.get("status").getAsString();
            boolean ready = "READY_FOR_AUTH_DELETE".equals(status);
            String phase = object.get("phase").getAsString();
            if ((!ready && !"RUNNING".equals(status)) || !PHASES.contains(phase)
                    || (ready && !"VERIFY".equals(phase))) throw invalid();
            int retry = integer(object.get("retryAfterMs"), 0, 30_000);
            if (ready && retry != 0) throw invalid();
            JsonElement countsValue = object.get("counts");
            if (countsValue == null || !countsValue.isJsonObject()) throw invalid();
            JsonObject counts = countsValue.getAsJsonObject();
            if (counts.size() > 20) throw invalid();
            for (String key : counts.keySet()) {
                if (!COUNT_KEY.matcher(key).matches()) throw invalid();
                integer(counts.get(key), 0, Integer.MAX_VALUE);
            }
            return new AccountDeletionStep(ready, phase, retry);
        } catch (AccountDeletionFailure invalid) {
            throw invalid;
        } catch (Exception malformed) {
            throw invalid();
        }
    }

    private static int integer(JsonElement value, int min, int max) {
        if (value == null || !value.isJsonPrimitive()
                || !value.getAsJsonPrimitive().isNumber()) throw invalid();
        int number = value.getAsBigDecimal().intValueExact();
        if (number < min || number > max) throw invalid();
        return number;
    }

    private static boolean isString(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
    }

    private static AccountDeletionFailure invalid() {
        return new AccountDeletionFailure("LOOPI_DELETE_RESPONSE");
    }
}
