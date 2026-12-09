package com.campus.share.auth;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import com.campus.share.data.ProfileAvatarStore;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseUser;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Hardware-backed credential vault for 1-tap quick sign-in on trusted personal devices.
 * Passwords are encrypted with AES-256-GCM via AndroidKeyStore and never stored in plaintext.
 */
public final class SavedAccountsStore {
    public static final String PROVIDER_PASSWORD = "password";
    public static final String PROVIDER_GOOGLE = "google";

    static final String PREFS_NAME = "loopi_saved_accounts_v1";
    static final int MAX_SAVED_ACCOUNTS = 5;

    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";
    private static final String KEY_ALIAS_PREFIX = "loopi_saved_login_aes_v1_";
    private static final String AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    /** Abstraction allowing deterministic AES-GCM verification in pure-JVM unit tests. */
    interface SecretProtector {
        String encrypt(String plaintext);
        String decrypt(String encodedCiphertext);
    }

    public static final class SavedAccount {
        private final String uid;
        private final String email;
        private final String displayName;
        private final String avatarUri;
        private final String provider;
        private final String encryptedSecret;
        private final long savedAt;

        SavedAccount(String uid, String email, String displayName, String avatarUri,
                     String provider, String encryptedSecret, long savedAt) {
            this.uid = uid == null ? "" : uid.trim();
            this.email = canonicalEmail(email);
            this.displayName = sanitizeDisplayName(displayName, this.email);
            this.avatarUri = avatarUri == null ? "" : avatarUri.trim();
            this.provider = PROVIDER_GOOGLE.equals(provider) ? PROVIDER_GOOGLE : PROVIDER_PASSWORD;
            this.encryptedSecret = encryptedSecret == null ? "" : encryptedSecret.trim();
            this.savedAt = savedAt;
        }

        public String getUid() { return uid; }
        public String getEmail() { return email; }
        public String getDisplayName() { return displayName; }
        public String getAvatarUri() { return avatarUri; }
        public String getProvider() { return provider; }
        String getEncryptedSecret() { return encryptedSecret; }
        public long getSavedAt() { return savedAt; }

        public boolean isGoogle() {
            return PROVIDER_GOOGLE.equals(provider);
        }

        public boolean hasQuickPassword() {
            return PROVIDER_PASSWORD.equals(provider) && !encryptedSecret.isEmpty();
        }

        public String getInitials() {
            String source = displayName.isEmpty() ? email : displayName;
            if (source.isEmpty()) return "L";
            String[] parts = source.trim().split("\\s+");
            if (parts.length >= 2 && !parts[0].isEmpty() && !parts[parts.length - 1].isEmpty()) {
                return ("" + parts[0].charAt(0) + parts[parts.length - 1].charAt(0))
                        .toUpperCase(Locale.ROOT);
            }
            return ("" + source.charAt(0)).toUpperCase(Locale.ROOT);
        }
    }

    private final SharedPreferences prefs;
    private final String scopeKey;
    private final SecretProtector protector;

    SavedAccountsStore(SharedPreferences prefs, String scopeKey, SecretProtector protector) {
        this.prefs = prefs;
        this.scopeKey = "accounts_" + (scopeKey == null || scopeKey.isEmpty() ? "default" : scopeKey);
        this.protector = protector;
    }

    private static SavedAccountsStore create(Context context, FirebaseApp app) {
        Context appCtx = context.getApplicationContext();
        String projectId = resolveProjectId(app);
        SharedPreferences sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return new SavedAccountsStore(sp, projectId, new KeyStoreSecretProtector(KEY_ALIAS_PREFIX + projectId));
    }

    private static SavedAccountsStore create(Context context) {
        FirebaseApp app = null;
        try {
            app = FirebaseApp.getInstance();
        } catch (IllegalStateException ignored) {
            // Default fallback scope when FirebaseApp is not initialized.
        }
        return create(context, app);
    }

