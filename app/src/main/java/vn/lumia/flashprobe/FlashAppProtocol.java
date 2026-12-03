package vn.lumia.flashprobe;

/** Protocol work area. No guessed command bytes are transmitted. */
public final class FlashAppProtocol {
    private FlashAppProtocol() {}
    public static String hex(byte[] data, int length) {
        if (data == null) return "(null)";
        int n = Math.max(0, Math.min(length, data.length));
        StringBuilder out = new StringBuilder(n * 3);
        for (int i=0; i<n; i++) {
            if (i != 0) out.append(' ');
            out.append(String.format(java.util.Locale.US, "%02X", data[i] & 0xff));
        }
        return out.toString();
    }
    public static String asciiPreview(byte[] data, int length) {
        if (data == null) return "";
        int n = Math.max(0, Math.min(length, data.length));
        StringBuilder out = new StringBuilder(n);
        for (int i=0; i<n; i++) {
            int c = data[i] & 0xff;
            out.append(c >= 32 && c <= 126 ? (char)c : '.');
        }
        return out.toString();
    }
}
