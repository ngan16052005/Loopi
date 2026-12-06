package com.campus.share.auth;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.ClearCredentialException;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.NoCredentialException;

import com.campus.share.R;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.auth.EmailAuthProvider;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;
import com.google.firebase.auth.UserInfo;

/**
 * Coordinates Google Sign-In via Android Credential Manager and resolves Web Client IDs
 * without hardcoding generated Firebase resources that are absent prior to OAuth setup.
 */
public final class GoogleSignInHelper {
    public interface TokenCallback {
        void onToken(@NonNull String idToken);
        void onCancelled();
        void onError(@NonNull String authErrorCode);
    }

    private GoogleSignInHelper() {}

    public static boolean isValidWebClientId(@Nullable String candidate) {
        if (candidate == null) return false;
        String trimmed = candidate.trim();
        return !trimmed.isEmpty() && trimmed.endsWith(".apps.googleusercontent.com");
    }

    @NonNull
    public static String resolveWebClientId(@Nullable String defaultWebClientId,
                                            @Nullable String overrideWebClientId) {
        if (isValidWebClientId(defaultWebClientId)) return defaultWebClientId.trim();
        if (isValidWebClientId(overrideWebClientId)) return overrideWebClientId.trim();
        return "";
    }

    @NonNull
    public static String resolveWebClientId(@NonNull Context context) {
        String generated = "";
        int generatedRes = context.getResources().getIdentifier(
                "default_web_client_id", "string", context.getPackageName());
        if (generatedRes != 0) {
            generated = context.getString(generatedRes);
        }
        String override = context.getString(R.string.google_web_client_id);
        return resolveWebClientId(generated, override);
    }

    public static boolean hasProvider(@Nullable FirebaseUser user, @NonNull String providerId) {
        if (user == null) return false;
        if (providerId.equals(user.getProviderId())) return true;
        if (user.getProviderData() == null) return false;
        for (UserInfo info : user.getProviderData()) {
            if (info != null && providerId.equals(info.getProviderId())) {
                return true;
            }
        }
        return false;
    }

    public static boolean isGoogleOnlyUser(@Nullable FirebaseUser user) {
        return user != null
                && !hasProvider(user, EmailAuthProvider.PROVIDER_ID)
                && hasProvider(user, GoogleAuthProvider.PROVIDER_ID);
    }

    @Nullable
    public static String errorCodeFromException(@Nullable Throwable error) {
        if (error instanceof GetCredentialCancellationException) return null;
        if (error instanceof NoCredentialException) return "LOOPI_GOOGLE_NO_ACCOUNT";
        return "LOOPI_GOOGLE_FAILED";
    }

    public static void requestIdToken(@NonNull Context activityContext,
                                      @NonNull String webClientId,
                                      @Nullable CancellationSignal signal,
                                      @NonNull TokenCallback callback) {
        if (!isValidWebClientId(webClientId)) {
            callback.onError("LOOPI_GOOGLE_NOT_CONFIGURED");
            return;
        }
        try {
            CredentialManager manager = CredentialManager.create(activityContext);
            GetSignInWithGoogleOption googleOption =
                    new GetSignInWithGoogleOption.Builder(webClientId.trim()).build();
            GetCredentialRequest request = new GetCredentialRequest.Builder()
                    .addCredentialOption(googleOption)
                    .build();
            manager.getCredentialAsync(
                    activityContext,
                    request,
                    signal,
                    ContextCompat.getMainExecutor(activityContext),
                    new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                        @Override
                        public void onResult(@NonNull GetCredentialResponse response) {
                            Credential credential = response.getCredential();
                            if (credential instanceof CustomCredential
                                    && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                                            .equals(credential.getType())) {
                                try {
                                    GoogleIdTokenCredential googleToken =
                                            GoogleIdTokenCredential.createFrom(credential.getData());
                                    String idToken = googleToken.getIdToken();
                                    if (idToken != null && !idToken.trim().isEmpty()) {
                                        callback.onToken(idToken);
                                        return;
                                    }
                                } catch (Exception ignored) {
                                }
                            }
                            callback.onError("LOOPI_GOOGLE_FAILED");
                        }

                        @Override
                        public void onError(@NonNull GetCredentialException exception) {
                            String code = errorCodeFromException(exception);
                            if (code == null) callback.onCancelled();
                            else callback.onError(code);
                        }
                    });
        } catch (RuntimeException unavailable) {
            callback.onError("LOOPI_GOOGLE_FAILED");
        }
    }

    public static void clearCredentialState(@NonNull Context context) {
        try {
            Context appContext = context.getApplicationContext();
            CredentialManager manager = CredentialManager.create(appContext);
            manager.clearCredentialStateAsync(
                    new ClearCredentialStateRequest(),
                    null,
                    ContextCompat.getMainExecutor(appContext),
                    new CredentialManagerCallback<Void, ClearCredentialException>() {
                        @Override public void onResult(@NonNull Void result) {}
                        @Override public void onError(@NonNull ClearCredentialException e) {}
                    });
        } catch (RuntimeException ignored) {
        }
    }
}
