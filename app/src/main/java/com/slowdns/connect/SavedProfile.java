package com.slowdns.connect;

import java.util.UUID;

record SavedProfile(String id, String name, String host, int port, String user, String password,
                    String resolver, String ns, String publicKey) {
    SavedProfile {
        if (id == null || !UUID.fromString(id).toString().equals(id)) throw new IllegalArgumentException("Invalid profile ID");
        name = field(name, 80, true);
        host = field(host, 253, true);
        user = field(user, 256, false);
        resolver = field(resolver, 253, false);
        ns = field(ns, 253, false);
        publicKey = field(publicKey, 128, false);
        if (password == null || password.length() > 4096) throw new IllegalArgumentException("Invalid password length");
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Invalid SSH port");
    }

    private static String field(String value, int limit, boolean required) {
        if (value == null) throw new IllegalArgumentException("Missing profile field");
        value = value.trim();
        if (value.length() > limit || (required && value.isEmpty()) || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid profile field");
        }
        return value;
    }

    SavedProfile copyWithId(String newId) {
        return new SavedProfile(newId, name, host, port, user, password, resolver, ns, publicKey);
    }

    @Override public String toString() { return "SavedProfile[id=" + id + "]"; }
}