    private static String resolveProjectId(FirebaseApp app) {
        if (app == null) return "default";
        try {
            String pid = app.getOptions().getProjectId();
            return pid == null || pid.trim().isEmpty() ? "default" : pid.trim();
        } catch (IllegalStateException unavailable) {
            return "default";
        }
    }

    // -------------------------------------------------------------------------
    // Public Static Facade
    // -------------------------------------------------------------------------

    public static List<SavedAccount> list(Context context) {
        if (context == null) return Collections.emptyList();
        return create(context).listAccounts();
    }

    public static boolean isSaved(Context context, String email) {
        if (context == null) return false;
        String normalized = canonicalEmail(email);
        if (normalized.isEmpty()) return false;
        for (SavedAccount acc : create(context).listAccounts()) {
            if (normalized.equals(acc.getEmail())) return true;
        }
        return false;
    }

    public static void savePasswordAccount(Context context, FirebaseUser user, String email, String rawPassword) {
        if (context == null) return;
        String uid = user == null ? "" : safeTrim(user.getUid());
        String resolvedEmail = canonicalEmail(email != null && !email.trim().isEmpty()
                ? email : (user == null ? "" : user.getEmail()));
        String displayName = user == null ? "" : safeTrim(user.getDisplayName());
        String avatarUri = resolveAvatar(context, user);
        create(context).upsertPassword(uid, resolvedEmail, displayName, avatarUri, rawPassword, System.currentTimeMillis());
    }

    public static void saveEmailShortcut(Context context, FirebaseUser user, String displayName, String avatarUri) {
        if (context == null || user == null) return;
        String email = canonicalEmail(user.getEmail());
        if (email.isEmpty()) return;
        String uid = safeTrim(user.getUid());
        String resolvedName = !safeTrim(displayName).isEmpty() ? safeTrim(displayName) : safeTrim(user.getDisplayName());
        String resolvedAvatar = !safeTrim(avatarUri).isEmpty() ? safeTrim(avatarUri) : resolveAvatar(context, user);
        boolean googleOnly = GoogleSignInHelper.isGoogleOnlyUser(user);
        SavedAccountsStore store = create(context);
        if (googleOnly) {
            store.upsertGoogle(uid, email, resolvedName, resolvedAvatar, System.currentTimeMillis());
        } else {
            store.upsertEmailOnlyPreservingSecret(uid, email, resolvedName, resolvedAvatar, System.currentTimeMillis());
        }
    }

    public static void saveGoogleAccount(Context context, FirebaseUser user) {
        if (context == null || user == null) return;
        String email = canonicalEmail(user.getEmail());
        if (email.isEmpty()) return;
        create(context).upsertGoogle(
                safeTrim(user.getUid()),
                email,
                safeTrim(user.getDisplayName()),
                resolveAvatar(context, user),
                System.currentTimeMillis());
    }

    public static String decryptPassword(Context context, String email) {
        if (context == null) return "";
        return create(context).revealPassword(email);
    }

    public static void clearBrokenPassword(Context context, String email) {
        if (context == null) return;
        create(context).clearSecretOnly(email);
    }

    public static void updatePasswordIfSaved(Context context, FirebaseUser user, String newPassword) {
        if (context == null || user == null || newPassword == null || newPassword.isEmpty()) return;
        create(context).rotateSavedPassword(safeTrim(user.getUid()), canonicalEmail(user.getEmail()), newPassword);
    }

    public static void syncProfileMetadataIfSaved(Context context, String uid, String email,
                                                  String displayName, String avatarUri) {
        if (context == null) return;
        create(context).updateMetadataIfPresent(uid, email, displayName, avatarUri);
    }

    public static void removeByEmail(Context context, String email) {
        if (context == null) return;
        create(context).deleteByEmail(email);
    }

    public static void removeByUid(Context context, String uid) {
        if (context == null) return;
        create(context).deleteByUid(uid);
    }

    public static void removeByUid(Context context, FirebaseApp app, String uid) {
        if (context == null || app == null) return;
        create(context, app).deleteByUid(uid);
    }

