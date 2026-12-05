package com.slowdns.connect;

import org.junit.Test;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

public class ProfileCipherTest {
    private static SecretKey key() throws Exception {
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        return generator.generateKey();
    }

    @Test public void encryptedProfilesRoundTripAndUseFreshNonces() throws Exception {
        SecretKey key = key();
        byte[] plain = "saved-password-value".getBytes(StandardCharsets.UTF_8);
        byte[] first = ProfileCipher.encrypt(plain, key);
        byte[] second = ProfileCipher.encrypt(plain, key);
        assertArrayEquals(plain, ProfileCipher.decrypt(first, key));
        assertFalse(java.util.Arrays.equals(first, second));
        assertFalse(new String(first, StandardCharsets.UTF_8).contains("saved-password-value"));
    }

    @Test public void tamperedCiphertextAndWrongKeysAreRejected() throws Exception {
        SecretKey key = key();
        byte[] encrypted = ProfileCipher.encrypt(new byte[] {1, 2, 3}, key);
        assertThrows(java.security.GeneralSecurityException.class, () -> ProfileCipher.decrypt(encrypted, key()));
        encrypted[encrypted.length - 1] ^= 1;
        assertThrows(java.security.GeneralSecurityException.class, () -> ProfileCipher.decrypt(encrypted, key));
        assertThrows(java.security.GeneralSecurityException.class, () -> ProfileCipher.decrypt(new byte[0], key));
    }
}
