package com.slowdns.connect;

import com.jcraft.jsch.ChannelDirectTCPIP;
import com.jcraft.jsch.Session;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

final class SocksBridge implements AutoCloseable {
    static final String DNS = "1.1.1.1";
    static final String VPN_DNS = "198.18.0.2";
    private static final byte[] LOOPBACK = {127, 0, 0, 1};
    private final Supplier<Session> session;
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private final ExecutorService dnsWorkers = new ThreadPoolExecutor(4, 4, 0, TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<>(32), new ThreadPoolExecutor.DiscardPolicy());
    private final Semaphore slots = new Semaphore(128);
    private final Semaphore downloadBudget = new Semaphore(16 * 1024 * 1024);
    private final Set<Socket> clients = ConcurrentHashMap.newKeySet();
    private final Set<DatagramSocket> datagrams = ConcurrentHashMap.newKeySet();
    private final ServerSocket server;
    private volatile boolean closed;
    private final AtomicLong uploaded = new AtomicLong();
    private final AtomicLong downloaded = new AtomicLong();
    private final AtomicLong failedTcp = new AtomicLong();
    private final AtomicLong failedDns = new AtomicLong();
    private final AtomicLong stalledFlows = new AtomicLong();
    private final AtomicLong rejectedTcp = new AtomicLong();
    private final AtomicLong timedOutTcp = new AtomicLong();
    final String username = UUID.randomUUID().toString();
    final String password = UUID.randomUUID().toString();

    SocksBridge(Supplier<Session> session) throws IOException {
        this.session = session;
        server = new ServerSocket(0, 32, InetAddress.getByAddress(LOOPBACK));
        workers.execute(this::accept);
    }

    int port() { return server.getLocalPort(); }

    String trafficSummary() {
        return "Traffic: up " + uploaded.get() / 1024 + " KiB, down " + downloaded.get() / 1024
            + " KiB; flows " + clients.size() + "; TCP failures " + failedTcp.get()
            + " (server rejected " + rejectedTcp.get() + ", timeout " + timedOutTcp.get() + ")"
            + "; DNS failures " + failedDns.get() + "; stalled flows reset " + stalledFlows.get();
    }

    private void accept() {
        while (!closed) {
            try {
                Socket socket = server.accept();
                socket.setTcpNoDelay(true);
                synchronized (this) {
                    if (closed || !slots.tryAcquire()) {
                        socket.close();
                        continue;
                    }
                    clients.add(socket);
                    workers.execute(() -> serve(socket));
                }
            } catch (IOException stop) {
                return;
            }
        }
    }

    private void serve(Socket socket) {
        try (Socket peer = socket) {
            peer.setSoTimeout(15000);
            DataInputStream input = new DataInputStream(peer.getInputStream());
            DataOutputStream output = new DataOutputStream(peer.getOutputStream());
            if (!authenticate(input, output)) return;
            if (input.readUnsignedByte() != 5) return;
            int command = input.readUnsignedByte();
            if (input.readUnsignedByte() != 0) return;
            String host = readHost(input);
            int port = input.readUnsignedShort();
            if (command == 1) forwardTcp(peer, input, output, host, port);
            else if (command == 3) dnsAssociation(peer, input, output);
            else reply(output, 7, 0);
        } catch (Exception ignored) {
            // Closing or losing an individual flow does not stop the VPN.
        } finally {
            clients.remove(socket);
            slots.release();
        }
    }

    private boolean authenticate(DataInputStream in, DataOutputStream out) throws IOException {
        if (in.readUnsignedByte() != 5) return false;
        boolean supported = false;
        int methods = in.readUnsignedByte();
        for (int i = 0; i < methods; i++) supported |= in.readUnsignedByte() == 2;
        out.write(new byte[] {5, (byte) (supported ? 2 : 255)});
        out.flush();
        if (!supported || in.readUnsignedByte() != 1) return false;
        byte[] user = readBytes(in, in.readUnsignedByte());
        byte[] secret = readBytes(in, in.readUnsignedByte());
        boolean match = MessageDigest.isEqual(user, ascii(username))
            & MessageDigest.isEqual(secret, ascii(password));
        out.write(new byte[] {1, (byte) (match ? 0 : 1)});
        out.flush();
        return match;
    }

    private ChannelDirectTCPIP open(String host, int port)
            throws Exception {
        Session current = session.get();
        if (current == null || !current.isConnected()) throw new IOException("SSH unavailable");
        ChannelDirectTCPIP channel = (ChannelDirectTCPIP) current.openChannel("direct-tcpip");
        channel.setHost(host.equals(VPN_DNS) && port == 53 ? DNS : host);
        channel.setPort(port);
        return channel;
    }

