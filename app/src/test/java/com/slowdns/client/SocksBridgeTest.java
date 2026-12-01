package com.slowdns.client;

import org.junit.Test;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.Socket;
import java.net.ServerSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.*;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.forward.AcceptAllForwardingFilter;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import static org.junit.Assert.*;

public class SocksBridgeTest {
    private static void authenticate(Socket socket, SocksBridge bridge) throws Exception {
        socket.setSoTimeout(10000);
        DataOutputStream out = new DataOutputStream(socket.getOutputStream());
        DataInputStream in = new DataInputStream(socket.getInputStream());
        out.write(new byte[] {5, 1, 2});
        assertEquals(5, in.readUnsignedByte());
        assertEquals(2, in.readUnsignedByte());
        credentials(out, bridge.username, bridge.password);
        assertEquals(1, in.readUnsignedByte());
        assertEquals(0, in.readUnsignedByte());
    }

    private static void credentials(DataOutputStream out, String user, String password) throws Exception {
        out.writeByte(1);
        out.writeByte(user.length());
        out.write(user.getBytes(StandardCharsets.US_ASCII));
        out.writeByte(password.length());
        out.write(password.getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    @Test public void unauthenticatedClientsAreRejected() throws Exception {
        try (SocksBridge bridge = new SocksBridge(() -> null);
             Socket socket = new Socket("127.0.0.1", bridge.port())) {
            socket.setSoTimeout(3000);
            socket.getOutputStream().write(new byte[] {5, 1, 0});
            assertEquals(5, socket.getInputStream().read());
            assertEquals(255, socket.getInputStream().read());
        }
    }

    @Test public void wrongPasswordIsRejected() throws Exception {
        try (SocksBridge bridge = new SocksBridge(() -> null);
             Socket socket = new Socket("127.0.0.1", bridge.port())) {
            socket.setSoTimeout(3000);
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            DataInputStream in = new DataInputStream(socket.getInputStream());
            out.write(new byte[] {5, 1, 2});
            assertEquals(5, in.readUnsignedByte());
            assertEquals(2, in.readUnsignedByte());
            credentials(out, bridge.username, "incorrect");
            assertEquals(1, in.readUnsignedByte());
            assertEquals(1, in.readUnsignedByte());
        }
    }

    @Test public void authenticatedClientsReceiveProtocolErrors() throws Exception {
        try (SocksBridge bridge = new SocksBridge(() -> null);
             Socket socket = new Socket("127.0.0.1", bridge.port())) {
            socket.setSoTimeout(3000);
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            DataInputStream in = new DataInputStream(socket.getInputStream());
            out.write(new byte[] {5, 1, 2});
            assertEquals(5, in.readUnsignedByte());
            assertEquals(2, in.readUnsignedByte());
            credentials(out, bridge.username, bridge.password);
            assertEquals(1, in.readUnsignedByte());
            assertEquals(0, in.readUnsignedByte());
            // BIND is unsupported; it must fail rather than hang or open a direct socket.
            out.write(new byte[] {5, 2, 0, 1, 8, 8, 8, 8, 0, 80});
            out.flush();
            assertEquals(5, in.readUnsignedByte());
            assertEquals(7, in.readUnsignedByte());
        }
    }

    @Test(timeout = 30000) public void parallelLargeTransfersAndHalfCloseWorkThroughRealSsh() throws Exception {
        SshServer server = SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");
        server.setPort(0);
        SimpleGeneratorHostKeyProvider keys = new SimpleGeneratorHostKeyProvider();
        keys.setAlgorithm("RSA");
        keys.setKeySize(2048);
        server.setKeyPairProvider(keys);
        server.setPasswordAuthenticator((user, password, session) ->
            user.equals("test-user") && password.equals("test-password"));
        server.setForwardingFilter(AcceptAllForwardingFilter.INSTANCE);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        Session ssh = null;
        try (ServerSocket origin = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))) {
            origin.setSoTimeout(10000);
            server.start();
            ssh = new JSch().getSession("test-user", "127.0.0.1", server.getPort());
            ssh.setPassword("test-password");
            ssh.setConfig("StrictHostKeyChecking", "no");
            ssh.setConfig("max_input_buffer_size", "131072");
            ssh.connect(10000);
            Session connected = ssh;
            try (SocksBridge bridge = new SocksBridge(() -> connected)) {
                List<Future<?>> tasks = new ArrayList<>();
                for (int i = 0; i < 3; i++) {
                    tasks.add(pool.submit(() -> {
                        try (Socket socket = origin.accept()) {
                            socket.setSoTimeout(10000);
                            byte[] bytes = socket.getInputStream().readAllBytes();
                            socket.getOutputStream().write(bytes);
                        }
                        return null;
                    }));
                    byte[] payload = new byte[256 * 1024 + i];
                    new Random(i).nextBytes(payload);
                    boolean domain = i % 2 == 0;
                    tasks.add(pool.submit(() -> {
                        try (Socket socket = new Socket("127.0.0.1", bridge.port())) {
                            authenticate(socket, bridge);
                            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                            if (domain) {
                                out.write(new byte[] {5, 1, 0, 3, 9});
                                out.write("localhost".getBytes(StandardCharsets.US_ASCII));
                            } else out.write(new byte[] {5, 1, 0, 1, 127, 0, 0, 1});
                            out.writeShort(origin.getLocalPort());
                            out.flush();
                            DataInputStream in = new DataInputStream(socket.getInputStream());
                            assertEquals(5, in.readUnsignedByte());
                            assertEquals(0, in.readUnsignedByte());
                            in.readFully(new byte[8]);
                            out.write(payload);
                            out.flush();
                            socket.shutdownOutput();
                            assertArrayEquals(payload, in.readAllBytes());
                        }
                        return null;
                    }));
                }
                for (Future<?> task : tasks) task.get(20, TimeUnit.SECONDS);
                assertTrue(bridge.trafficSummary().contains("TCP failures 0"));
            }
        } finally {
            if (ssh != null) ssh.disconnect();
            server.stop(true);
            pool.shutdownNow();
        }
    }
}
