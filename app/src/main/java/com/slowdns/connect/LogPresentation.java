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
            || message.startsWith("SSH stream opened") || message.startsWith("SSH server proposals")
            || message.startsWith("SSH key exchange:") || message.startsWith("SSH host key algorithm:")
            || message.startsWith("SSH authentication accepted")
            || message.startsWith("Local SOCKS5 listener ready") || message.startsWith("Requesting Android VPN")
            || message.startsWith("VPN interface created") || message.startsWith("Traffic:")
            || message.startsWith("Unsupported UDP rejected locally")) return null;
        if (message.startsWith("DNS listener ready")) message = "DNS client ready; contacting SSH server";
        if (message.startsWith("SSH server greeting")) message = "SSH server responded";
        if (message.startsWith("SSH encrypted channel ready")) message = "Secure SSH channel established";
        if (message.startsWith("SSH password authentication started")) message = "Authenticating SSH account (password)";
        if (message.startsWith("SSH interactive authentication started")) message = "Authenticating SSH account (interactive)";
        if (message.startsWith("SSH authenticated through SlowDNS")) message = "SSH authentication successful";
        if (message.startsWith("Connection attempt ")) message = "Starting connection (attempt " + message.substring(19) + ")";
        return prefix + message;
    }
}
