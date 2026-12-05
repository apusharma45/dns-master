package com.slowdns.connect;

import org.junit.Test;
import com.jcraft.jsch.Logger;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class HandshakeLogTest {
    @Test public void knownStagesAreLoggedOnceAndArbitraryDiagnosticsAreDiscarded() {
        List<String> messages = new ArrayList<>();
        HandshakeLog log = new HandshakeLog(messages::add);
        log.log(Logger.INFO, "password=private-secret");
        log.log(Logger.INFO, "Remote version string: private-banner");
        log.log(Logger.INFO, "Remote version string: private-banner");
        log.log(Logger.INFO, "kex: algorithm: curve25519-sha256");
        log.log(Logger.INFO, "kex: host key algorithm: ssh-ed25519");
        log.log(Logger.INFO, "Next authentication method: password");
        log.log(Logger.INFO, "kex: algorithm: bad\nprivate-secret");
        assertEquals(4, messages.size());
        assertTrue(messages.get(1).contains("curve25519-sha256"));
        assertTrue(messages.get(2).contains("ssh-ed25519"));
        assertFalse(messages.toString().contains("private"));
        log.finish();
        log.log(Logger.INFO, "SSH_MSG_NEWKEYS received");
        assertEquals(4, messages.size());
        assertFalse(log.isEnabled(Logger.INFO));
    }
}
