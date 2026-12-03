package vn.lumia.flashprobe;

import android.hardware.usb.*;
import java.util.*;

public final class UsbInspector {
    private UsbInspector() {}
    public static String describe(UsbDevice d) {
        StringBuilder s = new StringBuilder();
        s.append(String.format(Locale.US, "VID:PID %04X:%04X\n", d.getVendorId(), d.getProductId()));
        s.append("Device class ").append(d.getDeviceClass())
         .append(", subclass ").append(d.getDeviceSubclass())
         .append(", protocol ").append(d.getDeviceProtocol()).append('\n');
        for (int i=0; i<d.getInterfaceCount(); i++) {
            UsbInterface it = d.getInterface(i);
            s.append("Interface ").append(i).append(": class ")
             .append(it.getInterfaceClass()).append(", subclass ").append(it.getInterfaceSubclass())
             .append(", protocol ").append(it.getInterfaceProtocol()).append('\n');
            for (int j=0; j<it.getEndpointCount(); j++) {
                UsbEndpoint ep = it.getEndpoint(j);
                s.append(String.format(Locale.US,
                    "  endpoint[%d] address=0x%02X direction=%s type=%d packet=%d\n",
                    j, ep.getAddress(),
                    ep.getDirection()==UsbConstants.USB_DIR_IN ? "IN" : "OUT",
                    ep.getType(), ep.getMaxPacketSize()));
            }
        }
        return s.toString();
    }
}