    private void forwardTcp(Socket socket, DataInputStream input, DataOutputStream output,
                            String host, int port) throws Exception {
        ChannelDirectTCPIP channel = null;
        try (DownloadBuffer remoteIn = new DownloadBuffer(512 * 1024, downloadBudget, () -> {
            stalledFlows.incrementAndGet();
            try { socket.setSoLinger(true, 0); socket.close(); } catch (IOException ignored) {}
        })) {
            channel = open(host, port);
            channel.setOutputStream(remoteIn.sink());
            OutputStream remoteOut = channel.getOutputStream();
            try {
                channel.connect(60000);
            } catch (Exception failure) {
                failedTcp.incrementAndGet();
                if (channel.getExitStatus() > 0) rejectedTcp.incrementAndGet();
                else if (failure.getMessage() != null
                    && failure.getMessage().toLowerCase(java.util.Locale.ROOT).contains("timeout")) {
                    timedOutTcp.incrementAndGet();
                }
                reply(output, 5, 0);
                return;
            }
            reply(output, 0, 0);
            socket.setSoTimeout(0);
            Future<?> uplink = workers.submit(() -> {
                try (OutputStream dest = remoteOut) {
                    copy(input, dest, uploaded);
                } catch (IOException ignored) {
                    // Closing the channel or local peer ends this direction.
                }
            });
            try {
                copy(remoteIn, output, downloaded);
                socket.shutdownOutput();
                uplink.get(30, TimeUnit.SECONDS);
            } finally {
                uplink.cancel(true);
            }
        } finally {
            if (channel != null) channel.disconnect();
        }
    }

    private void dnsAssociation(Socket peer, DataInputStream input, DataOutputStream output)
            throws Exception {
        try (DatagramSocket relay = new DatagramSocket(
                new InetSocketAddress(InetAddress.getByAddress(LOOPBACK), 0))) {
            synchronized (this) {
                if (closed) return;
                datagrams.add(relay);
            }
            try {
                reply(output, 0, relay.getLocalPort());
                peer.setSoTimeout(0);
                Future<?> flow = workers.submit(() -> relayDns(relay));
                try {
                    while (input.read() != -1) {}
                } finally {
                    flow.cancel(true);
                }
            } finally {
                datagrams.remove(relay);
            }
        }
    }

    private void relayDns(DatagramSocket relay) {
        byte[] buffer = new byte[4096];
        SocketAddress source = null;
        while (!relay.isClosed()) {
            DatagramPacket request = new DatagramPacket(buffer, buffer.length);
            try {
                relay.receive(request);
                if (source != null && !source.equals(request.getSocketAddress())) continue;
                int length = request.getLength();
                // RFC 1928 UDP header for an unfragmented IPv4 packet to the VPN resolver.
                if (length < 22 || !Arrays.equals(Arrays.copyOf(buffer, 10),
                    new byte[] {0, 0, 0, 1, 1, 1, 1, 1, 0, 53})) continue;
                source = request.getSocketAddress();
                byte[] query = Arrays.copyOfRange(buffer, 10, length);
                byte[] header = Arrays.copyOf(buffer, 10);
                SocketAddress recipient = source;
                dnsWorkers.execute(() -> {
                    try {
                        byte[] answer = tcpDns(query);
                        ByteArrayOutputStream packet = new ByteArrayOutputStream();
                        packet.write(header);
                        packet.write(answer);
                        byte[] bytes = packet.toByteArray();
                        relay.send(new DatagramPacket(bytes, bytes.length, recipient));
                    } catch (Exception failure) {
                        if (!relay.isClosed()) failedDns.incrementAndGet();
                    }
                });
            } catch (Exception ignored) {
                // UDP clients retry when a query fails.
            }
        }
    }

    private byte[] tcpDns(byte[] query) throws Exception {
        ChannelDirectTCPIP channel = open(DNS, 53);
        try {
            DataInputStream input = new DataInputStream(channel.getInputStream());
            DataOutputStream output = new DataOutputStream(channel.getOutputStream());
            channel.connect(30000);
            Future<byte[]> answer = workers.submit(() ->
                readBytes(input, input.readUnsignedShort()));
            try {
                output.writeShort(query.length);
                output.write(query);
                output.flush();
                return answer.get(30, TimeUnit.SECONDS);
            } finally {
                answer.cancel(true);
            }
        } finally {
            channel.disconnect();
        }
    }

    private static byte[] ascii(String value) {
        return value.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    }

    private static byte[] readBytes(DataInputStream in, int length) throws IOException {
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        return bytes;
    }

    private static String readHost(DataInputStream in) throws IOException {
        switch (in.readUnsignedByte()) {
            case 1: return InetAddress.getByAddress(readBytes(in, 4)).getHostAddress();
            case 3: return new String(readBytes(in, in.readUnsignedByte()),
                java.nio.charset.StandardCharsets.US_ASCII);
            case 4: return InetAddress.getByAddress(readBytes(in, 16)).getHostAddress();
            default: throw new IOException("Unsupported address");
        }
    }

    private static void reply(DataOutputStream out, int status, int port) throws IOException {
        out.write(new byte[] {5, (byte) status, 0, 1});
        out.write(LOOPBACK);
        out.writeShort(port);
        out.flush();
    }

    private static void copy(InputStream in, OutputStream out, AtomicLong total) throws IOException {
        byte[] buffer = new byte[32768];
        int count;
        while ((count = in.read(buffer)) != -1) {
            out.write(buffer, 0, count);
            out.flush();
            total.addAndGet(count);
        }
    }

    @Override public synchronized void close() {
        closed = true;
        try { server.close(); } catch (IOException ignored) {}
        for (DatagramSocket socket : datagrams) socket.close();
        for (Socket socket : clients) {
            try { socket.close(); } catch (IOException ignored) {}
        }
        workers.shutdownNow();
        dnsWorkers.shutdownNow();
    }
}
