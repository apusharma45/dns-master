package com.slowdns.client;

import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SocketFactory;
import com.jcraft.jsch.UserInfo;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;

final class Tunnel implements AutoCloseable {
    private static final String LOOPBACK = "127.0.0.1";
    private volatile Process dns;
    private volatile Session ssh;
    private volatile Socket socket;
    private volatile boolean closed;
    Session session() { return ssh; }

    void connect(Path executable, String host, int port, String resolver, String ns,
                 String dnsKey, String username, String password, String fingerprint,
                 java.util.function.Consumer<String> log) throws Exception {
        int localPort;
        try (ServerSocket reservation = new ServerSocket()) {
            reservation.bind(new InetSocketAddress(LOOPBACK, 0));
            localPort = reservation.getLocalPort();
        }
        log.accept("Starting DNS tunnel");
        synchronized (this) {
            checkOpen();
            dns = new ProcessBuilder(executable.toString(), "-udp", resolver,
                "-pubkey", dnsKey, ns, LOOPBACK + ":" + localPort)
                .redirectErrorStream(true).start();
            Process process = dns;
            new Thread(() -> drain(process), "dnstt-output").start();
        }
        Socket transport = awaitListener(localPort);
        log.accept("DNS client listening locally. Starting SSH handshake.");

        JSch jsch = new JSch();
        jsch.setHostKeyRepository(pinnedKey(fingerprint));
        Session session = jsch.getSession(username, host, port);
        session.setConfig("StrictHostKeyChecking", "yes");
        session.setConfig("PreferredAuthentications", "password,keyboard-interactive");
        session.setPassword(password);
        session.setServerAliveInterval(15000);
        session.setServerAliveCountMax(3);
        session.setSocketFactory(new SocketFactory() {
            public Socket createSocket(String ignoredHost, int ignoredPort) {
                return transport;
            }
            public InputStream getInputStream(Socket s) throws IOException {
                return s.getInputStream();
            }
            public OutputStream getOutputStream(Socket s) throws IOException {
                return s.getOutputStream();
            }
        });
        synchronized (this) {
            checkOpen();
            ssh = session;
        }
        session.connect(30000);
        session.setPassword((String) null);
        checkOpen();
        log.accept("SSH authenticated through SlowDNS");
    }

    boolean isConnected() {
        Session session = ssh;
        Process process = dns;
        return !closed && session != null && session.isConnected()
            && process != null && process.isAlive();
    }

    private Socket awaitListener(int port) throws IOException, InterruptedException {
        long deadline = android.os.SystemClock.elapsedRealtime() + 5000;
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            Socket candidate = new Socket();
            synchronized (this) {
                checkOpen();
                if (!dns.isAlive()) throw new IOException("DNS client exited during startup");
                socket = candidate;
            }
            try {
                candidate.connect(new InetSocketAddress(LOOPBACK, port), 350);
                return candidate;
            } catch (IOException failure) {
                candidate.close();
                Thread.sleep(100);
            }
        }
        throw new IOException("DNS client did not open its local listener");
    }

    private void checkOpen() throws IOException {
        if (closed) throw new IOException("Connection cancelled");
    }

    private static void drain(Process process) {
        try (InputStream output = process.getInputStream()) {
            byte[] buffer = new byte[4096];
            while (output.read(buffer) != -1) {
                // Native diagnostics can contain profile values. Keep them out of the UI log.
            }
        } catch (IOException ignored) {
            // The process can close its pipe during shutdown.
        }
    }

    private static HostKeyRepository pinnedKey(String expected) {
        return new HostKeyRepository() {
            public int check(String host, byte[] key) {
                try {
                    byte[] digest = MessageDigest.getInstance("SHA-256").digest(key);
                    String actual = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest);
                    return expected.equals(actual) ? OK : CHANGED;
                } catch (java.security.NoSuchAlgorithmException impossible) {
                    throw new IllegalStateException(impossible);
                }
            }
            public void add(HostKey key, UserInfo userInfo) {}
            public void remove(String host, String type) {}
            public void remove(String host, String type, byte[] key) {}
            public String getKnownHostsRepositoryID() { return "profile fingerprint"; }
            public HostKey[] getHostKey() { return new HostKey[0]; }
            public HostKey[] getHostKey(String host, String type) { return getHostKey(); }
        };
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        if (dns != null) dns.destroyForcibly();
        if (socket != null) {
            try { socket.close(); } catch (IOException ignored) {}
        }
        if (ssh != null) ssh.disconnect();
    }
}
