package com.slowdns.connect;

import com.jcraft.jsch.Logger;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/** Only known handshake events reach the UI; arbitrary SSH diagnostics may contain credentials. */
final class HandshakeLog implements Logger {
    private final Consumer<String> output;
    private final Set<String> emitted = new HashSet<>();
    private final long started = System.nanoTime();
    private volatile boolean finished;

    HandshakeLog(Consumer<String> output) { this.output = output; }
    void finish() { finished = true; }
    public boolean isEnabled(int level) { return !finished && level == INFO; }

    public synchronized void log(int level, String message) {
        if (!isEnabled(level) || message == null) return;
        String stage = null;
        if (message.equals("Connection established")) stage = "SSH stream opened; waiting for server greeting";
        else if (message.startsWith("Remote version string: ")) stage = "SSH server greeting received";
        else if (message.equals("SSH_MSG_KEXINIT received")) stage = "SSH server proposals received";
        else if (message.startsWith("kex: algorithm: ")) stage = algorithm("SSH key exchange: ", message.substring(16));
        else if (message.startsWith("kex: host key algorithm: ")) stage = algorithm("SSH host key algorithm: ", message.substring(25));
        else if (message.equals("SSH_MSG_NEWKEYS received")) stage = "SSH encrypted channel ready; authenticating";
        else if (message.equals("Next authentication method: password")) stage = "SSH password authentication started";
        else if (message.equals("Next authentication method: keyboard-interactive")) stage = "SSH interactive authentication started";
        else if (message.startsWith("Authentication succeeded (")) stage = "SSH authentication accepted";
        if (stage != null && emitted.add(stage)) {
            output.accept(stage + " (" + (System.nanoTime() - started) / 1_000_000 + " ms)");
        }
    }

    private static String algorithm(String prefix, String name) {
        return name.matches("[A-Za-z0-9@._+/-]{1,100}") ? prefix + name : null;
    }
}