    private static String resolveAvatar(Context context, FirebaseUser user) {
        String localAvatar = ProfileAvatarStore.get(context);
        if (localAvatar != null && !localAvatar.trim().isEmpty()) {
            return localAvatar.trim();
        }
        if (user != null) {
            Uri photo = user.getPhotoUrl();
            if (photo != null) return photo.toString();
        }
        return "";
    }

    // -------------------------------------------------------------------------
    // Instance Operations (Unit-Testable)
    // -------------------------------------------------------------------------

    synchronized List<SavedAccount> listAccounts() {
        String raw = prefs.getString(scopeKey, "");
        if (raw == null || raw.trim().isEmpty()) return Collections.emptyList();
        List<SavedAccount> out = new ArrayList<>();
        try {
            JsonElement root = JsonParser.parseString(raw);
            if (!root.isJsonArray()) return Collections.emptyList();
            for (JsonElement el : root.getAsJsonArray()) {
                if (!el.isJsonObject()) continue;
                JsonObject obj = el.getAsJsonObject();
                String email = canonicalEmail(optString(obj, "email"));
                if (email.isEmpty()) continue;
                out.add(new SavedAccount(
                        optString(obj, "uid"),
                        email,
                        optString(obj, "displayName"),
                        optString(obj, "avatarUri"),
                        optString(obj, "provider"),
                        optString(obj, "secret"),
                        optLong(obj, "savedAt")));
            }
        } catch (RuntimeException malformed) {
            return Collections.emptyList();
        }
        Collections.sort(out, (a, b) -> Long.compare(b.savedAt, a.savedAt));
        if (out.size() > MAX_SAVED_ACCOUNTS) {
            return new ArrayList<>(out.subList(0, MAX_SAVED_ACCOUNTS));
        }
        return Collections.unmodifiableList(out);
    }

    synchronized void upsertPassword(String uid, String email, String displayName, String avatarUri,
                                     String rawPassword, long nowMillis) {
        String normalizedEmail = canonicalEmail(email);
        if (normalizedEmail.isEmpty() || rawPassword == null || rawPassword.isEmpty()) return;
        String encrypted = protector.encrypt(rawPassword);
        if (encrypted == null || encrypted.isEmpty()) return;

        List<SavedAccount> current = new ArrayList<>(listAccounts());
        SavedAccount previous = removeMatching(current, uid, normalizedEmail);
        String mergedName = firstNonEmpty(displayName, previous == null ? "" : previous.displayName);
        String mergedAvatar = firstNonEmpty(avatarUri, previous == null ? "" : previous.avatarUri);
        String mergedUid = firstNonEmpty(uid, previous == null ? "" : previous.uid);

        current.add(0, new SavedAccount(
                mergedUid, normalizedEmail, mergedName, mergedAvatar,
                PROVIDER_PASSWORD, encrypted, nowMillis));
        persist(current);
    }

    synchronized void upsertEmailOnlyPreservingSecret(String uid, String email, String displayName,
                                                      String avatarUri, long nowMillis) {
        String normalizedEmail = canonicalEmail(email);
        if (normalizedEmail.isEmpty()) return;
        List<SavedAccount> current = new ArrayList<>(listAccounts());
        SavedAccount previous = removeMatching(current, uid, normalizedEmail);
        String preservedSecret = previous != null && PROVIDER_PASSWORD.equals(previous.provider)
                ? previous.encryptedSecret : "";
        String mergedName = firstNonEmpty(displayName, previous == null ? "" : previous.displayName);
        String mergedAvatar = firstNonEmpty(avatarUri, previous == null ? "" : previous.avatarUri);
        String mergedUid = firstNonEmpty(uid, previous == null ? "" : previous.uid);

        current.add(0, new SavedAccount(
                mergedUid, normalizedEmail, mergedName, mergedAvatar,
                PROVIDER_PASSWORD, preservedSecret, nowMillis));
        persist(current);
    }

