package com.slowdns.connect;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.VpnService;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import hev.htproxy.TProxyService;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public final class SlowVpnService extends VpnService {
    static final String START = "com.slowdns.connect.START";
    static final String STOP = "com.slowdns.connect.STOP";
    private static final int NOTIFICATION_ID = 20;
    private static final int MTU = 1400;
    private static final String IPV4 = "198.18.0.1";
    private static final String IPV6 = "fd7a:115c:a1e0::1";
    private static final String VPN_DNS = SocksBridge.VPN_DNS;

    private static final List<String> events = new ArrayList<>();
    private static volatile String status = "Disconnected";
    private static volatile boolean active;
    private static volatile boolean stopping;
    private static volatile Options requested;
    private Thread worker;
    private volatile Tunnel tunnel;
    private volatile boolean stop;
    private final Object retrySignal = new Object();
    private long networkVersion;

    private void networkChanged(boolean lost) {
        synchronized (retrySignal) {
            networkVersion++;
            retrySignal.notifyAll();
        }
        if (lost && !stop) {
            log("Underlying network changed; reconnecting the tunnel");
            Tunnel current = tunnel;
            if (current != null) new Thread(current::close, "slowdns-network-change").start();
        }
    }

    static synchronized void queue(Options options) { requested = options; }
    static synchronized void dropRequest() { requested = null; }
    private static synchronized Options consumeOptions() {
        Options options = requested;
        requested = null;
        return options;
    }

    record Options(String name, String host, int port, String resolver, String ns,
                   String key, String user, String password) {}

    static ConnectionSettings loadSettings(android.content.Context context) {
        android.content.SharedPreferences preferences = context.getSharedPreferences("slowdns_settings", MODE_PRIVATE);
        ConnectionSettings defaults = ConnectionSettings.DEFAULT;
        return new ConnectionSettings(preferences.getBoolean("keep_alive", defaults.keepAlive()),
            preferences.getBoolean("wake_lock", defaults.wakeLock()),
            preferences.getInt("retry_limit", defaults.retryLimit()),
            preferences.getInt("retry_wait_seconds", defaults.retryWaitSeconds()));
    }

    static String status() { return status; }
    static boolean active() { return active; }
    static boolean stopping() { return stopping; }
    static synchronized List<String> logSnapshot() { return new ArrayList<>(events); }
    static synchronized void clearLog() { events.clear(); }
    static synchronized void log(String message) {
        if (events.size() == 200) events.remove(0);
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        events.add(time + "   " + message);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (STOP.equals(action)) {
            requestStop();
            return START_NOT_STICKY;
        }
        if (!START.equals(action) || worker != null) {
            if (worker == null) stopSelf(startId);
            return START_NOT_STICKY;
        }
        Options options = consumeOptions();
        if (options == null) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("slowdns", "VPN connection", NotificationManager.IMPORTANCE_LOW));
        try {
            startForeground(NOTIFICATION_ID, notification("Connecting"));
        } catch (RuntimeException error) {
            log("Android declined to start the foreground VPN service");
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        stop = false;
        stopping = false;
        active = true;
        state("Connecting");
        worker = new Thread(() -> runVpn(options), "slowdns-vpn");
        worker.start();
        return START_NOT_STICKY;
    }

    private void runVpn(Options options) {
        ParcelFileDescriptor device = null;
        File config = null;
        SocksBridge socks = null;
        PacketBridge packets = null;
        boolean bridgeStarted = false;
        PowerManager.WakeLock awake = null;
        ConnectivityManager connectivity = getSystemService(ConnectivityManager.class);
        ConnectivityManager.NetworkCallback networks = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) { networkChanged(false); }
            @Override public void onLost(Network network) { networkChanged(true); }
        };
        boolean watchingNetworks = false;
        try {
            ConnectionSettings settings = loadSettings(this);
            log("Settings: keep-alive " + (settings.keepAlive() ? "on" : "off")
                + ", wake lock " + (settings.wakeLock() ? "on" : "off")
                + ", retry limit " + (settings.retryLimit() == 0 ? "unlimited" : settings.retryLimit())
                + ", fixed wait " + settings.retryWaitSeconds() + " seconds");
            if (settings.wakeLock()) {
                awake = getSystemService(PowerManager.class).newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "SlowDNSConnect:Vpn");
                awake.acquire();
            }
            connectivity.registerNetworkCallback(new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), networks);
            watchingNetworks = true;
            Path executable = new File(getApplicationInfo().nativeLibraryDir,
                "libdnstt_client.so").toPath();
            if (!Files.isExecutable(executable)) throw new IOException("Bundled DNS client is missing or cannot run");

            int failures = 0;
            do {
                long attemptStarted = android.os.SystemClock.elapsedRealtime();
                log("Connection attempt " + (failures + 1));
                log("DNS resolver: " + options.resolver() + "; NS: " + options.ns());
                log("SSH endpoint: " + options.host() + ":" + options.port());
                long observedNetwork;
                synchronized (retrySignal) { observedNetwork = networkVersion; }
                Tunnel attempt = new Tunnel();
                tunnel = attempt;
                try {
                    checkRunning();
                    attempt.connect(executable, options.host(), options.port(), options.resolver(),
                        options.ns(), options.key(), options.user(), options.password(), settings, SlowVpnService::log);
                    checkRunning();
                    if (device == null) {
                        socks = new SocksBridge(() -> {
                            Tunnel current = tunnel;
                            return current == null ? null : current.session();
                        });
                        log("Local SOCKS5 listener ready; preparing DNS mapping");
                        config = writeConfig(socks);
                        log("Requesting Android VPN interface (IPv4 and IPv6)");
                        device = new Builder().setSession("SlowDNS Connect - " + options.name())
                            .setMtu(MTU).addAddress(IPV4, 24).addAddress(IPV6, 64)
                            .addRoute("0.0.0.0", 0).addRoute("::", 0)
                            .addDnsServer(VPN_DNS).addDisallowedApplication(getPackageName())
                            .establish();
                        if (device == null) throw new IOException("VPN permission is unavailable");
                        checkRunning();
                        log("VPN interface created; starting packet forwarding engine");
                        packets = new PacketBridge(device, SlowVpnService::log);
                        bridgeStarted = TProxyService.TProxyStartService(config.getAbsolutePath(), packets.fd());
                        if (!bridgeStarted) throw new IOException("Packet forwarding engine could not start");
                    }
                    checkRunning();
                    state("Connected");
                    log("VPN connected (" + (android.os.SystemClock.elapsedRealtime() - attemptStarted) + " ms)");
                    long started = android.os.SystemClock.elapsedRealtime();
                    long lastSummary = started;
                    while (!stop && attempt.isConnected() && packets.isRunning() && TProxyService.TProxyIsRunning()) {
                        TimeUnit.SECONDS.sleep(1);
                        long now = android.os.SystemClock.elapsedRealtime();
                        if (now - lastSummary >= 30000) {
                            log(socks.trafficSummary());
                            lastSummary = now;
                        }
                    }
                    checkRunning();
                    if (!packets.isRunning() || !TProxyService.TProxyIsRunning()) throw new IOException("Packet forwarding stopped");
                    if (android.os.SystemClock.elapsedRealtime() - started >= 30000) failures = 0;
                    log("SSH session ended");
                } catch (Exception failure) {
                    if (stop) break;
                    log(error(failure));
                    if (device == null && socks != null) break;
                    if (device != null && (!bridgeStarted || !TProxyService.TProxyIsRunning())) break;
                    if (tunnelFailureIsPermanent(failure)) break;
                } finally {
                    attempt.close();
                    tunnel = null;
                }
                if (stop) break;
                failures++;
                if (!settings.shouldRetry(failures)) {
                    log("Retry limit reached (" + settings.retryLimit() + "); tap Connect to try again");
                    break;
                }
                state("Reconnecting");
                log("Retry " + failures + (settings.retryLimit() == 0 ? "" : "/" + settings.retryLimit())
                    + " in " + settings.retryWaitSeconds() + " seconds");
                synchronized (retrySignal) {
                    long deadline = android.os.SystemClock.elapsedRealtime() + settings.retryWaitMillis();
                    while (!stop && networkVersion == observedNetwork) {
                        long remaining = deadline - android.os.SystemClock.elapsedRealtime();
                        if (remaining <= 0) break;
                        retrySignal.wait(remaining);
                    }
                }
            } while (!stop);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (Exception | LinkageError failure) {
            if (!stop) log(error(failure));
        } finally {
            if (watchingNetworks) connectivity.unregisterNetworkCallback(networks);
            if (bridgeStarted) TProxyService.TProxyStopService();
            if (packets != null) packets.close();
            if (socks != null) socks.close();
            if (device != null) {
                try { device.close(); } catch (IOException ignored) {}
            }
            if (config != null) config.delete();
            if (awake != null && awake.isHeld()) awake.release();
            log("VPN disconnected");
            new android.os.Handler(getMainLooper()).post(() -> {
                status = "Disconnected";
                stopping = false;
                active = false;
                worker = null;
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            });
        }
    }

    private File writeConfig(SocksBridge socks) throws IOException {
        File file = new File(getCacheDir(), "slowdns-active.yml");
        Files.write(file.toPath(), (
            "tunnel:\n  mtu: " + MTU + "\n  ipv4: " + IPV4 + "\n  ipv6: '" + IPV6 + "'\n"
            + "socks5:\n  address: 127.0.0.1\n  port: " + socks.port()
            + "\n  udp: 'udp'\n  username: '" + socks.username + "'\n  password: '" + socks.password
            + "'\nmapdns:\n  address: " + VPN_DNS
            + "\n  port: 53\n  network: 100.64.0.0\n  netmask: 255.192.0.0\n  cache-size: 4096\n"
            + "misc:\n  max-session-count: 128\n  connect-timeout: 60000\n"
            + "  tcp-read-write-timeout: 600000\n  udp-read-write-timeout: 15000\n")
            .getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private void checkRunning() throws InterruptedException {
        if (stop) throw new InterruptedException("VPN stopped");
    }

    private static boolean tunnelFailureIsPermanent(Exception failure) {
        String detail = failure.getMessage();
        if (detail == null) return false;
        String normalized = detail.toLowerCase(Locale.ROOT);
        return normalized.contains("hostkey") || normalized.contains("auth fail")
            || normalized.contains("auth cancel") || normalized.contains("algorithm negotiation")
            || normalized.contains("permission") || normalized.contains("packet forwarding")
            || normalized.contains("bundled dns client") || normalized.contains("cannot run program")
            || normalized.contains("dns client exited during startup");
    }

    private static String error(Throwable failure) {
        String detail = failure.getMessage();
        if (detail != null) {
            String normalized = detail.toLowerCase(Locale.ROOT);
            if (normalized.contains("hostkey")) return "SSH host key negotiation failed";
            if (normalized.contains("auth fail") || normalized.contains("auth cancel")) return "SSH authentication failed";
            if (normalized.contains("algorithm negotiation")) return "SSH algorithm negotiation failed";
            if (normalized.contains("timeout") || normalized.contains("timed out")) return "DNS/SSH connection setup timed out";
            if (normalized.contains("connection cancelled")) return "Connection attempt cancelled; preparing another attempt";
            if (normalized.contains("connection refused")) return "Local tunnel transport refused the connection";
            if (detail.startsWith("DNS client") || detail.startsWith("VPN permission")
                || detail.startsWith("Bundled DNS") || detail.startsWith("Packet forwarding")) return detail;
        }
        return "VPN attempt failed (" + failure.getClass().getSimpleName() + ")";
    }

    private void state(String label) {
        status = label;
        getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification(label));
    }

    private Notification notification(String label) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent disconnect = PendingIntent.getService(this, 1,
            new Intent(this, SlowVpnService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "slowdns").setContentTitle("SlowDNS Connect")
            .setContentText(label).setSmallIcon(android.R.drawable.ic_lock_lock)
            .setCategory(Notification.CATEGORY_SERVICE).setOnlyAlertOnce(true)
            .setOngoing(true).setContentIntent(open).addAction(
                new Notification.Action.Builder(null, "Disconnect", disconnect).build()).build();
    }

    private void requestStop() {
        stop = true;
        if (worker == null) {
            dropRequest();
            stopSelf();
            return;
        }
        if (!active) return;
        stopping = true;
        state("Disconnecting");
        Tunnel current = tunnel;
        if (current != null) new Thread(current::close, "slowdns-close").start();
        worker.interrupt();
    }

    @Override public void onRevoke() { requestStop(); }
    @Override public void onDestroy() {
        if (active) requestStop();
        super.onDestroy();
    }
}
