package com.slowdns.connect;

import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

import java.io.FileDescriptor;
import java.io.IOException;
import java.util.function.Consumer;

/** Keeps IP packet boundaries intact between the VPN and HEV, with local UDP rejection. */
final class PacketBridge implements AutoCloseable {
    private final ParcelFileDescriptor tun;
    private final FileDescriptor app = new FileDescriptor();
    private final FileDescriptor engine = new FileDescriptor();
    private final Object tunWriter = new Object();
    private final Consumer<String> log;
    private final Thread uplink;
    private final Thread downlink;
    private ParcelFileDescriptor nativeFd;
    private volatile boolean closed;
    private volatile boolean failed;
    private final ThreadLocal<StructPollfd[]> pollers = ThreadLocal.withInitial(
        () -> new StructPollfd[] {new StructPollfd()});

    PacketBridge(ParcelFileDescriptor device, Consumer<String> log) throws Exception {
        this.log = log;
        tun = ParcelFileDescriptor.dup(device.getFileDescriptor());
        try {
            Os.socketpair(OsConstants.AF_UNIX, OsConstants.SOCK_DGRAM, 0, app, engine);
            nonblocking(app);
            nonblocking(engine);
            nativeFd = ParcelFileDescriptor.dup(engine);
            Os.close(engine);
        } catch (Exception failure) {
            tun.close();
            closeFd(app);
            closeFd(engine);
            if (nativeFd != null) nativeFd.close();
            throw failure;
        }
        uplink = new Thread(this::upload, "vpn-packets-up");
        downlink = new Thread(this::download, "vpn-packets-down");
        uplink.start();
        downlink.start();
    }

    int fd() { return nativeFd.getFd(); }
    boolean isRunning() { return !closed && !failed; }

    private static void nonblocking(FileDescriptor fd) throws ErrnoException {
        Os.fcntlInt(fd, OsConstants.F_SETFL,
            Os.fcntlInt(fd, OsConstants.F_GETFL, 0) | OsConstants.O_NONBLOCK);
    }

    private void upload() {
        byte[] packet = new byte[65535];
        long window = 0;
        int replies = 0;
        boolean reported = false;
        try {
            while (isRunning()) {
                int count = read(tun.getFileDescriptor(), packet);
                if (count <= 0) continue;
                byte[] rejection = PacketPolicy.rejection(packet, count);
                if (rejection == null) {
                    write(app, packet, count);
                } else if (rejection.length > 0) {
                    long now = SystemClock.elapsedRealtime();
                    if (now - window >= 1000) { window = now; replies = 0; }
                    if (replies++ < 64) writeTun(rejection, rejection.length);
                    if (!reported) {
                        reported = true;
                        log.accept("Unsupported UDP rejected locally so apps can retry over TCP");
                    }
                }
            }
        } catch (Exception failure) {
            fail();
        }
    }

    private void download() {
        byte[] packet = new byte[65535];
        try {
            while (isRunning()) {
                int count = read(app, packet);
                if (count > 0) writeTun(packet, count);
            }
        } catch (Exception failure) {
            fail();
        }
    }

    private int read(FileDescriptor fd, byte[] packet) throws Exception {
        try {
            int count = Os.read(fd, packet, 0, packet.length);
            if (count == 0) throw new IOException("Packet interface closed");
            return count;
        } catch (ErrnoException failure) {
            if (failure.errno == OsConstants.EAGAIN) {
                ready(fd, OsConstants.POLLIN);
                return 0;
            }
            if (failure.errno == OsConstants.EINTR) return 0;
            throw failure;
        }
    }

    private void writeTun(byte[] packet, int size) throws Exception {
        synchronized (tunWriter) { write(tun.getFileDescriptor(), packet, size); }
    }

    private void write(FileDescriptor fd, byte[] packet, int size) throws Exception {
        while (isRunning()) {
            try {
                if (Os.write(fd, packet, 0, size) != size) throw new IOException("Short packet write");
                return;
            } catch (ErrnoException failure) {
                if (failure.errno != OsConstants.EAGAIN && failure.errno != OsConstants.EINTR) throw failure;
                ready(fd, OsConstants.POLLOUT);
            }
        }
    }

    private boolean ready(FileDescriptor fd, int events) throws Exception {
        StructPollfd[] descriptors = pollers.get();
        StructPollfd poll = descriptors[0];
        poll.fd = fd;
        poll.events = (short) events;
        poll.revents = 0;
        try {
            return Os.poll(descriptors, 500) > 0;
        } catch (ErrnoException failure) {
            if (failure.errno == OsConstants.EINTR) return false;
            throw failure;
        }
    }

    private synchronized void fail() {
        if (!closed && !failed) {
            failed = true;
            log.accept("VPN packet interface stopped");
        }
    }

    @Override public void close() {
        closed = true;
        boolean interrupted = Thread.interrupted();
        // Nonblocking I/O and bounded polls let both threads exit before releasing descriptors.
        for (Thread thread : new Thread[] {uplink, downlink}) {
            long deadline = SystemClock.elapsedRealtime() + 1500;
            while (thread.isAlive() && SystemClock.elapsedRealtime() < deadline) {
                try { thread.join(Math.max(1, deadline - SystemClock.elapsedRealtime())); }
                catch (InterruptedException ignored) { interrupted = true; }
            }
        }
        try { tun.close(); } catch (IOException ignored) {}
        closeFd(app);
        try { nativeFd.close(); } catch (IOException ignored) {}
        if (interrupted) Thread.currentThread().interrupt();
    }

    private static void closeFd(FileDescriptor fd) {
        try { if (fd.valid()) Os.close(fd); } catch (ErrnoException ignored) {}
    }
}
