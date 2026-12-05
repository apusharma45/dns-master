package com.slowdns.connect;

/** Display policy only: connection stages and timings remain untouched in the engine. */
final class LogPresentation {
    static String concise(String event) {
        int split = event.indexOf("   ");
        String prefix = split < 0 ? "" : event.substring(0, split + 3);
        String message = split < 0 ? event : event.substring(split + 3);
        if (message.equals("Connect requested") || message.equals("Starting DNS tunnel")
            || message.startsWith("Settings:") || message.startsWith("DNS resolver:")
            || message.startsWith("SSH endpoint:") || message.startsWith("DNS client process started")
            || message.startsWith("DNS listener ready") || message.startsWith("SSH stream opened")
            || message.startsWith("SSH server greeting") || message.startsWith("SSH server proposals")
            || message.startsWith("SSH key exchange:") || message.startsWith("SSH host key algorithm:")
            || message.startsWith("SSH encrypted channel ready") || message.startsWith("SSH password authentication started")
            || message.startsWith("SSH interactive authentication started") || message.startsWith("SSH authentication accepted")
            || message.startsWith("Local SOCKS5 listener ready") || message.startsWith("Requesting Android VPN")
            || message.startsWith("VPN interface created")) return null;
        if (message.startsWith("SSH authenticated through SlowDNS")) message = "SSH authentication successful";
        if (message.startsWith("Connection attempt ")) message = "Starting connection (attempt " + message.substring(19) + ")";
        return prefix + message;
    }
}
