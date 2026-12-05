package com.slowdns.connect;

import org.junit.Test;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import static org.junit.Assert.*;

public class ProfileCipherTest {
    private static byte[] legacy() {
        // Produced by the v1.3.0 writer, not by the current migration code.
        return Base64.getDecoder().decode("AX3IhpK8DTe6Aocf8Vy2GohkGDV14P9cQyROuHcAG/h421xJLQJU8VUDQxvXgQs4/Q==");
    }
    private static SecretKey key() {
        return new SecretKeySpec("0123456789ABCDEF0123456789ABCDEF".getBytes(StandardCharsets.UTF_8), "AES");
    }

    @Test public void legacyPasswordIsRecoveredWithoutTrimmingOrEncodingChanges() throws Exception {
        assertEquals("  legacy-password!  ", new String(ProfileCipher.decrypt(legacy(), key()), StandardCharsets.UTF_8));
    }

    @Test public void damagedLegacyStorageIsRejectedInsteadOfReplacingProfiles() {
        byte[] bytes = legacy();
        bytes[bytes.length - 1] ^= 1;
        assertThrows(java.security.GeneralSecurityException.class, () -> ProfileCipher.decrypt(bytes, key()));
        assertThrows(java.security.GeneralSecurityException.class, () -> ProfileCipher.decrypt(new byte[0], key()));
    }
}
