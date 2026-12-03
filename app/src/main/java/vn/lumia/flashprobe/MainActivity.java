package vn.lumia.flashprobe;

import android.app.*;
import android.os.*;
import android.content.*;
import android.hardware.usb.*;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
    private UsbManager usb;
    private TextView log;
    private static final String ACTION_USB_PERMISSION = "vn.lumia.flashprobe.USB_PERMISSION";
    private static final int NOKIA_VID = 0x0421;
    private static final int LUMIA_PID = 0x0661;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        usb = (UsbManager)getSystemService(Context.USB_SERVICE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(1);
        root.setPadding(18,18,18,18);
        TextView title = new TextView(this);
        title.setText("Lumia Flash Probe 0.3 — CHỈ ĐỌC");
        title.setTextSize(21);
        title.setPadding(0,0,0,12);
        root.addView(title);
        TextView note = new TextView(this);
        note.setText("Kiểm tra USB và thử claim Interface 1. Không truyền dữ liệu, không gửi lệnh, không ghi flash và không mở khóa.");
        note.setPadding(0,0,0,12);
        root.addView(note);
        Button scan = new Button(this);
        scan.setText("Quét thiết bị USB");
        scan.setOnClickListener(v -> scan());
        root.addView(scan);
        Button check = new Button(this);
        check.setText("Kiểm tra Interface 1 (chỉ claim/release)");
        check.setOnClickListener(v -> checkInterfaceOne());
        root.addView(check);
        log = new TextView(this);
        log.setTextIsSelectable(true);
        log.setTextSize(13);
        ScrollView sv = new ScrollView(this);
        sv.addView(log);
        root.addView(sv,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        scan();
    }

    private void add(String s) { log.append(s + "\n"); }

    private void scan() {
        log.setText("");
        if (!getPackageManager().hasSystemFeature("android.hardware.usb.host")) {
            add("Thiết bị Android báo KHÔNG hỗ trợ USB Host."); return;
        }
        HashMap<String,UsbDevice> devices = usb.getDeviceList();
        add("USB Host: có");
        add("Số thiết bị USB: " + devices.size());
        if (devices.isEmpty()) { add("Chưa thấy thiết bị USB nào ở chế độ host."); return; }
        for (UsbDevice d : devices.values()) {
            add("\nTên: " + d.getDeviceName());
            add(UsbInspector.describe(d));
            if (!usb.hasPermission(d)) {
                add("Đang xin quyền truy cập USB...");
                PendingIntent pi=PendingIntent.getBroadcast(this, 0,
                    new Intent(ACTION_USB_PERMISSION), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                IntentFilter f=new IntentFilter(ACTION_USB_PERMISSION);
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(permissionReceiver,f,Context.RECEIVER_NOT_EXPORTED);
                else registerReceiver(permissionReceiver,f);
                usb.requestPermission(d,pi);
            } else add("Quyền USB: đã cấp");
        }
    }

    private void checkInterfaceOne() {
        UsbDevice target = null;
        for (UsbDevice d : usb.getDeviceList().values()) {
            if (d.getVendorId() == NOKIA_VID && d.getProductId() == LUMIA_PID) {
                target = d;
                break;
            }
        }
        if (target == null) { add("Không tìm thấy Nokia 0421:0661. Hãy kết nối Lumia rồi Quét."); return; }
        if (!usb.hasPermission(target)) { add("Chưa có quyền USB. Bấm Quét thiết bị USB và chấp nhận quyền trước."); return; }
        if (target.getInterfaceCount() <= 1) { add("Thiết bị không có Interface 1."); return; }

        UsbInterface intf = target.getInterface(1);
        add("Thử claim Interface 1: class=" + intf.getInterfaceClass()
            + " subclass=" + intf.getInterfaceSubclass()
            + " protocol=" + intf.getInterfaceProtocol());
        UsbDeviceConnection connection = usb.openDevice(target);
        if (connection == null) { add("KẾT QUẢ: openDevice thất bại."); return; }

        boolean claimed = false;
        try {
            claimed = connection.claimInterface(intf, false);
            add(claimed
                ? "KẾT QUẢ: CLAIM THÀNH CÔNG — Android chiếm được Interface 1."
                : "KẾT QUẢ: CLAIM THẤT BẠI — Android chưa chiếm được Interface 1.");
            add("Không gửi bất kỳ gói USB nào.");
        } catch (Exception e) {
            add("Lỗi claimInterface: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            if (claimed) {
                boolean released = connection.releaseInterface(intf);
                add("Release Interface 1: " + (released ? "thành công" : "thất bại"));
            }
            connection.close();
            add("Đã đóng kết nối USB.");
        }
    }

    private final BroadcastReceiver permissionReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (ACTION_USB_PERMISSION.equals(i.getAction())) {
                boolean ok=i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED,false);
                add(ok ? "Quyền USB: ĐÃ CẤP. Bấm Quét để làm mới." : "Quyền USB: bị từ chối.");
                try { unregisterReceiver(this); } catch(Exception ignored) {}
            }
        }
    };
}
