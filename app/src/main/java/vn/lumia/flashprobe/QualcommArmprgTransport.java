package vn.lumia.flashprobe;

import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Qualcomm legacy DLOAD -> ARMPRG transport for Lumia Spec-A.
 * This class implements the protocol transport only; image preparation and
 * model-specific write plans are supplied by the higher-level unlock engine.
 */
public final class QualcommArmprgTransport {
    private static final int TIMEOUT_MS = 3000;
    private final UsbDeviceConnection connection;
    private final UsbEndpoint bulkIn;
    private final UsbEndpoint bulkOut;

    public QualcommArmprgTransport(UsbDeviceConnection connection, UsbEndpoint bulkIn, UsbEndpoint bulkOut) {
        if (connection == null || bulkIn == null || bulkOut == null) throw new IllegalArgumentException("USB transport is incomplete");
        this.connection = connection;
        this.bulkIn = bulkIn;
        this.bulkOut = bulkOut;
    }

    public void dloadPing() throws Exception {
        byte[] response = sendDload(new byte[] {0x06});
        require(response.length == 1 && response[0] == 0x02, "DLOAD ping ACK mismatch");
    }

    public byte[] dloadReadRrkh() throws Exception {
        return QualcommSpecAProtocol.parseDloadRrkh(sendDload(new byte[] {0x18}));
    }

    /** Upload a signed emergency-loader image into RAM using legacy DLOAD. */
    public void dloadUploadToMemory(long address, byte[] image) throws Exception {
        if (image == null || image.length == 0) throw new IllegalArgumentException("loader image is empty");
        long current = address;
        for (int offset = 0; offset < image.length; ) {
            int count = Math.min(0x100, image.length - offset);
            byte[] command = new byte[7 + count];
            command[0] = 0x0F;
            putBe32(command, 1, current);
            command[5] = (byte) (count >>> 8);
            command[6] = (byte) count;
            System.arraycopy(image, offset, command, 7, count);
            byte[] ack = sendDload(command);
            require(ack.length == 1 && ack[0] == 0x02, "DLOAD memory-upload ACK mismatch at " + hex32(current));
            current += count;
            offset += count;
        }
    }

    public void dloadStartBootloader(long entryAddress) throws Exception {
        byte[] command = new byte[5];
        command[0] = 0x05;
        putBe32(command, 1, entryAddress);
        byte[] ack = sendDload(command);
        require(ack.length == 1 && ack[0] == 0x02, "DLOAD start-loader ACK mismatch");
    }

    public void armprgHello() throws Exception {
        byte[] text = "QCOM fast download protocol host".getBytes(StandardCharsets.US_ASCII);
        byte[] command = new byte[1 + text.length + 3];
        command[0] = 0x01;
        System.arraycopy(text, 0, command, 1, text.length);
        command[1 + text.length] = 0x02;
        command[2 + text.length] = 0x02;
        command[3 + text.length] = 0x01;
        byte[] response = sendRaw(command);
        require(response.length > 0 && response[0] == 0x02, "ARMPRG hello response mismatch");
    }

    public void armprgSetSecurityMode(int mode) throws Exception {
        byte[] response = sendRaw(new byte[] {0x17, (byte) mode});
        require(response.length > 0 && response[0] == 0x18, "ARMPRG security-mode response mismatch");
    }

    public void armprgOpenPartition(int partition) throws Exception {
        byte[] response = sendRaw(new byte[] {0x1B, (byte) partition});
        require(response.length > 0 && response[0] == 0x1C, "ARMPRG open-partition response mismatch");
    }

    public void armprgFlash(long startAddress, byte[] data) throws Exception {
        if (data == null || data.length == 0) throw new IllegalArgumentException("flash data is empty");
        long address = startAddress;
        for (int offset = 0; offset < data.length; ) {
            int count = Math.min(QualcommSpecAProtocol.ARMPRG_CHUNK_SIZE, data.length - offset);
            byte[] command = new byte[5 + count];
            command[0] = 0x07;
            putLe32(command, 1, address);
            System.arraycopy(data, offset, command, 5, count);
            byte[] response = sendRaw(command);
            require(response.length >= 5 && (response[0] & 0xFF) == 0x08, "ARMPRG flash ACK missing at " + hex32(address));
            for (int i = 0; i < 4; i++)
                require(response[i + 1] == command[i + 1], "ARMPRG flash ACK address mismatch at " + hex32(address));
            address += count;
            offset += count;
        }
    }

    public void armprgClosePartition() throws Exception {
        byte[] response = sendRaw(new byte[] {0x15});
        require(response.length > 0 && response[0] == 0x16, "ARMPRG close-partition response mismatch");
    }

    public void armprgReboot() throws Exception {
        byte[] response = sendRaw(new byte[] {0x0B});
        require(response.length > 0 && response[0] == 0x0C, "ARMPRG reboot response mismatch");
    }

    private byte[] sendDload(byte[] payload) throws Exception {
        writeAll(QualcommSpecAProtocol.encodeDloadFrame(payload));
        return readDloadFrame();
    }

    private byte[] sendRaw(byte[] command) throws Exception {
        writeAll(command);
        return readDloadFrame();
    }

    private void writeAll(byte[] data) throws Exception {
        int offset = 0;
        while (offset < data.length) {
            byte[] chunk = offset == 0 ? data : Arrays.copyOfRange(data, offset, data.length);
            int written = connection.bulkTransfer(bulkOut, chunk, chunk.length, TIMEOUT_MS);
            if (written <= 0) throw new Exception("USB bulk OUT failed at byte " + offset);
            offset += written;
        }
    }

    private byte[] readDloadFrame() throws Exception {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        for (int i = 0; i < 8; i++) {
            byte[] buffer = new byte[0x4000];
            int count = connection.bulkTransfer(bulkIn, buffer, buffer.length, TIMEOUT_MS);
            if (count <= 0) throw new Exception("USB bulk IN timed out");
            raw.write(buffer, 0, count);
            byte[] accumulated = raw.toByteArray();
            int flags = 0;
            for (byte b : accumulated) if ((b & 0xFF) == 0x7E) flags++;
            if (flags >= 2) return QualcommSpecAProtocol.decodeDloadFrame(accumulated);
        }
        throw new Exception("incomplete Qualcomm response frame");
    }

    private static void putBe32(byte[] out, int offset, long value) {
        out[offset] = (byte) (value >>> 24);
        out[offset + 1] = (byte) (value >>> 16);
        out[offset + 2] = (byte) (value >>> 8);
        out[offset + 3] = (byte) value;
    }
    private static void putLe32(byte[] out, int offset, long value) {
        out[offset] = (byte) value;
        out[offset + 1] = (byte) (value >>> 8);
        out[offset + 2] = (byte) (value >>> 16);
        out[offset + 3] = (byte) (value >>> 24);
    }
    private static String hex32(long value) { return String.format(java.util.Locale.US, "0x%08X", value); }
    private static void require(boolean condition, String message) throws Exception {
        if (!condition) throw new Exception(message);
    }
}
