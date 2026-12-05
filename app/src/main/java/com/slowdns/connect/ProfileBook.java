package com.slowdns.connect;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.Collections;

record ProfileBook(List<SavedProfile> profiles, String selectedId) {
    static final int MAX_PROFILES = 100;

    ProfileBook {
        profiles = Collections.unmodifiableList(new ArrayList<>(profiles));
        if (profiles.size() > MAX_PROFILES) throw new IllegalArgumentException("At most 100 profiles are supported");
        Set<String> ids = new HashSet<>();
        for (SavedProfile profile : profiles) {
            if (!ids.add(profile.id())) throw new IllegalArgumentException("Duplicate profile ID");
        }
        if (profiles.isEmpty()) {
            if (selectedId != null) throw new IllegalArgumentException("Empty profile list has a selection");
        } else if (selectedId == null || !ids.contains(selectedId)) {
            throw new IllegalArgumentException("Selected profile is missing");
        }
    }

    static ProfileBook empty() { return new ProfileBook(Collections.emptyList(), null); }
    SavedProfile selected() { return find(selectedId); }
    SavedProfile find(String id) {
        for (SavedProfile profile : profiles) if (profile.id().equals(id)) return profile;
        return null;
    }

    ProfileBook select(String id) { return new ProfileBook(profiles, id); }

    ProfileBook save(SavedProfile profile) {
        List<SavedProfile> updated = new ArrayList<>(profiles);
        for (int i = 0; i < updated.size(); i++) {
            if (updated.get(i).id().equals(profile.id())) {
                updated.set(i, profile);
                return new ProfileBook(updated, selectedId);
            }
        }
        updated.add(profile);
        return new ProfileBook(updated, profile.id());
    }

    ProfileBook remove(String id) {
        List<SavedProfile> updated = new ArrayList<>(profiles);
        updated.removeIf(profile -> profile.id().equals(id));
        String next = id.equals(selectedId) ? (updated.isEmpty() ? null : updated.get(0).id()) : selectedId;
        return new ProfileBook(updated, next);
    }

    ProfileBook appendImported(ProfileBook imported) {
        List<SavedProfile> updated = new ArrayList<>(profiles);
        String selection = selectedId;
        for (SavedProfile profile : imported.profiles()) {
            SavedProfile copy = profile.copyWithId(UUID.randomUUID().toString());
            updated.add(copy);
            if (profiles.isEmpty() && profile.id().equals(imported.selectedId())) selection = copy.id();
        }
        return new ProfileBook(updated, selection);
    }
}
