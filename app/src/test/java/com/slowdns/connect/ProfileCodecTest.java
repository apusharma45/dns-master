package com.slowdns.connect;

import org.junit.Test;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static org.junit.Assert.*;

public class ProfileCodecTest {
    @Test public void roundTripPreservesEveryConnectionFieldAndPasswordExactly() throws Exception {
        SavedProfile profile = ProfileBookTest.profile("প্রোফাইল", "  secret\"\\বাংলা  ");
        ProfileBook book = ProfileBook.empty().save(profile);
        assertEquals(book, ProfileCodec.decode(ProfileCodec.encode(book, true)));
        assertEquals(ProfileBook.empty(), ProfileCodec.decode(ProfileCodec.encode(ProfileBook.empty(), true)));
    }

    @Test public void passwordsAreOptionalInPortableExports() throws Exception {
        SavedProfile profile = ProfileBookTest.profile("Demo", "private-password");
        byte[] encoded = ProfileCodec.encode(ProfileBook.empty().save(profile), false);
        assertFalse(new String(encoded, StandardCharsets.UTF_8).contains("password"));
        SavedProfile decoded = ProfileCodec.decode(encoded).selected();
        assertEquals("", decoded.password());
        assertEquals(profile.host(), decoded.host());
        assertEquals(profile.publicKey(), decoded.publicKey());
        assertEquals(".sdns", ProfileCodec.EXTENSION);
    }

    @Test public void malformedUnsupportedAndOversizedFilesFailWithoutChangingAnExistingBook() throws Exception {
        ProfileBook existing = ProfileBook.empty().save(ProfileBookTest.profile("Existing", "kept"));
        byte[] valid = ProfileCodec.encode(existing, true);
        for (String key : List.of("format", "version", "selectedProfileId")) {
            JSONObject root = new JSONObject(new String(valid, StandardCharsets.UTF_8));
            root.put(key, key.equals("version") ? 99 : "wrong");
            assertThrows(java.io.IOException.class, () -> ProfileCodec.decode(root.toString().getBytes(StandardCharsets.UTF_8)));
        }
        JSONObject wrongPort = new JSONObject(new String(valid, StandardCharsets.UTF_8));
        wrongPort.getJSONArray("profiles").getJSONObject(0).put("port", "22");
        assertThrows(java.io.IOException.class, () -> ProfileCodec.decode(wrongPort.toString().getBytes(StandardCharsets.UTF_8)));
        assertThrows(java.io.IOException.class, () -> ProfileCodec.decode(new byte[ProfileCodec.MAX_BYTES + 1]));
        assertThrows(java.io.IOException.class, () -> ProfileCodec.decode("{} trailing-data".getBytes(StandardCharsets.UTF_8)));
        assertThrows(java.io.IOException.class, () -> ProfileCodec.decode(new byte[] {(byte) 0xff}));
        assertEquals("kept", existing.selected().password());
        assertEquals(1, existing.profiles().size());
    }

    @Test public void connectionSettingsAreNotPartOfTheImportExportFormat() throws Exception {
        byte[] encoded = ProfileCodec.encode(ProfileBook.empty().save(ProfileBookTest.profile("Demo", "")), false);
        JSONObject root = new JSONObject(new String(encoded, StandardCharsets.UTF_8));
        assertFalse(root.has("settings"));
        root.put("settings", new JSONObject().put("retry_limit", 99).put("mtu", 9999));
        assertEquals("Demo", ProfileCodec.decode(root.toString().getBytes(StandardCharsets.UTF_8)).selected().name());
    }
}
