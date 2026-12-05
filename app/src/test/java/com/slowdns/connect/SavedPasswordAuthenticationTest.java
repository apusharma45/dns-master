package com.slowdns.connect;

import org.junit.Test;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import java.util.UUID;
import static org.junit.Assert.*;

public class SavedPasswordAuthenticationTest {
    @Test(timeout = 20000) public void savedPasswordAuthenticatesWithExactSpacesAndPunctuation() throws Exception {
        String password = "  correct-P@ss:word!\\\"  ";
        SavedProfile original = new SavedProfile(UUID.randomUUID().toString(), "Test", "127.0.0.1", 22,
            "saved-user", password, "1.1.1.1", "ns.example.net", "a".repeat(64));
        SavedProfile loaded = ProfileCodec.decode(ProfileCodec.encode(ProfileBook.empty().save(original), true)).selected();
        SshServer server = SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");
        server.setPort(0);
        SimpleGeneratorHostKeyProvider keys = new SimpleGeneratorHostKeyProvider();
        keys.setAlgorithm("RSA");
        keys.setKeySize(2048);
        server.setKeyPairProvider(keys);
        server.setPasswordAuthenticator((user, supplied, session) -> user.equals("saved-user") && supplied.equals(password));
        Session ssh = null;
        try {
            server.start();
            ssh = new JSch().getSession(loaded.user(), loaded.host(), server.getPort());
            ssh.setConfig("StrictHostKeyChecking", "no");
            ssh.setConfig("PreferredAuthentications", "password,keyboard-interactive");
            ssh.setPassword(loaded.password());
            ssh.connect(10000);
            assertTrue(ssh.isConnected());
            assertEquals(password, loaded.password());
        } finally {
            if (ssh != null) ssh.disconnect();
            server.stop(true);
        }
    }
}
