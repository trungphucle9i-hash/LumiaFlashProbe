package vn.lumia.flashprobe;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Windows Phone DeviceReg wire-format helpers.
 * GetStatus is read-only. Unlock/Lock/SwitchToInt are intentionally not exposed.
 */
public final class DeviceRegProtocol {
    public static final int PORT_WP8 = 27177;
    private DeviceRegProtocol() {}

    /** WP8 DeviceReg GetStatus request: 0x10, command 0x01, uint16 payload length 0. */
    public static byte[] buildGetStatusRequest() {
        return new byte[] { 0x10, 0x01, 0x00, 0x00 };
    }

    public static String parseGetStatusResponse(byte[] data) {
        if (data == null || data.length < 11)
            return "Phản hồi thiếu: cần ít nhất 11 byte, nhận " + (data == null ? 0 : data.length);
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int header = b.get() & 0xff;
        int type = b.get() & 0xff;
        int length = b.getShort() & 0xffff;
        int alwaysOne = b.get() & 0xff;
        int codeLength = b.get() & 0xff;
        long code = b.getInt() & 0xffffffffL;
        if (header != 0x10)
            return "Sai header DeviceReg: 0x" + Integer.toHexString(header);
        if (type != 0x51 && type != 0x52)
            return "Loại phản hồi không nhận diện: 0x" + Integer.toHexString(type);
        if (length != data.length - 4)
            return "Độ dài gói không khớp: header=" + length + ", thực=" + (data.length - 4);
        if (type == 0x52)
            return "DeviceReg ErrorResponse, code=0x" + Long.toHexString(code);
        if (code == 1) return "DeviceReg GetStatus: CHƯA đăng ký Developer Mode.";
        if (code == 2) return "DeviceReg GetStatus: ĐÃ đăng ký Developer Mode.";
        return "DeviceReg GetStatus: trạng thái chưa rõ, code=0x" + Long.toHexString(code)
            + ", alwaysOne=" + alwaysOne + ", codeLength=" + codeLength;
    }

    public static String hex(byte[] bytes) {
        if (bytes == null) return "";
        StringBuilder s = new StringBuilder();
        for (byte v : bytes) {
            if (s.length() > 0) s.append(' ');
            s.append(String.format(java.util.Locale.US, "%02X", v & 0xff));
        }
        return s.toString();
    }
}
