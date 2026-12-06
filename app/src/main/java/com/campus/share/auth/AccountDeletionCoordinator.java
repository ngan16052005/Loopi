package com.campus.share.auth;

/**
 * Bounded, resumable server drain. The server owns its persistent deletion marker, so the client
 * stores no cursor, password or token. Every new attempt reauthenticates and starts with {} again.
 * Framework-free interfaces let tests verify the irreversible finalization gate.
 */
final class AccountDeletionCoordinator {
    static final long RUN_BUDGET_MS = 45_000L;
    static final int MAX_STEPS = 12;
    interface Session { void requireCurrent(); String freshToken(long timeoutMs) throws Exception; }
    interface Stepper { AccountDeletionStep step(String token, long remainingMs) throws Exception; }
    interface Finalizer<T> { T deleteAuth() throws Exception; }
    interface Clock { long elapsedMs(); }
    interface Sleeper { void sleep(long milliseconds) throws Exception; }
    interface Progress { void onPhase(String phase); }
    private final Clock clock;
    private final Sleeper sleeper;
    private final long budgetMs;
    private final int maxSteps;

    AccountDeletionCoordinator() {
        this(() -> System.nanoTime() / 1_000_000L, Thread::sleep, RUN_BUDGET_MS, MAX_STEPS);
    }

    AccountDeletionCoordinator(Clock clock, Sleeper sleeper, long budgetMs, int maxSteps) {
        this.clock = clock;
        this.sleeper = sleeper;
        this.budgetMs = budgetMs;
        this.maxSteps = maxSteps;
    }

    <T> T run(Session session, Stepper stepper, Finalizer<T> finalizer, Progress progress) throws Exception {
        long start = clock.elapsedMs();
        for (int index = 0; index < maxSteps; index++) {
            session.requireCurrent();
            long remaining = budgetMs - (clock.elapsedMs() - start);
            if (remaining <= 0) throw retry();
            String token = session.freshToken(remaining);
            session.requireCurrent();
            remaining = budgetMs - (clock.elapsedMs() - start);
            if (remaining <= 0) throw retry();
            AccountDeletionStep step = stepper.step(token, remaining);
            session.requireCurrent();
            if (step == null) throw new AccountDeletionFailure("LOOPI_DELETE_RESPONSE");
            if (progress != null) progress.onPhase(step.getPhase());
            if (step.isReady()) {
                // A valid response is insufficient if the user switched sessions during progress.
                session.requireCurrent();
                if (clock.elapsedMs() - start >= budgetMs) throw retry();
                return finalizer.deleteAuth();
            }
            remaining = budgetMs - (clock.elapsedMs() - start);
            long pause = Math.max(250L, step.getRetryAfterMs());
            if (index + 1 >= maxSteps || pause >= remaining) throw retry();
            sleeper.sleep(pause);
        }
        throw retry();
    }

    private static AccountDeletionFailure retry() {
        return new AccountDeletionFailure("LOOPI_DELETE_RETRY");
    }

    /** A lost delete response is not proof. Only a typed authoritative missing-user reload is. */
    static boolean canConfirmMissingUser(boolean sameCapturedSession, boolean invalidUserException, String code) {
        return sameCapturedSession && invalidUserException && "ERROR_USER_NOT_FOUND".equals(code);
    }
}
