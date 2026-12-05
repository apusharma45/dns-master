package com.slowdns.connect;

import org.junit.Test;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;
import static org.junit.Assert.*;

public class PacketPolicyTest {
    private static byte[] v4(int protocol, int port, int size) {
        byte[] p = new byte[size];
        ByteBuffer b = ByteBuffer.wrap(p);
        b.put(0, (byte) 0x45).putShort(2, (short) size).put(8, (byte) 64).put(9, (byte) protocol);
        b.putInt(12, 0xc6120001).putInt(16, 0x08080808);
        b.putShort(20, (short) 43210).putShort(22, (short) port).putShort(24, (short) (size - 20));
        return p;
    }

    private static byte[] v6(int protocol, int port, int size) {
        byte[] p = new byte[size];
        ByteBuffer b = ByteBuffer.wrap(p);
        b.put(0, (byte) 0x60).putShort(4, (short) (size - 40));
        b.put(6, (byte) protocol).put(7, (byte) 64);
        b.putLong(8, 0xfd7a115ca1e00000L).putLong(16, 1);
        b.putLong(24, 0x2001486048600000L).putLong(32, 0x8888);
        b.putShort(40, (short) 43210).putShort(42, (short) port).putShort(44, (short) (size - 40));
        return p;
    }

    private static int sum(byte[] p, int start, int end) {
        int sum = 0;
        for (int i = start; i < end; i++) sum += (p[i] & 255) << ((i - start) % 2 == 0 ? 8 : 0);
        while (sum > 65535) sum = (sum & 65535) + (sum >>> 16);
        return sum;
    }

    @Test public void tcpPacketsPassWithoutModification() {
        for (byte[] p : new byte[][] {v4(6, 443, 60), v6(6, 443, 80)}) {
            byte[] original = p.clone();
            assertNull(PacketPolicy.rejection(p, p.length));
            assertArrayEquals(original, p);
        }
    }

    @Test public void onlySupportedDnsDatagramsPass() {
        byte[] p = v4(17, 53, 40);
        ByteBuffer.wrap(p).putInt(16, 0xc6120002);
        assertNull(PacketPolicy.rejection(p, p.length));
        ByteBuffer.wrap(p).putInt(16, 0x01010101);
        assertNull(PacketPolicy.rejection(p, p.length));
        ByteBuffer.wrap(p).putInt(16, 0x08080808);
        assertNotNull(PacketPolicy.rejection(p, p.length));
        assertNotNull(PacketPolicy.rejection(v6(17, 53, 60), 60));
    }

    @Test public void quicGetsIpv4PortUnreachableWithValidChecksumsAndQuote() {
        byte[] p = v4(17, 443, 1400);
        byte[] reply = PacketPolicy.rejection(p, p.length);
        assertEquals(576, reply.length);
        assertEquals(576, ByteBuffer.wrap(reply).getShort(2) & 65535);
        assertEquals(1, reply[9]);
        assertEquals(3, reply[20]);
        assertEquals(3, reply[21]);
        assertArrayEquals(Arrays.copyOfRange(p, 16, 20), Arrays.copyOfRange(reply, 12, 16));
        assertArrayEquals(Arrays.copyOfRange(p, 12, 16), Arrays.copyOfRange(reply, 16, 20));
        assertArrayEquals(Arrays.copyOf(p, 548), Arrays.copyOfRange(reply, 28, reply.length));
        assertEquals(65535, sum(reply, 0, 20));
        assertEquals(65535, sum(reply, 20, reply.length));
    }

    @Test public void quicGetsIpv6PortUnreachableWithValidPseudoHeaderChecksum() {
        byte[] p = v6(17, 443, 1400);
        byte[] reply = PacketPolicy.rejection(p, p.length);
        assertEquals(1280, reply.length);
        assertEquals(1240, ByteBuffer.wrap(reply).getShort(4) & 65535);
        assertEquals(58, reply[6]);
        assertEquals(1, reply[40]);
        assertEquals(4, reply[41]);
        assertArrayEquals(Arrays.copyOfRange(p, 24, 40), Arrays.copyOfRange(reply, 8, 24));
        assertArrayEquals(Arrays.copyOfRange(p, 8, 24), Arrays.copyOfRange(reply, 24, 40));
        assertArrayEquals(Arrays.copyOf(p, 1232), Arrays.copyOfRange(reply, 48, reply.length));
        int check = sum(reply, 8, reply.length) + reply.length - 40 + 58;
        while (check > 65535) check = (check & 65535) + (check >>> 16);
        assertEquals(65535, check);
    }

    @Test public void oddLengthIcmpPayloadAlsoHasValidChecksum() {
        byte[] reply = PacketPolicy.rejection(v4(17, 443, 41), 41);
        assertEquals(65535, sum(reply, 20, reply.length));
    }

    @Test public void ipv4OptionsAreIncludedInErrorQuote() {
        byte[] p = v4(17, 443, 60);
        p[0] = 0x46;
        ByteBuffer.wrap(p).putShort(26, (short) 443);
        byte[] reply = PacketPolicy.rejection(p, p.length);
        assertArrayEquals(p, Arrays.copyOfRange(reply, 28, reply.length));
    }

    @Test public void ipv6ExtensionHeadersAreWalkedBeforeRejectingUdp() {
        byte[] p = v6(0, 443, 80);
        p[40] = 17;
        p[41] = 0;
        ByteBuffer.wrap(p).putShort(50, (short) 443);
        byte[] reply = PacketPolicy.rejection(p, p.length);
        assertEquals(1, reply[40]);
        assertEquals(4, reply[41]);
        p[40] = 6;
        assertNull(PacketPolicy.rejection(p, p.length));
    }

    @Test public void noninitialFragmentsDoNotGenerateErrors() {
        byte[] p = v4(17, 443, 40);
        p[7] = 1;
        assertEquals(0, PacketPolicy.rejection(p, p.length).length);
        byte[] ipv6 = v6(44, 443, 80);
        ipv6[40] = 17;
        ByteBuffer.wrap(ipv6).putShort(42, (short) 8);
        assertEquals(0, PacketPolicy.rejection(ipv6, ipv6.length).length);
        ipv6[40] = 6;
        assertNull(PacketPolicy.rejection(ipv6, ipv6.length));
    }

    @Test public void multicastDoesNotGenerateUnreachableReplies() {
        byte[] p = v4(17, 443, 40);
        p[16] = (byte) 224;
        assertEquals(0, PacketPolicy.rejection(p, p.length).length);
        byte[] ipv6 = v6(17, 443, 80);
        ipv6[24] = (byte) 255;
        assertEquals(0, PacketPolicy.rejection(ipv6, ipv6.length).length);
    }

    @Test public void truncatedAndMalformedPacketsDoNotCrash() {
        Random random = new Random(1234);
        for (int i = 0; i < 10000; i++) {
            byte[] p = new byte[random.nextInt(256)];
            random.nextBytes(p);
            PacketPolicy.rejection(p, random.nextInt(p.length + 1));
        }
        assertEquals(0, PacketPolicy.rejection(new byte[20], 21).length);
        assertEquals(0, PacketPolicy.rejection(new byte[20], -1).length);
    }
}
