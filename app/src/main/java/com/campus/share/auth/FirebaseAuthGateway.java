package com.campus.share.auth;

import android.content.Context;
import com.campus.share.data.CloudinaryPhotoConfig;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.EmailAuthProvider;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;

import java.net.HttpURLConnection;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Authentication through a configured Firebase app. The default constructor uses the default app.
 * The SDK owns session storage;
 * this class never stores passwords or tokens. UI callers attach listeners scoped to their Activity.
 */
public final class FirebaseAuthGateway {
    private static final AtomicLong SIGN_OUT_VERSION = new AtomicLong();
    private static final ExecutorService ACCOUNT_DELETION_IO = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "loopi-account-deletion");
        thread.setDaemon(true);
        return thread;
    });
    private final Context appContext;
    private final FirebaseApp firebaseApp;

    public FirebaseAuthGateway(Context context) {
        appContext = context.getApplicationContext();
        firebaseApp = null;
    }

    /** Keeps account operations on the same Firebase app as a named Firestore client. */
    public FirebaseAuthGateway(Context context, FirebaseApp firebaseApp) {
        if (firebaseApp == null) throw new IllegalArgumentException("Firebase app is required.");
        appContext = context.getApplicationContext();
        this.firebaseApp = firebaseApp;
    }

    public boolean isConfigured() {
        return configuredAuth() != null;
    }

    public FirebaseUser getCurrentUser() {
        FirebaseAuth auth = configuredAuth();
        return auth == null ? null : auth.getCurrentUser();
    }

    /** UI gate only. Server data rules must independently require a verified authenticated user. */
    public boolean hasVerifiedEmail() {
        FirebaseUser user = getCurrentUser();
        return user != null && user.isEmailVerified();
    }

    public Task<AuthResult> signIn(String email, String password) {
        FirebaseAuth auth = configuredAuth();
        if (auth == null) return failure("LOOPI_NOT_CONFIGURED");
        String address = AuthPolicy.normalizeEmail(email);
        if (address.isEmpty()) return failure("ERROR_INVALID_EMAIL");
        if (password == null || password.isEmpty()) return failure("LOOPI_PASSWORD_REQUIRED");
        return auth.signInWithEmailAndPassword(address, password);
    }

    public Task<AuthResult> signInWithGoogleIdToken(String idToken) {
        FirebaseAuth auth = configuredAuth();
        if (auth == null) return failure("LOOPI_NOT_CONFIGURED");
        if (idToken == null || idToken.trim().isEmpty()) return failure("LOOPI_GOOGLE_FAILED");
        return auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken.trim(), null));
    }

    public boolean hasPasswordProvider() {
        return GoogleSignInHelper.hasProvider(getCurrentUser(), EmailAuthProvider.PROVIDER_ID);
    }

    public boolean isGoogleSignedIn() {
        return GoogleSignInHelper.hasProvider(getCurrentUser(), GoogleAuthProvider.PROVIDER_ID);
    }

    public boolean isGoogleOnlyAccount() {
        return GoogleSignInHelper.isGoogleOnlyUser(getCurrentUser());
    }

    /** Account creation and verification delivery are separate so delivery failures can be retried. */
    public Task<AuthResult> register(String email, String password) {
        FirebaseAuth auth = configuredAuth();
        if (auth == null) return failure("LOOPI_NOT_CONFIGURED");
        String address = AuthPolicy.normalizeEmail(email);
        if (address.isEmpty()) return failure("ERROR_INVALID_EMAIL");
        if (!AuthPolicy.isNewPasswordValid(password)) return failure("ERROR_WEAK_PASSWORD");
        return auth.createUserWithEmailAndPassword(address, password);
    }

    public Task<Void> sendPasswordResetEmail(String email) {
        FirebaseAuth auth = configuredAuth();
        if (auth == null) return failure("LOOPI_NOT_CONFIGURED");
        String address = AuthPolicy.normalizeEmail(email);
        if (address.isEmpty()) return failure("ERROR_INVALID_EMAIL");
        return auth.sendPasswordResetEmail(address).continueWith(task -> {
            if (task.isSuccessful()) return null;
            Exception error = task.getException();
            // Older Firebase projects can disclose an unknown address; keep the UI response neutral.
            if (error instanceof FirebaseAuthException
                    && "ERROR_USER_NOT_FOUND".equals(((FirebaseAuthException) error).getErrorCode())) {
                return null;
            }
            throw error == null ? new AuthFailure("LOOPI_UNKNOWN") : error;
        });
    }

    public Task<Void> resetPassword(String email) {
        return sendPasswordResetEmail(email);
    }

    public Task<Void> reloadCurrentUser() {
        FirebaseAuth auth = configuredAuth();
        if (auth == null) return failure("LOOPI_NOT_CONFIGURED");
        FirebaseUser user = auth.getCurrentUser();
        return user == null ? failure("LOOPI_SIGN_IN_REQUIRED") : user.reload();
    }

    public Task<Void> sendEmailVerification() {
        FirebaseAuth auth = configuredAuth();
        if (auth == null) return failure("LOOPI_NOT_CONFIGURED");
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) return failure("LOOPI_SIGN_IN_REQUIRED");
        return user.isEmailVerified() ? Tasks.forResult(null) : user.sendEmailVerification();
    }

    public Task<Void> changePassword(String currentPassword, String newPassword) {
        FirebaseAuth auth = configuredAuth();
        if (auth == null) return failure("LOOPI_NOT_CONFIGURED");
        FirebaseUser user = auth.getCurrentUser();
        if (user == null || user.getEmail() == null) return failure("LOOPI_SIGN_IN_REQUIRED");
        if (currentPassword == null || currentPassword.isEmpty()) return failure("LOOPI_PASSWORD_REQUIRED");
        if (!AuthPolicy.isNewPasswordValid(newPassword)) return failure("ERROR_WEAK_PASSWORD");
        if (newPassword.equals(currentPassword)) return failure("LOOPI_PASSWORD_UNCHANGED");
        long sessionVersion = SIGN_OUT_VERSION.get();
        return user.reauthenticate(EmailAuthProvider.getCredential(user.getEmail(), currentPassword))
                .onSuccessTask(ignored -> {
                    FirebaseUser currentUser = auth.getCurrentUser();
                    if (sessionVersion != SIGN_OUT_VERSION.get() || currentUser == null
                            || !user.getUid().equals(currentUser.getUid())) {
                        return failure("LOOPI_SESSION_CHANGED");
                    }
                    return user.updatePassword(newPassword);
                });
    }

    public Task<Void> deleteAccount(String currentPassword) {
        FirebaseAuth auth = configuredAuth();
        if (auth == null) return failure("LOOPI_NOT_CONFIGURED");
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) return failure("LOOPI_SIGN_IN_REQUIRED");
        return deleteAccount(currentPassword, user.getUid(), auth.getApp().getOptions().getProjectId(), null);
    }

    public interface DeletionProgress { void onPhase(String phase); }

    /** Expected identity comes from the dialog's original arguments, never from a resumed screen. */
    public Task<Void> deleteAccount(String currentPassword, String expectedUid, String expectedProject,
                                    DeletionProgress progress) {
        if (currentPassword == null || currentPassword.isEmpty()) return failure("LOOPI_PASSWORD_REQUIRED");
        FirebaseAuth auth = configuredAuth();
        if (auth == null) return failure("LOOPI_NOT_CONFIGURED");
        FirebaseUser user = auth.getCurrentUser();
        if (user == null || user.getEmail() == null) return failure("LOOPI_SESSION_CHANGED");
        return executeDeletionWithCredential(
                EmailAuthProvider.getCredential(user.getEmail(), currentPassword),
                expectedUid, expectedProject, progress);
    }

    public Task<Void> deleteAccountWithGoogleIdToken(String googleIdToken, String expectedUid, String expectedProject,
                                                       DeletionProgress progress) {
        if (googleIdToken == null || googleIdToken.trim().isEmpty()) return failure("LOOPI_GOOGLE_FAILED");
        return executeDeletionWithCredential(
                GoogleAuthProvider.getCredential(googleIdToken.trim(), null),
                expectedUid, expectedProject, progress);
    }

    private Task<Void> executeDeletionWithCredential(AuthCredential credential, String expectedUid,
                                                     String expectedProject, DeletionProgress progress) {
        final FirebaseAuth auth;
        final FirebaseUser user;
        final FirebaseApp targetApp;
        final CloudinaryPhotoConfig config;
        try {
            auth = configuredAuth();
            if (auth == null) return failure("LOOPI_NOT_CONFIGURED");
            targetApp = auth.getApp();
            user = auth.getCurrentUser();
            if (user == null || expectedUid == null || expectedUid.isEmpty()
                    || !expectedUid.equals(user.getUid()) || expectedProject == null || expectedProject.isEmpty()
                    || !expectedProject.equals(targetApp.getOptions().getProjectId())) {
                return failure("LOOPI_SESSION_CHANGED");
            }
            config = CloudinaryPhotoConfig.from(appContext);
            if (!config.isReady() || !config.matchesFirebaseProject(expectedProject)) {
                return Tasks.forException(new AccountDeletionFailure("LOOPI_DELETE_NOT_CONFIGURED"));
            }
        } catch (IllegalStateException | IllegalArgumentException unconfigured) {
            return Tasks.forException(new AccountDeletionFailure("LOOPI_DELETE_NOT_CONFIGURED"));
        }
        ActiveDeletion operation = new ActiveDeletion(auth, targetApp, user, expectedProject,
                SIGN_OUT_VERSION.get());
        auth.addAuthStateListener(operation.listener);
        Task<Void> result = user.reauthenticate(credential)
                .onSuccessTask(ignored -> {
                    operation.requireCurrent();
                    return Tasks.call(ACCOUNT_DELETION_IO, () -> {
                        AccountDeletionHttpClient client = new AccountDeletionHttpClient(
                                config.getGatewayUrl(), expectedProject, expectedUid, operation);
                        return new AccountDeletionCoordinator().run(operation, client::step, () -> {
                            operation.requireCurrent();
                            if (progress != null) progress.onPhase("AUTH");
                            operation.requireCurrent();
                            return finalizeAuthDeletion(operation);
                        }, progress == null ? null : progress::onPhase);
                    }).onSuccessTask(deletionTask -> deletionTask);
                });
        result.addOnCompleteListener(ignored -> {
            auth.removeAuthStateListener(operation.listener);
            operation.connectionChanged(null);
        });
        return result;
    }

    private Task<Void> finalizeAuthDeletion(ActiveDeletion operation) {
        operation.requireCurrent();
        operation.deletingAuth = true;
        return operation.user.delete().continueWithTask(ACCOUNT_DELETION_IO, deletion -> {
            if (deletion.isSuccessful()) return confirmAuthDeletion(operation);
            // An ambiguous transport failure can arrive after Firebase deleted the user. Probe only
            // this captured user, never the active user of a different or newly signed-in account.
            if (!operation.canProbeCapturedUser()) return authDeletionPending();
            return operation.user.reload().continueWithTask(ACCOUNT_DELETION_IO, reload -> {
                Exception error = reload.getException();
                boolean missing = AccountDeletionCoordinator.canConfirmMissingUser(
                        operation.canProbeCapturedUser(), error instanceof FirebaseAuthInvalidUserException,
                        error instanceof FirebaseAuthException ? ((FirebaseAuthException) error).getErrorCode() : "");
                return missing ? confirmAuthDeletion(operation) : authDeletionPending();
            });
        });
    }

    private Task<Void> confirmAuthDeletion(ActiveDeletion operation) {
        try {
            if (operation.auth.getCurrentUser() == null) {
                SIGN_OUT_VERSION.compareAndSet(operation.sessionVersion, operation.sessionVersion + 1);
            }
        } catch (IllegalStateException removedApp) { /* A removed app cannot alter another session. */ }
        clearLocalAccountData(appContext, operation.app, operation.uid);
        return Tasks.forResult(null);
    }

    private static Task<Void> authDeletionPending() {
        return Tasks.forException(new AccountDeletionFailure("LOOPI_DELETE_AUTH_PENDING"));
    }

    public static void clearLocalAccountData(Context context, FirebaseApp app, String uid) {
        AccountLocalDataCleaner.clear(context, app, uid);
    }

    /** Used only to keep a completed named-app operation from navigating another account's UI. */
    public boolean isSignedOutOfProject(String expectedProject) {
        try {
            FirebaseAuth auth = configuredAuth();
            return auth != null && expectedProject != null
                    && expectedProject.equals(auth.getApp().getOptions().getProjectId())
                    && auth.getCurrentUser() == null;
        } catch (IllegalStateException unavailable) { return false; }
    }

    public void signOut() {
        SIGN_OUT_VERSION.incrementAndGet();
        FirebaseAuth auth = configuredAuth();
        if (auth != null) auth.signOut();
        GoogleSignInHelper.clearCredentialState(appContext);
    }

    public static String errorMessage(Exception error) {
        return errorMessage(error, AuthErrorMessages.Operation.SIGN_IN);
    }

    public static String errorMessage(Exception error, AuthErrorMessages.Operation operation) {
        String code = "";
        if (error instanceof AccountDeletionFailure) code = ((AccountDeletionFailure) error).getCode();
        else if (error instanceof AuthFailure) code = ((AuthFailure) error).code;
        else if (error instanceof FirebaseAuthException) code = ((FirebaseAuthException) error).getErrorCode();
        else if (error instanceof FirebaseNetworkException) code = "ERROR_NETWORK_REQUEST_FAILED";
        else if (error instanceof FirebaseTooManyRequestsException) code = "ERROR_TOO_MANY_REQUESTS";
        return AuthErrorMessages.forCode(code, operation);
    }

    private static final class ActiveDeletion implements AccountDeletionCoordinator.Session,
            AccountDeletionHttpClient.Guard {
        final FirebaseAuth auth;
        final FirebaseApp app;
        final FirebaseUser user;
        final String uid;
        final String project;
        final long sessionVersion;
        final FirebaseAuth.AuthStateListener listener;
        volatile boolean changed;
        volatile boolean deletingAuth;
        volatile HttpURLConnection connection;

        ActiveDeletion(FirebaseAuth auth, FirebaseApp app, FirebaseUser user, String project, long version) {
            this.auth = auth;
            this.app = app;
            this.user = user;
            this.uid = user.getUid();
            this.project = project;
            this.sessionVersion = version;
            this.listener = ignored -> {
                if (deletingAuth) {
                    // null is expected from successful SDK deletion; a competing UID is never ours.
                    if (!canProbeCapturedUser()) changed = true;
                    return;
                }
                try { requireCurrent(); }
                catch (AccountDeletionFailure stale) {
                    changed = true;
                    HttpURLConnection active = connection;
                    if (active != null) active.disconnect();
                }
            };
        }

        boolean canProbeCapturedUser() {
            try {
                FirebaseUser current = auth.getCurrentUser();
                return !changed && sessionVersion == SIGN_OUT_VERSION.get() && auth.getApp() == app
                        && project.equals(app.getOptions().getProjectId())
                        && (current == null || uid.equals(current.getUid()));
            } catch (IllegalStateException unavailable) { return false; }
        }

        @Override public void requireCurrent() {
            try {
                FirebaseUser current = auth.getCurrentUser();
                if (!changed && sessionVersion == SIGN_OUT_VERSION.get() && auth.getApp() == app
                        && project.equals(app.getOptions().getProjectId())
                        && current != null && uid.equals(current.getUid())) return;
            } catch (IllegalStateException unavailable) { /* Fail closed if a named app was removed. */ }
            changed = true;
            throw new AccountDeletionFailure("LOOPI_DELETE_SESSION_CHANGED");
        }

        @Override public String freshToken(long timeoutMs) throws Exception {
            requireCurrent();
            try {
                String token = Tasks.await(user.getIdToken(true), timeoutMs, TimeUnit.MILLISECONDS).getToken();
                requireCurrent();
                if (token == null || token.isEmpty()) throw new AccountDeletionFailure("LOOPI_DELETE_REAUTH");
                return token;
            } catch (AccountDeletionFailure safe) {
                throw safe;
            } catch (Exception unavailable) {
                requireCurrent();
                throw new AccountDeletionFailure("LOOPI_DELETE_REAUTH");
            }
        }

        @Override public void connectionChanged(HttpURLConnection next) {
            HttpURLConnection previous = connection;
            connection = next;
            if (previous != null && previous != next) previous.disconnect();
        }
    }

    private FirebaseAuth configuredAuth() {
        if (firebaseApp != null) {
            FirebaseAuth auth = FirebaseAuth.getInstance(firebaseApp);
            ensureVietnameseLanguage(auth);
            return auth;
        }
        for (FirebaseApp app : FirebaseApp.getApps(appContext)) {
            if (FirebaseApp.DEFAULT_APP_NAME.equals(app.getName())) {
                FirebaseAuth auth = FirebaseAuth.getInstance(app);
                ensureVietnameseLanguage(auth);
                return auth;
            }
        }
        return null;
    }

    private static void ensureVietnameseLanguage(FirebaseAuth auth) {
        if (!"vi".equals(auth.getLanguageCode())) {
            auth.setLanguageCode("vi");
        }
    }

    private static <T> Task<T> failure(String code) {
        return Tasks.forException(new AuthFailure(code));
    }

    private static final class AuthFailure extends Exception {
        private final String code;

        private AuthFailure(String code) {
            super(code);
            this.code = code;
        }
    }
}