    synchronized void upsertGoogle(String uid, String email, String displayName, String avatarUri, long nowMillis) {
        String normalizedEmail = canonicalEmail(email);
        if (normalizedEmail.isEmpty()) return;
        List<SavedAccount> current = new ArrayList<>(listAccounts());
        SavedAccount previous = removeMatching(current, uid, normalizedEmail);
        String mergedName = firstNonEmpty(displayName, previous == null ? "" : previous.displayName);
        String mergedAvatar = firstNonEmpty(avatarUri, previous == null ? "" : previous.avatarUri);
        String mergedUid = firstNonEmpty(uid, previous == null ? "" : previous.uid);

        current.add(0, new SavedAccount(
                mergedUid, normalizedEmail, mergedName, mergedAvatar,
                PROVIDER_GOOGLE, "", nowMillis));
        persist(current);
    }

    synchronized String revealPassword(String email) {
        String normalized = canonicalEmail(email);
        if (normalized.isEmpty()) return "";
        for (SavedAccount acc : listAccounts()) {
            if (normalized.equals(acc.getEmail())) {
                if (!acc.hasQuickPassword()) return "";
                String plain = protector.decrypt(acc.encryptedSecret);
                if (plain == null || plain.isEmpty()) {
                    clearSecretOnly(normalized);
                    return "";
                }
                return plain;
            }
        }
        return "";
    }

    synchronized void clearSecretOnly(String email) {
        String normalized = canonicalEmail(email);
        if (normalized.isEmpty()) return;
        List<SavedAccount> current = new ArrayList<>(listAccounts());
        boolean changed = false;
        for (int i = 0; i < current.size(); i++) {
            SavedAccount acc = current.get(i);
            if (normalized.equals(acc.getEmail()) && !acc.encryptedSecret.isEmpty()) {
                current.set(i, new SavedAccount(
                        acc.uid, acc.email, acc.displayName, acc.avatarUri,
                        acc.provider, "", acc.savedAt));
                changed = true;
            }
        }
        if (changed) persist(current);
    }

    synchronized void rotateSavedPassword(String uid, String email, String newPassword) {
        if (newPassword == null || newPassword.isEmpty()) return;
        String normalizedEmail = canonicalEmail(email);
        List<SavedAccount> current = new ArrayList<>(listAccounts());
        boolean changed = false;
        for (int i = 0; i < current.size(); i++) {
            SavedAccount acc = current.get(i);
            boolean match = (!safeTrim(uid).isEmpty() && safeTrim(uid).equals(acc.uid))
                    || (!normalizedEmail.isEmpty() && normalizedEmail.equals(acc.email));
            if (match && PROVIDER_PASSWORD.equals(acc.provider) && acc.hasQuickPassword()) {
                String encrypted = protector.encrypt(newPassword);
                if (encrypted != null && !encrypted.isEmpty()) {
                    current.set(i, new SavedAccount(
                            firstNonEmpty(uid, acc.uid), acc.email, acc.displayName, acc.avatarUri,
                            PROVIDER_PASSWORD, encrypted, System.currentTimeMillis()));
                    changed = true;
                }
            }
        }
        if (changed) persist(current);
    }

    synchronized void updateMetadataIfPresent(String uid, String email, String displayName, String avatarUri) {
        String cleanUid = safeTrim(uid);
        String normalizedEmail = canonicalEmail(email);
        if (cleanUid.isEmpty() && normalizedEmail.isEmpty()) return;
        List<SavedAccount> current = new ArrayList<>(listAccounts());
        boolean changed = false;
        for (int i = 0; i < current.size(); i++) {
            SavedAccount acc = current.get(i);
            boolean match = (!cleanUid.isEmpty() && cleanUid.equals(acc.uid))
                    || (!normalizedEmail.isEmpty() && normalizedEmail.equals(acc.email));
            if (match) {
                String nextUid = firstNonEmpty(cleanUid, acc.uid);
                String nextName = firstNonEmpty(displayName, acc.displayName);
                String nextAvatar = firstNonEmpty(avatarUri, acc.avatarUri);
                if (!nextUid.equals(acc.uid) || !nextName.equals(acc.displayName)
                        || !nextAvatar.equals(acc.avatarUri)) {
                    current.set(i, new SavedAccount(
                            nextUid, acc.email, nextName, nextAvatar,
                            acc.provider, acc.encryptedSecret, acc.savedAt));
                    changed = true;
                }
            }
        }
        if (changed) persist(current);
    }

