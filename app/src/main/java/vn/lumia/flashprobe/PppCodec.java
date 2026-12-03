package vn.lumia.flashprobe;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * PPP async HDLC framing helpers for DTPT research.
 * Implements RFC 1662 escaping and FCS-16 only. It does not negotiate PPP
 * or enable MPPC/VJ compression.
 */
public final class PppCodec {
    private static final int FLAG = 0x7E;
    private static final int ESC = 0x7D;
    private static final int XOR = 0x20;
    private PppCodec() {}

    public static byte[] unescapeFrame(byte[] framed) {
        if (framed == null || framed.length < 4) return null;
        int start = 0, end = framed.length;
        while (start < end && (framed[start] & 0xff) == FLAG) start++;
        while (end > start && (framed[end - 1] & 0xff) == FLAG) end--;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        boolean escaped = false;
        for (int i = start; i < end; i++) {
            int b = framed[i] & 0xff;
            if (escaped) { out.write(b ^ XOR); escaped = false; }
            else if (b == ESC) escaped = true;
            else if (b == FLAG) return null;
            else out.write(b);
        }
        if (escaped) return null;
        byte[] raw = out.toByteArray();
        if (raw.length < 4 || !validFcs(raw)) return null;
        return Arrays.copyOf(raw, raw.length - 2);
    }

    public static boolean validFcs(byte[] frameWithFcs) {
        int fcs = 0xffff;
        for (byte value : frameWithFcs) {
            fcs ^= value & 0xff;
            for (int i = 0; i < 8; i++)
                fcs = (fcs & 1) != 0 ? (fcs >>> 1) ^ 0x8408 : fcs >>> 1;
        }
        return (fcs & 0xffff) == 0xf0b8;
    }

    public static String describe(byte[] payload) {
        if (payload == null) return "Không phải khung PPP hợp lệ hoặc thiếu FCS.";
        if (payload.length < 4) return "Khung PPP quá ngắn.";
        int protocol = ((payload[2] & 0xff) << 8) | (payload[3] & 0xff);
        String name;
        switch (protocol) {
            case 0xc021: name = "LCP"; break;
            case 0x8021: name = "IPCP"; break;
            case 0x80fd: name = "CCP"; break;
            case 0x0021: name = "IPv4"; break;
            case 0x0057: name = "IPv6"; break;
            default: name = "Protocol chưa nhận diện";
        }
        return "PPP " + name + ", protocol=0x" + Integer.toHexString(protocol)
            + ", payload=" + payload.length + " byte";
    }
}
