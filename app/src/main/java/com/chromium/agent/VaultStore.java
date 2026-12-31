package com.chromium.agent;
import android.content.*;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
/** Android Keystore-backed credential vault. Secrets are encrypted at rest and never exported. */
        public final class VaultStore {
    private final Context c;
    private static final String PREF = "chromium_vault", ALIAS = "chromium_vault_aes";
    public VaultStore(Context c) {
        this.c = c.getApplicationContext();
    }
    private SecretKey key()throws Exception {
        if (Build.VERSION.SDK_INT<23)throw new Exception(
                "Secure plugin credential storage requires Android 6 or later.");
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS, null);
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT|
                KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build());
        return g.generateKey();
    }
    public void put(String name, String secret)throws Exception {
        if (name == null || !name.matches("[A-Za-z0-9._-]{1,64}"))throw new Exception(
                "Invalid credential name");
        if (secret == null || secret.isEmpty())throw new Exception(
                "Credential secret cannot be empty.");
        if (secret.length()>32768)throw new Exception("Credential secret exceeds the 32 KB limit.");
        Cipher x = Cipher.getInstance("AES/GCM/NoPadding");
        x.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = x.getIV(), ct = x.doFinal(secret.getBytes("UTF-8"));
        byte[] all = new byte[iv.length+ct.length];
        System.arraycopy(iv, 0, all, 0, iv.length);
        System.arraycopy(ct, 0, all, iv.length, ct.length);
        c.getSharedPreferences(PREF, 0).edit().putString(name, Base64.encodeToString(all,
                Base64.NO_WRAP)).apply();
    }
    public String get(String name)throws Exception {
        String v = c.getSharedPreferences(PREF, 0).getString(name, "");
        if (v.isEmpty())return "";
        byte[] all = Base64.decode(v, Base64.NO_WRAP);
        byte[] iv = new byte[12], ct = new byte[all.length-12];
        System.arraycopy(all, 0, iv, 0, 12);
        System.arraycopy(all, 12, ct, 0, ct.length);
        Cipher x = Cipher.getInstance("AES/GCM/NoPadding");
        x.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
        return new String(x.doFinal(ct), "UTF-8");
    }
    public String[] names() {
        return c.getSharedPreferences(PREF, 0).getAll().keySet().toArray(new String[0]);
    }
    public void delete(String name) {
        c.getSharedPreferences(PREF, 0).edit().remove(name).apply();
    }
}