    synchronized void deleteByEmail(String email) {
        String normalized = canonicalEmail(email);
        if (normalized.isEmpty()) return;
        List<SavedAccount> current = new ArrayList<>(listAccounts());
        boolean removed = false;
        Iterator<SavedAccount> it = current.iterator();
        while (it.hasNext()) {
            if (normalized.equals(it.next().getEmail())) {
                it.remove();
                removed = true;
            }
        }
        if (removed) persist(current);
    }

    synchronized void deleteByUid(String uid) {
        String cleanUid = safeTrim(uid);
        if (cleanUid.isEmpty()) return;
        List<SavedAccount> current = new ArrayList<>(listAccounts());
        boolean removed = false;
        Iterator<SavedAccount> it = current.iterator();
        while (it.hasNext()) {
            if (cleanUid.equals(it.next().getUid())) {
                it.remove();
                removed = true;
            }
        }
        if (removed) persist(current);
    }

    private static SavedAccount removeMatching(List<SavedAccount> list, String uid, String normalizedEmail) {
        SavedAccount found = null;
        String cleanUid = safeTrim(uid);
        Iterator<SavedAccount> it = list.iterator();
        while (it.hasNext()) {
            SavedAccount item = it.next();
            boolean sameEmail = !normalizedEmail.isEmpty() && normalizedEmail.equals(item.getEmail());
            boolean sameUid = !cleanUid.isEmpty() && cleanUid.equals(item.getUid());
            if (sameEmail || sameUid) {
                if (found == null) found = item;
                it.remove();
            }
        }
        return found;
    }

    private void persist(List<SavedAccount> accounts) {
        Collections.sort(accounts, (a, b) -> Long.compare(b.savedAt, a.savedAt));
        int limit = Math.min(accounts.size(), MAX_SAVED_ACCOUNTS);
        JsonArray arr = new JsonArray();
        for (int i = 0; i < limit; i++) {
            SavedAccount acc = accounts.get(i);
            JsonObject obj = new JsonObject();
            obj.addProperty("uid", acc.uid);
            obj.addProperty("email", acc.email);
            obj.addProperty("displayName", acc.displayName);
            obj.addProperty("avatarUri", acc.avatarUri);
            obj.addProperty("provider", acc.provider);
            obj.addProperty("secret", acc.encryptedSecret);
            obj.addProperty("savedAt", acc.savedAt);
            arr.add(obj);
        }
        if (limit == 0) {
            prefs.edit().remove(scopeKey).commit();
        } else {
            prefs.edit().putString(scopeKey, arr.toString()).commit();
        }
    }

    private static String canonicalEmail(String email) {
        return AuthPolicy.normalizeEmail(email).toLowerCase(Locale.ROOT);
    }

    private static String sanitizeDisplayName(String displayName, String email) {
        String trimmed = safeTrim(displayName);
        if (!trimmed.isEmpty()) return trimmed;
        int at = email.indexOf('@');
        if (at > 0) {
            String local = email.substring(0, at).replace('.', ' ').replace('_', ' ').trim();
            if (!local.isEmpty()) {
                return Character.toUpperCase(local.charAt(0)) + local.substring(1);
            }
        }
        return email;
    }

    private static String firstNonEmpty(String preferred, String fallback) {
        String p = safeTrim(preferred);
        return !p.isEmpty() ? p : safeTrim(fallback);
    }

