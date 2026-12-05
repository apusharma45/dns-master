package com.slowdns.connect;

/** Rejects UDP that the SSH transport cannot carry, so clients can try TCP promptly. */
final class PacketPolicy {
    private static final byte[] DROP = new byte[0];

    // null means forward unchanged; an empty result means drop without an ICMP reply.
    static byte[] rejection(byte[] packet, int size) {
        if (size < 1 || size > packet.length) return DROP;
        int version = (packet[0] & 255) >>> 4;
        if (version == 4) return ipv4(packet, size);
        if (version == 6) return ipv6(packet, size);
        return DROP;
    }

    private static byte[] ipv4(byte[] p, int size) {
        if (size < 20) return DROP;
        int header = (p[0] & 15) * 4;
        int length = word(p, 2);
        if (header < 20 || length < header || length > size) return DROP;
        if ((p[9] & 255) != 17) return null;
        // Never send errors for noninitial fragments or broadcast/multicast traffic.
        if ((word(p, 6) & 0x1fff) != 0 || (p[16] & 255) >= 224
            || (p[12] & 255) >= 224 || p[12] == 0) return DROP;
        if (length < header + 8) return DROP;
        int port = word(p, header + 2);
        boolean vpnDns = (p[16] == (byte) 198 && p[17] == 18 && p[18] == 0 && p[19] == 2)
            || (p[16] == 1 && p[17] == 1 && p[18] == 1 && p[19] == 1);
        if (port == 53 && vpnDns && (word(p, 6) & 0x2000) == 0) return null;

        int quote = Math.min(length, 548);
        byte[] reply = new byte[28 + quote];
        reply[0] = 0x45;
        putWord(reply, 2, reply.length);
        reply[8] = 64;
        reply[9] = 1; // ICMP
        System.arraycopy(p, 16, reply, 12, 4);
        System.arraycopy(p, 12, reply, 16, 4);
        reply[20] = 3; // Destination unreachable
        reply[21] = 3; // Port unreachable
        System.arraycopy(p, 0, reply, 28, quote);
        putWord(reply, 22, checksum(reply, 20, reply.length - 20, 0));
        putWord(reply, 10, checksum(reply, 0, 20, 0));
        return reply;
    }

    private static byte[] ipv6(byte[] p, int size) {
        if (size < 40) return DROP;
        int length = 40 + word(p, 4);
        if (length > size) return DROP;
        int protocol = p[6] & 255;
        int offset = 40;
        boolean noninitial = false;
        // Walk extension headers rather than mistaking them for UDP ports.
        while (protocol == 0 || protocol == 43 || protocol == 60 || protocol == 44 || protocol == 51) {
            if (offset + 8 > length) return DROP;
            int next = p[offset] & 255;
            int count;
            if (protocol == 44) {
                noninitial = (word(p, offset + 2) & 0xfff8) != 0;
                count = 8;
            } else {
                count = ((p[offset + 1] & 255) + (protocol == 51 ? 2 : 1))
                    * (protocol == 51 ? 4 : 8);
            }
            offset += count;
            if (offset > length) return DROP;
            protocol = next;
            if (noninitial) return protocol == 6 ? null : DROP;
        }
        if (protocol != 17) return null;
        if (offset + 8 > length || (p[24] & 255) == 255 || (p[8] & 255) == 255) return DROP;
        boolean unspecified = true;
        for (int i = 8; i < 24; i++) unspecified &= p[i] == 0;
        if (unspecified) return DROP;

        int quote = Math.min(length, 1232);
        byte[] reply = new byte[48 + quote];
        reply[0] = 0x60;
        putWord(reply, 4, reply.length - 40);
        reply[6] = 58; // ICMPv6
        reply[7] = 64;
        System.arraycopy(p, 24, reply, 8, 16);
        System.arraycopy(p, 8, reply, 24, 16);
        reply[40] = 1; // Destination unreachable
        reply[41] = 4; // Port unreachable
        System.arraycopy(p, 0, reply, 48, quote);
        int pseudo = reply.length - 40 + 58;
        for (int i = 8; i < 40; i += 2) pseudo += word(reply, i);
        putWord(reply, 42, checksum(reply, 40, reply.length - 40, pseudo));
        return reply;
    }

    private static int word(byte[] p, int i) {
        return ((p[i] & 255) << 8) | (p[i + 1] & 255);
    }

    private static void putWord(byte[] p, int i, int value) {
        p[i] = (byte) (value >>> 8);
        p[i + 1] = (byte) value;
    }

    private static int checksum(byte[] p, int offset, int length, int sum) {
        int end = offset + length;
        for (int i = offset; i < end; i += 2) {
            sum += (p[i] & 255) << 8;
            if (i + 1 < end) sum += p[i + 1] & 255;
        }
        while ((sum >>> 16) != 0) sum = (sum & 65535) + (sum >>> 16);
        return (~sum) & 65535;
    }
}
