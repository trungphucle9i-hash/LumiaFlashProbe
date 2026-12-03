package vn.lumia.flashprobe;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * Qualcomm legacy DLOAD / ARMPRG wire codec used by Lumia Spec-A devices.
 *
 * This is deliberately separate from Sahara/Firehose: the Lumia 520-family
 * Spec-A research path uses HDLC-like DLOAD framing before ARMPRG takes over.
 * No USB I/O is performed by this class.
 */
public final class QualcommSpecAProtocol {
    private QualcommSpecAProtocol() {}

    public static final int DLOAD_FLAG = 0x7E;
    public static final int DLOAD_ESCAPE = 0x7D;
    public static final int DLOAD_MAX_READ = 0x4000;
    public static final int ARMPRG_CHUNK_SIZE = 0x400;

    public static byte[] encodeDloadFrame(byte[] payload) {
        if (payload == null) throw new IllegalArgumentException("payload is null");
        int crc = crc16X25(payload);
        ByteArrayOutputStream out = new ByteArrayOutputStream(payload.length + 8);
        out.write(DLOAD_FLAG);
        writeEscaped(out, payload);
        writeEscaped(out, new byte[] {(byte) crc, (byte) (crc >>> 8)});
        out.write(DLOAD_FLAG);
        return out.toByteArray();
    }

    private static void writeEscaped(ByteArrayOutputStream out, byte[] data) {
        for (byte value : data) {
            int b = value & 0xFF;
            if (b == DLOAD_FLAG || b == DLOAD_ESCAPE) {
                out.write(DLOAD_ESCAPE);
                out.write(b ^ 0x20);
            } else {
                out.write(b);
            }
        }
    }

    /** Decode the first complete 0x7E-delimited frame and verify its X.25 CRC. */
    public static byte[] decodeDloadFrame(byte[] raw) {
        if (raw == null) throw new IllegalArgumentException("raw frame is null");
        int start = -1, end = -1;
        for (int i = 0; i < raw.length; i++) {
            if ((raw[i] & 0xFF) == DLOAD_FLAG) {
                if (start < 0) start = i;
                else { end = i; break; }
            }
        }
        if (start < 0 || end < 0) throw new IllegalArgumentException("incomplete DLOAD frame");
        ByteArrayOutputStream decoded = new ByteArrayOutputStream(end - start);
        for (int i = start + 1; i < end; i++) {
            int b = raw[i] & 0xFF;
            if (b == DLOAD_ESCAPE) {
                if (++i >= end) throw new IllegalArgumentException("dangling DLOAD escape");
                b = (raw[i] & 0xFF) ^ 0x20;
            }
            decoded.write(b);
        }
        byte[] packet = decoded.toByteArray();
        if (packet.length < 3) throw new IllegalArgumentException("DLOAD frame too short");
        int payloadLength = packet.length - 2;
        byte[] payload = Arrays.copyOf(packet, payloadLength);
        int actual = (packet[payloadLength] & 0xFF) | ((packet[payloadLength + 1] & 0xFF) << 8);
        int expected = crc16X25(payload);
        if (actual != expected) throw new IllegalArgumentException(
            String.format(java.util.Locale.US, "DLOAD CRC mismatch: expected %04X got %04X", expected, actual));
        return payload;
    }

    public static int crc16X25(byte[] bytes) {
        int crc = 0xFFFF;
        for (byte value : bytes) {
            crc ^= value & 0xFF;
            for (int bit = 0; bit < 8; bit++)
                crc = (crc & 1) != 0 ? ((crc >>> 1) ^ 0x8408) : (crc >>> 1);
        }
        return (~crc) & 0xFFFF;
    }

    public static byte[] buildDloadPing() { return new byte[] {0x06}; }
    public static byte[] buildDloadReadRrkh() { return new byte[] {0x18}; }

    public static byte[] parseDloadRrkh(byte[] response) {
        if (response == null || response.length < 0x23)
            throw new IllegalArgumentException("DLOAD RRKH response is shorter than 35 bytes");
        if ((response[0] & 0xFF) != 0x18 || response[1] != 0x01 || response[2] != 0x00)
            throw new IllegalArgumentException("unexpected DLOAD RRKH response prefix");
        return Arrays.copyOfRange(response, 3, 0x23);
    }

    public static byte[] buildArmprgHello() {
        byte[] prefix = new byte[] {0x01};
        byte[] text = "QCOM fast download protocol host".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] suffix = new byte[] {0x02, 0x02, 0x01};
        byte[] out = new byte[prefix.length + text.length + suffix.length];
        System.arraycopy(prefix, 0, out, 0, prefix.length);
        System.arraycopy(text, 0, out, prefix.length, text.length);
        System.arraycopy(suffix, 0, out, prefix.length + text.length, suffix.length);
        return out;
    }

    public static byte[] buildArmprgFlashChunk(long address, byte[] data, int offset, int length) {
        if (address < 0 || address > 0xFFFFFFFFL) throw new IllegalArgumentException("address out of range");
        if (data == null || offset < 0 || length <= 0 || offset + length > data.length || length > ARMPRG_CHUNK_SIZE)
            throw new IllegalArgumentException("invalid ARMPRG chunk");
        byte[] command = new byte[5 + length];
        command[0] = 0x07;
        putLe32(command, 1, address);
        System.arraycopy(data, offset, command, 5, length);
        return command;
    }

    public static void validateArmprgFlashAck(byte[] response, long address) {
        if (response == null || response.length < 5 || (response[0] & 0xFF) != 0x08)
            throw new IllegalArgumentException("invalid ARMPRG flash acknowledgement");
        byte[] expected = new byte[4];
        putLe32(expected, 0, address);
        for (int i = 0; i < 4; i++)
            if (response[i + 1] != expected[i])
                throw new IllegalArgumentException("ARMPRG acknowledgement address mismatch");
    }

    private static void putLe32(byte[] target, int offset, long value) {
        target[offset] = (byte) value;
        target[offset + 1] = (byte) (value >>> 8);
        target[offset + 2] = (byte) (value >>> 16);
        target[offset + 3] = (byte) (value >>> 24);
    }
}