    private static String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String optString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        return el != null && el.isJsonPrimitive() ? el.getAsString() : "";
    }

    private static long optLong(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        try {
            return el != null && el.isJsonPrimitive() ? el.getAsLong() : 0L;
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    // -------------------------------------------------------------------------
    // Hardware-Backed AndroidKeyStore AES-256-GCM Protector
    // -------------------------------------------------------------------------

    static final class KeyStoreSecretProtector implements SecretProtector {
        private final String keyAlias;

        KeyStoreSecretProtector(String keyAlias) {
            this.keyAlias = keyAlias;
        }

        @Override
        public String encrypt(String plaintext) {
            if (plaintext == null || plaintext.isEmpty()) return "";
            try {
                SecretKey secretKey = getOrCreateSecretKey();
                Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
                cipher.init(Cipher.ENCRYPT_MODE, secretKey);
                byte[] iv = cipher.getIV();
                byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
                return packIvAndCiphertext(iv, encrypted);
            } catch (Exception failure) {
                return "";
            }
        }

        @Override
        public String decrypt(String encodedCiphertext) {
            if (encodedCiphertext == null || encodedCiphertext.isEmpty()) return "";
            try {
                KeyStore ks = KeyStore.getInstance(KEYSTORE_PROVIDER);
                ks.load(null);
                KeyStore.Entry entry = ks.getEntry(keyAlias, null);
                if (!(entry instanceof KeyStore.SecretKeyEntry)) return "";
                SecretKey secretKey = ((KeyStore.SecretKeyEntry) entry).getSecretKey();
                return unpackAndDecrypt(secretKey, encodedCiphertext);
            } catch (Exception failure) {
                return "";
            }
        }

        private SecretKey getOrCreateSecretKey() throws Exception {
            KeyStore ks = KeyStore.getInstance(KEYSTORE_PROVIDER);
            ks.load(null);
            KeyStore.Entry existing = ks.getEntry(keyAlias, null);
            if (existing instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) existing).getSecretKey();
            }
            KeyGenerator keyGen = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build();
            keyGen.init(spec);
            return keyGen.generateKey();
        }
    }

    private static final char[] HEX_CHARS = "0123456789abcdef".toCharArray();

    static String packIvAndCiphertext(byte[] iv, byte[] ciphertext) {
        if (iv == null || iv.length == 0 || iv.length > 64 || ciphertext == null) return "";
        byte[] combined = new byte[1 + iv.length + ciphertext.length];
        combined[0] = (byte) iv.length;
        System.arraycopy(iv, 0, combined, 1, iv.length);
        System.arraycopy(ciphertext, 0, combined, 1 + iv.length, ciphertext.length);
        char[] hex = new char[combined.length * 2];
        for (int i = 0; i < combined.length; i++) {
            int v = combined[i] & 0xFF;
            hex[i * 2] = HEX_CHARS[v >>> 4];
            hex[i * 2 + 1] = HEX_CHARS[v & 0x0F];
        }
        return new String(hex);
    }

    static String unpackAndDecrypt(SecretKey secretKey, String packedHex) throws GeneralSecurityException {
        if (packedHex == null || (packedHex.length() & 1) != 0) return "";
        byte[] combined = new byte[packedHex.length() / 2];
        for (int i = 0; i < combined.length; i++) {
            int hi = Character.digit(packedHex.charAt(i * 2), 16);
            int lo = Character.digit(packedHex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return "";
            combined[i] = (byte) ((hi << 4) | lo);
        }
        if (combined.length < 1 + 12 + 16) return "";
        int ivLen = combined[0] & 0xFF;
        if (ivLen < 12 || ivLen > 32 || combined.length <= 1 + ivLen + 16) return "";
        Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
        GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_BITS, combined, 1, ivLen);
        cipher.init(Cipher.DECRYPT_MODE, secretKey, spec);
        byte[] plainBytes = cipher.doFinal(combined, 1 + ivLen, combined.length - 1 - ivLen);
        return new String(plainBytes, StandardCharsets.UTF_8);
    }
}
