package com.slowdns.connect;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

final class ProfileStore {
    private static final String ALIAS = "slowdns_connect_profiles_v1";
    private final AtomicFile file;

    ProfileStore(Context context) { file = new AtomicFile(new File(context.getFilesDir(), "profiles.enc")); }

    ProfileBook load() throws IOException, GeneralSecurityException {
        byte[] encoded;
        try { encoded = file.readFully(); }
        catch (FileNotFoundException firstLaunch) {
            if (file.getBaseFile().exists() || new File(file.getBaseFile().getPath() + ".bak").exists()) throw firstLaunch;
            return ProfileBook.empty();
        }
        return ProfileCodec.decode(ProfileCipher.decrypt(encoded, key(false)));
    }

    void save(ProfileBook book) throws IOException, GeneralSecurityException {
        byte[] encoded = ProfileCipher.encrypt(ProfileCodec.encode(book, true), key(true));
        FileOutputStream output = file.startWrite();
        try {
            output.write(encoded);
            file.finishWrite(output);
        } catch (IOException failure) {
            file.failWrite(output);
            throw failure;
        }
    }

    private SecretKey key(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS)) return (SecretKey) store.getKey(ALIAS, null);
        if (!create) throw new GeneralSecurityException("Saved profile key is unavailable");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return generator.generateKey();
    }
}
