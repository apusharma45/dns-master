package com.slowdns.connect;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

final class ProfileCodec {
    static final int MAX_BYTES = 1024 * 1024;
    static final String EXTENSION = ".sdns";
    static final String MIME_TYPE = "application/vnd.slowdns-connect.config";

    static byte[] encode(ProfileBook book, boolean includePasswords) throws IOException {
        try {
            JSONObject root = new JSONObject().put("format", "slowdns-connect").put("version", 1);
            root.put("selectedProfileId", book.selectedId() == null ? JSONObject.NULL : book.selectedId());
            JSONArray profiles = new JSONArray();
            for (SavedProfile profile : book.profiles()) {
                JSONObject entry = new JSONObject().put("id", profile.id()).put("name", profile.name())
                    .put("host", profile.host()).put("port", profile.port()).put("username", profile.user())
                    .put("resolver", profile.resolver()).put("ns", profile.ns()).put("publicKey", profile.publicKey());
                if (includePasswords) entry.put("password", profile.password());
                profiles.put(entry);
            }
            byte[] bytes = root.put("profiles", profiles).toString(2).getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_BYTES) throw new IOException("Configuration file is too large");
            return bytes;
        } catch (org.json.JSONException failure) {
            throw new IOException("Cannot encode configuration", failure);
        }
    }

    static ProfileBook decode(byte[] bytes) throws IOException {
        if (bytes.length > MAX_BYTES) throw new IOException("Configuration file exceeds 1 MiB");
        try {
            String json = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
            JSONTokener tokens = new JSONTokener(json);
            Object parsed = tokens.nextValue();
            if (!(parsed instanceof JSONObject root) || tokens.nextClean() != 0
                || !"slowdns-connect".equals(root.get("format")) || integer(root, "version") != 1) {
                throw new IOException("Unsupported .sdns configuration");
            }
            JSONArray entries = root.getJSONArray("profiles");
            if (entries.length() > ProfileBook.MAX_PROFILES) throw new IOException("Too many profiles");
            List<SavedProfile> profiles = new ArrayList<>();
            for (int i = 0; i < entries.length(); i++) {
                JSONObject p = entries.getJSONObject(i);
                profiles.add(new SavedProfile(string(p, "id"), string(p, "name"), string(p, "host"),
                    integer(p, "port"), string(p, "username"), p.has("password") ? string(p, "password") : "",
                    string(p, "resolver"), string(p, "ns"), string(p, "publicKey")));
            }
            String selected = root.isNull("selectedProfileId") ? null : string(root, "selectedProfileId");
            return new ProfileBook(profiles, selected);
        } catch (org.json.JSONException | IllegalArgumentException | java.nio.charset.CharacterCodingException failure) {
            throw new IOException("Invalid .sdns configuration", failure);
        }
    }

    private static String string(JSONObject object, String key) throws org.json.JSONException, IOException {
        Object value = object.get(key);
        if (!(value instanceof String text)) throw new IOException("Invalid configuration field type");
        return text;
    }

    private static int integer(JSONObject object, String key) throws org.json.JSONException, IOException {
        Object value = object.get(key);
        if (!(value instanceof Number number) || number.doubleValue() != number.intValue()) {
            throw new IOException("Invalid configuration number");
        }
        return number.intValue();
    }
}
