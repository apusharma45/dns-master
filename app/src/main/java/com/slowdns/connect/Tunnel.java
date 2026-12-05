package com.slowdns.connect;

import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SocketFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;

final class Tunnel implements AutoCloseable {
    private static final String LOOPBACK = "127.0.0.1";
    private volatile Process dns;
    private volatile Session ssh;
    private volatile Socket socket;
    private volatile boolean closed;
    Session session() { return ssh; }

    void connect(Path executable, String host, int port, String resolver, String ns,
                 String dnsKey, String username, String password, ConnectionSettings settings,
                 java.util.function.Consumer<String> log) throws Exception {
        long started = System.nanoTime();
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
        log.accept("DNS client process started; waiting for its local listener");
        Socket transport = awaitListener(localPort);
        transport.setKeepAlive(settings.keepAlive());
        log.accept("DNS listener ready (" + (System.nanoTime() - started) / 1_000_000 + " ms). Starting SSH handshake.");

        JSch jsch = new JSch();
        Session session = jsch.getSession(username, host, port);
        HandshakeLog handshake = new HandshakeLog(log);
        session.setLogger(handshake);
        // SSH runs through dnstt, which authenticates its server using the profile's public key.
        // Accept the SSH host key without requiring a separate fingerprint in the profile.
        session.setConfig("StrictHostKeyChecking", "no");
        session.setConfig("PreferredAuthentications", "password,keyboard-interactive");
        session.setConfig("max_input_buffer_size", "131072");
        session.setPassword(password);
        // Allow slow DNS transports time to recover before declaring a dead SSH session.
        session.setServerAliveInterval(settings.keepAlive() ? 30000 : 0);
        session.setServerAliveCountMax(4);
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
        try {
            session.connect(60000);
        } finally {
            handshake.finish();
        }
        session.setPassword((String) null);
        checkOpen();
        log.accept("SSH authenticated through SlowDNS (" + (System.nanoTime() - started) / 1_000_000 + " ms total)");
        // Informational display only: this does not add host-key checking or change the handshake.
        try {
            byte[] hostKey = java.util.Base64.getDecoder().decode(session.getHostKey().getKey());
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(hostKey);
            log.accept("SSH fingerprint: SHA256:" + java.util.Base64.getEncoder().withoutPadding().encodeToString(digest));
        } catch (Exception ignored) {
            log.accept("SSH host key accepted automatically");
        }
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
                candidate.setTcpNoDelay(true);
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
