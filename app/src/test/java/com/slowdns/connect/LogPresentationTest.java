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
            "SSH key exchange: curve25519-sha256 (15 ms)",
            "SSH authentication accepted (20 ms)", "Local SOCKS5 listener ready; preparing DNS mapping",
            "VPN interface created; starting packet forwarding engine"}) {
            assertNull(message, LogPresentation.concise("12:00:00   " + message));
        }
    }

    @Test public void troubleshootingMilestonesAreVisibleWithoutProtocolChatter() {
        assertEquals("DNS client ready; contacting SSH server", LogPresentation.concise("DNS listener ready (10 ms). Starting SSH handshake."));
        assertEquals("SSH server responded", LogPresentation.concise("SSH server greeting received (20 ms)"));
        assertEquals("Secure SSH channel established", LogPresentation.concise("SSH encrypted channel ready; authenticating (25 ms)"));
        assertEquals("Authenticating SSH account (password)", LogPresentation.concise("SSH password authentication started (30 ms)"));
        assertEquals("Authenticating SSH account (interactive)", LogPresentation.concise("SSH interactive authentication started (35 ms)"));
        assertNotNull(LogPresentation.concise("DNS/SSH connection setup timed out"));
    }

    @Test public void connectedTrafficDebuggingIsHidden() {
        assertNull(LogPresentation.concise("12:00:00   Traffic: up 10 KiB, down 20 KiB; flows 3; TCP failures 0"));
        assertNull(LogPresentation.concise("12:00:00   Unsupported UDP rejected locally so apps can retry over TCP"));
    }
}
