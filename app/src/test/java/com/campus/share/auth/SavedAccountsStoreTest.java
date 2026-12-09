package com.campus.share.auth;

import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class SavedAccountsStoreTest {

    private InMemorySharedPreferences prefs;
    private SavedAccountsStore store;

    @Before
    public void setUp() throws Exception {
        prefs = new InMemorySharedPreferences();
        KeyGenerator keyGen = KeyGenerator.getInstance("AES");
        keyGen.init(256);
        SecretKey aesKey = keyGen.generateKey();

        SavedAccountsStore.SecretProtector jvmAesGcmProtector = new SavedAccountsStore.SecretProtector() {
            @Override
            public String encrypt(String plaintext) {
                try {
                    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                    cipher.init(Cipher.ENCRYPT_MODE, aesKey);
                    byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
                    return SavedAccountsStore.packIvAndCiphertext(cipher.getIV(), encrypted);
                } catch (Exception e) {
                    return "";
                }
            }

            @Override
            public String decrypt(String encodedCiphertext) {
                try {
                    return SavedAccountsStore.unpackAndDecrypt(aesKey, encodedCiphertext);
                } catch (Exception e) {
                    return "";
                }
            }
        };
        store = new SavedAccountsStore(prefs, "loopi-test-proj", jvmAesGcmProtector);
    }

    @Test
    public void savesPasswordEncryptedWithAesGcmAndNeverWritesPlaintextToPreferences() {
        String rawSecret = "MatKhauBiMat@2026!";
        store.upsertPassword("uid_1", "  Ngan.User@Example.COM ", "Nguyễn Văn Ngân",
                "file:///avatar_1.jpg", rawSecret, 1000L);

        String storedJson = prefs.getString("accounts_loopi-test-proj", "");
        assertNotNull(storedJson);
        assertFalse("Raw password must never appear in persisted SharedPreferences JSON",
                storedJson.contains(rawSecret));

        List<SavedAccountsStore.SavedAccount> list = store.listAccounts();
        assertEquals(1, list.size());
        SavedAccountsStore.SavedAccount saved = list.get(0);
        assertEquals("uid_1", saved.getUid());
        assertEquals("ngan.user@example.com", saved.getEmail());
        assertEquals("Nguyễn Văn Ngân", saved.getDisplayName());
        assertEquals("NN", saved.getInitials());
        assertTrue(saved.hasQuickPassword());
        assertFalse(saved.isGoogle());

        assertEquals(rawSecret, store.revealPassword("NGAN.USER@example.com"));
    }

    @Test
    public void ordersMostRecentlyUsedCapsAtFiveAndMergesProfileMetadata() {
        for (int i = 1; i <= 6; i++) {
            store.upsertPassword("uid_" + i, "user" + i + "@loopi.vn", "", "",
                    "Pass000" + i, i * 100L);
        }
        List<SavedAccountsStore.SavedAccount> list = store.listAccounts();
        assertEquals(5, list.size());
        assertEquals("user6@loopi.vn", list.get(0).getEmail());
        assertEquals("user2@loopi.vn", list.get(4).getEmail());

        store.updateMetadataIfPresent("uid_6", "user6@loopi.vn", "Cô Hồng", "https://cdn/avatar.png");
        // Re-login without passing displayName preserves the synced metadata
        store.upsertPassword("uid_6", "user6@loopi.vn", "", "", "Pass0006_New", 999L);

        SavedAccountsStore.SavedAccount top = store.listAccounts().get(0);
        assertEquals("Cô Hồng", top.getDisplayName());
        assertEquals("CH", top.getInitials());
        assertEquals("https://cdn/avatar.png", top.getAvatarUri());
        assertEquals("Pass0006_New", store.revealPassword("user6@loopi.vn"));
    }

    @Test
    public void rotatesPasswordClearsBrokenSecretAndRemovesByUidOrEmail() {
        store.upsertPassword("uid_alpha", "alpha@loopi.vn", "Alpha", "", "OldPass123", 100L);
        store.upsertGoogle("uid_google", "guser@gmail.com", "Google User", "", 200L);

        store.rotateSavedPassword("uid_alpha", "alpha@loopi.vn", "RotatedPass456");
        assertEquals("RotatedPass456", store.revealPassword("alpha@loopi.vn"));

        store.clearSecretOnly("alpha@loopi.vn");
        assertEquals("", store.revealPassword("alpha@loopi.vn"));
        // Account shortcut remains for quick email fill even after stale password is cleared
        assertEquals(2, store.listAccounts().size());

        store.deleteByUid("uid_alpha");
        assertEquals(1, store.listAccounts().size());
        assertTrue(store.listAccounts().get(0).isGoogle());

        store.deleteByEmail("GUSER@gmail.com");
        assertTrue(store.listAccounts().isEmpty());
    }

    @Test
    public void tamperedCiphertextFailsAuthenticationAndAutoClearsBrokenSecret() {
        store.upsertPassword("uid_t", "tamper@loopi.vn", "Tamper Check", "", "ValidSecret99", 500L);
        String json = prefs.getString("accounts_loopi-test-proj", "");
        // Flip final hex nibble in stored AES-GCM authentication tag
        char lastChar = json.charAt(json.lastIndexOf('"') - 1);
        String corrupted = json.replace("\"secret\":\"", "\"secret\":\"00");
        prefs.edit().putString("accounts_loopi-test-proj", corrupted).commit();

        assertEquals("", store.revealPassword("tamper@loopi.vn"));
        assertFalse("Corrupted secret should be cleared automatically",
                store.listAccounts().get(0).hasQuickPassword());
    }

    private static final class InMemorySharedPreferences implements SharedPreferences {
        private final Map<String, Object> map = new HashMap<>();

        @Override public Map<String, ?> getAll() { return new HashMap<>(map); }
        @Override public String getString(String key, String defValue) {
            Object v = map.get(key);
            return v instanceof String ? (String) v : defValue;
        }
        @SuppressWarnings("unchecked")
        @Override public Set<String> getStringSet(String key, Set<String> defValues) {
            Object v = map.get(key);
            return v instanceof Set ? (Set<String>) v : defValues;
        }
        @Override public int getInt(String key, int defValue) {
            Object v = map.get(key);
            return v instanceof Integer ? (Integer) v : defValue;
        }
        @Override public long getLong(String key, long defValue) {
            Object v = map.get(key);
            return v instanceof Long ? (Long) v : defValue;
        }
        @Override public float getFloat(String key, float defValue) {
            Object v = map.get(key);
            return v instanceof Float ? (Float) v : defValue;
        }
        @Override public boolean getBoolean(String key, boolean defValue) {
            Object v = map.get(key);
            return v instanceof Boolean ? (Boolean) v : defValue;
        }
        @Override public boolean contains(String key) { return map.containsKey(key); }
        @Override public Editor edit() {
            return new Editor() {
                private final Map<String, Object> staged = new HashMap<>();
                private boolean clearAll;

                @Override public Editor putString(String k, String v) { staged.put(k, v); return this; }
                @Override public Editor putStringSet(String k, Set<String> v) { staged.put(k, v); return this; }
                @Override public Editor putInt(String k, int v) { staged.put(k, v); return this; }
                @Override public Editor putLong(String k, long v) { staged.put(k, v); return this; }
                @Override public Editor putFloat(String k, float v) { staged.put(k, v); return this; }
                @Override public Editor putBoolean(String k, boolean v) { staged.put(k, v); return this; }
                @Override public Editor remove(String k) { staged.put(k, null); return this; }
                @Override public Editor clear() { clearAll = true; return this; }
                @Override public boolean commit() {
                    if (clearAll) map.clear();
                    for (Map.Entry<String, Object> e : staged.entrySet()) {
                        if (e.getValue() == null) map.remove(e.getKey());
                        else map.put(e.getKey(), e.getValue());
                    }
                    return true;
                }
                @Override public void apply() { commit(); }
            };
        }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
    }
}
