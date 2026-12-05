package com.slowdns.connect;

import org.junit.Test;
import static org.junit.Assert.*;

public class LogPresentationTest {
    @Test public void importantEventsRemainVisibleWithTheirTimestamps() {
        assertEquals("12:00:00   SSH authentication successful", LogPresentation.concise("12:00:00   SSH authenticated through SlowDNS (800 ms total)"));
        assertEquals("12:00:00   Starting connection (attempt 1)", LogPresentation.concise("12:00:00   Connection attempt 1"));
        assertNotNull(LogPresentation.concise("12:00:00   SSH fingerprint: SHA256:example"));
        assertNotNull(LogPresentation.concise("12:00:00   VPN connected (1200 ms)"));
        assertNotNull(LogPresentation.concise("12:00:00   SSH authentication failed"));
        assertNotNull(LogPresentation.concise("12:00:00   Retry 1/5 in 2 seconds"));
    }

    @Test public void fineGrainedHandshakeAndSetupStepsAreHidden() {
        for (String message : new String[] {"Settings: keep-alive on", "DNS resolver: x; NS: y", "SSH endpoint: host:22",
            "SSH server greeting received (10 ms)", "SSH key exchange: curve25519-sha256 (15 ms)",
            "SSH authentication accepted (20 ms)", "Local SOCKS5 listener ready; preparing DNS mapping",
            "VPN interface created; starting packet forwarding engine"}) {
            assertNull(message, LogPresentation.concise("12:00:00   " + message));
        }
    }
}
