package com.slowdns.connect;

import org.junit.Test;
import static org.junit.Assert.*;

public class ConnectionSettingsTest {
    @Test public void retryLimitCountsRetriesAfterInitialAttemptAndDelayStaysFixed() {
        ConnectionSettings settings = new ConnectionSettings(false, false, 3, 2);
        for (int failures = 1; failures <= 3; failures++) {
            assertTrue(settings.shouldRetry(failures));
            assertEquals(2000, settings.retryWaitMillis());
        }
        assertFalse(settings.shouldRetry(4));
    }

    @Test public void zeroMeansUnlimitedRetries() {
        assertTrue(new ConnectionSettings(true, true, 0, 5).shouldRetry(100000));
    }

    @Test public void invalidSettingsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ConnectionSettings(true, true, -1, 2));
        assertThrows(IllegalArgumentException.class, () -> new ConnectionSettings(true, true, 101, 2));
        assertThrows(IllegalArgumentException.class, () -> new ConnectionSettings(true, true, 5, 0));
        assertThrows(IllegalArgumentException.class, () -> new ConnectionSettings(true, true, 5, 61));
    }
}
