package com.slowdns.connect;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import javax.crypto.SecretKey;

final class ProfileStore {
    private static final String ALIAS = "slowdns_connect_profiles_v1";
    private final AtomicFile file;
    private final AtomicFile legacy;

    ProfileStore(Context context) {
        file = new AtomicFile(new File(context.getFilesDir(), "profiles.json"));
        legacy = new AtomicFile(new File(context.getFilesDir(), "profiles.enc"));
    }

    ProfileBook load() throws IOException, GeneralSecurityException {
        try { return ProfileCodec.decode(file.readFully()); }
        catch (FileNotFoundException firstLaunch) {
            if (file.getBaseFile().exists() || new File(file.getBaseFile().getPath() + ".bak").exists()) throw firstLaunch;
        }
        byte[] encoded;
        try { encoded = legacy.readFully(); }
        catch (FileNotFoundException firstLaunch) {
            if (legacy.getBaseFile().exists() || new File(legacy.getBaseFile().getPath() + ".bak").exists()) throw firstLaunch;
            return ProfileBook.empty();
        }
        ProfileBook migrated = ProfileCodec.decode(ProfileCipher.decrypt(encoded, legacyKey()));
        save(migrated);
        if (!migrated.equals(ProfileCodec.decode(file.readFully()))) throw new IOException("Profile migration did not finish");
        legacy.delete();
        return migrated;
    }

    void save(ProfileBook book) throws IOException, GeneralSecurityException {
        byte[] encoded = ProfileCodec.encode(book, true);
        FileOutputStream output = file.startWrite();
        try {
            output.write(encoded);
            file.finishWrite(output);
        } catch (IOException failure) {
            file.failWrite(output);
            throw failure;
        }
    }

    // Read-only compatibility with v1.3.0. New profiles never use encryption or create keys.
    private SecretKey legacyKey() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS)) return (SecretKey) store.getKey(ALIAS, null);
        throw new GeneralSecurityException("Saved profile key is unavailable");
    }
}
