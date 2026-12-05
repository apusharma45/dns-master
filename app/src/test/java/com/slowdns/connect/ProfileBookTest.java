package com.slowdns.connect;

import org.junit.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.Assert.*;

public class ProfileBookTest {
    static SavedProfile profile(String name, String password) {
        return new SavedProfile(UUID.randomUUID().toString(), name, "ssh.example.net", 22, "demo", password,
            "1.1.1.1", "ns.example.net", "a".repeat(64));
    }

    @Test public void firstLaunchHasNoPrefilledProfiles() {
        assertTrue(ProfileBook.empty().profiles().isEmpty());
        assertNull(ProfileBook.empty().selected());
    }

    @Test public void selectionAndEditingAreIndependentAndOrderingIsStable() {
        SavedProfile first = profile("First", "one");
        SavedProfile second = profile("Second", "two");
        ProfileBook book = ProfileBook.empty().save(first).save(second).select(first.id());
        SavedProfile edited = new SavedProfile(second.id(), "Edited", second.host(), 2222, second.user(),
            "updated", second.resolver(), second.ns(), second.publicKey());
        book = book.save(edited);
        assertEquals(first.id(), book.selectedId());
        assertEquals("First", book.profiles().get(0).name());
        assertEquals("Edited", book.profiles().get(1).name());
        assertEquals("updated", book.select(second.id()).selected().password());
    }

    @Test public void importAppendsCopiesWithoutOverwritingExistingProfilesOrSelection() {
        SavedProfile original = profile("Saved", "secret");
        ProfileBook book = ProfileBook.empty().save(original);
        ProfileBook imported = book.appendImported(book);
        assertEquals(2, imported.profiles().size());
        assertEquals(original.id(), imported.selectedId());
        assertNotEquals(original.id(), imported.profiles().get(1).id());
        assertEquals("secret", imported.profiles().get(1).password());
        assertEquals(1, book.profiles().size());
    }

    @Test public void importIntoEmptyBookPreservesExportedSelectionUsingNewIds() {
        SavedProfile one = profile("One", "");
        SavedProfile two = profile("Two", "");
        ProfileBook result = ProfileBook.empty().appendImported(new ProfileBook(List.of(one, two), two.id()));
        assertEquals("Two", result.selected().name());
        assertNotEquals(two.id(), result.selectedId());
    }

    @Test public void deletionLeavesAValidSelectionIncludingAnEmptyList() {
        SavedProfile one = profile("One", "");
        SavedProfile two = profile("Two", "");
        ProfileBook book = ProfileBook.empty().save(one).save(two).remove(two.id());
        assertEquals(one.id(), book.selectedId());
        book = book.remove(one.id());
        assertNull(book.selected());
        assertTrue(book.profiles().isEmpty());
    }

    @Test public void invalidPortMissingSelectionAndDuplicateIdsAreRejected() {
        SavedProfile profile = profile("One", "");
        assertThrows(IllegalArgumentException.class, () -> new ProfileBook(List.of(profile), "missing"));
        assertThrows(IllegalArgumentException.class, () -> new ProfileBook(List.of(profile, profile), profile.id()));
        assertThrows(IllegalArgumentException.class, () -> new SavedProfile(UUID.randomUUID().toString(), "", "host", 22, "", "", "", "", ""));
        assertThrows(IllegalArgumentException.class, () -> new SavedProfile(UUID.randomUUID().toString(), "Name", "host", 65536, "", "", "", "", ""));
        assertFalse(profile("Private", "password-secret").toString().contains("password-secret"));
    }
}
