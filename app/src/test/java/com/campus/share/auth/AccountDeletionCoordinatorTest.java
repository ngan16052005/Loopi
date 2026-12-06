package com.campus.share.auth;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class AccountDeletionCoordinatorTest {
    private static final String PROJECT = "loopi-staging";
    private static final String UID = "test-owner";
    private final FakeClock clock = new FakeClock();
    private final FakeSession session = new FakeSession();
    private final AtomicInteger finalized = new AtomicInteger();

    @Test public void onlyReadyFinalizesAfterEveryStepUsesFreshToken() throws Exception {
        List<String> tokens = new ArrayList<>();
        List<String> phases = new ArrayList<>();
        String result = coordinator(10_000, 5).run(session, (token, remaining) -> {
            tokens.add(token);
            return step(tokens.size() == 3, tokens.size() == 1 ? "FREEZE" : "VERIFY", 0);
        }, this::finalizeAccount, phases::add);
        assertEquals("deleted", result);
        assertEquals(1, finalized.get());
        assertEquals(3, session.tokens);
        assertEquals(List.of("fresh-1", "fresh-2", "fresh-3"), tokens);
        assertEquals(List.of("FREEZE", "VERIFY", "VERIFY"), phases);
    }

    @Test public void stepLimitLeavesAuthForExplicitRetry() {
        AtomicInteger requests = new AtomicInteger();
        AccountDeletionFailure error = assertThrows(AccountDeletionFailure.class, () ->
                coordinator(60_000, 3).run(session, (token, remaining) -> {
                    requests.incrementAndGet();
                    return step(false, "CHATS", 750);
                }, this::finalizeAccount, null));
        assertEquals("LOOPI_DELETE_RETRY", error.getCode());
        assertEquals(3, requests.get());
        assertEquals(0, finalized.get());
    }

    @Test public void uploadBarrierReturnsRetryWithoutSleepingPastBudget() {
        assertThrows(AccountDeletionFailure.class, () -> coordinator(1_000, 12).run(session,
                (token, remaining) -> step(false, "WAITING_UPLOADS", 5_000), this::finalizeAccount, null));
        assertEquals(0, clock.now);
        assertEquals(0, finalized.get());
    }

    @Test public void failedStepNeverFinalizesAndNextAttemptCanResume() throws Exception {
        assertThrows(AccountDeletionFailure.class, () -> coordinator(10_000, 12).run(session,
                (token, remaining) -> { throw new AccountDeletionFailure("LOOPI_DELETE_RETRY"); },
                this::finalizeAccount, null));
        assertEquals(0, finalized.get());
        assertEquals("deleted", coordinator(10_000, 12).run(session,
                (token, remaining) -> step(true, "VERIFY", 0), this::finalizeAccount, null));
        assertEquals(2, session.tokens);
        assertEquals(1, finalized.get());
    }

    @Test public void sessionSwitchDuringTokenPreventsRequest() {
        AtomicInteger requests = new AtomicInteger();
        session.afterToken = () -> session.valid = false;
        assertThrows(AccountDeletionFailure.class, () -> coordinator(10_000, 12).run(session,
                (token, remaining) -> { requests.incrementAndGet(); return step(true, "VERIFY", 0); },
                this::finalizeAccount, null));
        assertEquals(0, requests.get());
        assertEquals(0, finalized.get());
    }

    @Test public void sessionSwitchDuringResponsePreventsAuthDeletion() {
        assertThrows(AccountDeletionFailure.class, () -> coordinator(10_000, 12).run(session,
                (token, remaining) -> { session.valid = false; return step(true, "VERIFY", 0); },
                this::finalizeAccount, null));
        assertEquals(0, finalized.get());
    }

    @Test public void progressCallbackCannotBypassFinalSessionCheck() {
        assertThrows(AccountDeletionFailure.class, () -> coordinator(10_000, 12).run(session,
                (token, remaining) -> step(true, "VERIFY", 0), this::finalizeAccount,
                phase -> session.valid = false));
        assertEquals(0, finalized.get());
    }

    @Test public void responseAfterBudgetCannotStartAuthDeletion() {
        assertThrows(AccountDeletionFailure.class, () -> coordinator(1_000, 12).run(session,
                (token, remaining) -> { clock.now += 1_001; return step(true, "VERIFY", 0); },
                this::finalizeAccount, null));
        assertEquals(0, finalized.get());
    }

    @Test public void failedAuthFinalizationDoesNotRepeatServerDrainInBackground() {
        AtomicInteger requests = new AtomicInteger();
        AccountDeletionFailure error = assertThrows(AccountDeletionFailure.class, () ->
                coordinator(10_000, 12).run(session, (token, remaining) -> {
                    requests.incrementAndGet();
                    return step(true, "VERIFY", 0);
                }, () -> { throw new AccountDeletionFailure("LOOPI_DELETE_AUTH_PENDING"); }, null));
        assertEquals("LOOPI_DELETE_AUTH_PENDING", error.getCode());
        assertEquals(1, requests.get());
    }

    private AccountDeletionCoordinator coordinator(long budget, int steps) {
        return new AccountDeletionCoordinator(() -> clock.now, milliseconds -> clock.now += milliseconds,
                budget, steps);
    }

    @Test public void onlyAuthoritativeMissingUserForSameCapturedSessionConfirmsLostDelete() {
        assertTrue(AccountDeletionCoordinator.canConfirmMissingUser(true, true, "ERROR_USER_NOT_FOUND"));
        assertFalse(AccountDeletionCoordinator.canConfirmMissingUser(false, true, "ERROR_USER_NOT_FOUND"));
        assertFalse(AccountDeletionCoordinator.canConfirmMissingUser(true, false, "ERROR_USER_NOT_FOUND"));
        for (String code : new String[]{"ERROR_USER_DISABLED", "ERROR_INVALID_USER_TOKEN",
                "ERROR_USER_TOKEN_EXPIRED", "ERROR_NETWORK_REQUEST_FAILED", "", null}) {
            assertFalse(AccountDeletionCoordinator.canConfirmMissingUser(true, true, code));
        }
    }

    private String finalizeAccount() { finalized.incrementAndGet(); return "deleted"; }

    static AccountDeletionStep step(boolean ready, String phase, int retryMs) {
        return AccountDeletionStep.parse(payload(ready, phase, retryMs), PROJECT, UID);
    }

    static String payload(boolean ready, String phase, int retryMs) {
        return "{\"projectId\":\"" + PROJECT + "\",\"uid\":\"" + UID
                + "\",\"status\":\"" + (ready ? "READY_FOR_AUTH_DELETE" : "RUNNING")
                + "\",\"phase\":\"" + phase + "\",\"retryAfterMs\":" + retryMs + ",\"counts\":{\"photos\":0}}";
    }

    private static final class FakeClock { long now; }
    private static final class FakeSession implements AccountDeletionCoordinator.Session {
        boolean valid = true;
        int tokens;
        Runnable afterToken = () -> {};
        @Override public void requireCurrent() {
            if (!valid) throw new AccountDeletionFailure("LOOPI_DELETE_SESSION_CHANGED");
        }
        @Override public String freshToken(long timeoutMs) {
            assertTrue(timeoutMs > 0);
            String result = "fresh-" + ++tokens;
            afterToken.run();
            return result;
        }
    }
}
