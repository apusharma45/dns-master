package com.slowdns.connect;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class ProfileCipher {
    private static final byte[] AAD = "SlowDNS Connect profiles v1".getBytes(StandardCharsets.UTF_8);

    static byte[] encrypt(byte[] plain, SecretKey key) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        cipher.updateAAD(AAD);
        byte[] iv = cipher.getIV();
        if (iv.length != 12) throw new GeneralSecurityException("Unsupported encryption IV");
        byte[] ciphertext = cipher.doFinal(plain);
        byte[] result = new byte[13 + ciphertext.length];
        result[0] = 1;
        System.arraycopy(iv, 0, result, 1, 12);
        System.arraycopy(ciphertext, 0, result, 13, ciphertext.length);
        return result;
    }

    static byte[] decrypt(byte[] encoded, SecretKey key) throws GeneralSecurityException {
        if (encoded.length < 29 || encoded[0] != 1 || encoded.length > ProfileCodec.MAX_BYTES + 29) {
            throw new GeneralSecurityException("Invalid encrypted profile storage");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, Arrays.copyOfRange(encoded, 1, 13)));
        cipher.updateAAD(AAD);
        return cipher.doFinal(encoded, 13, encoded.length - 13);
    }
}
