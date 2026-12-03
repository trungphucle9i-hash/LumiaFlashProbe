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

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        usb = (UsbManager)getSystemService(Context.USB_SERVICE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(1);
        root.setPadding(18,18,18,18);
        TextView title = new TextView(this);
        title.setText("Lumia Flash Probe 0.2 — CHỈ ĐỌC");
        title.setTextSize(21);
        title.setPadding(0,0,0,12);
        root.addView(title);
        TextView note = new TextView(this);
        note.setText("Kiểm tra USB Android. Không gửi lệnh FlashApp, không ghi flash và không mở khóa.");
        note.setPadding(0,0,0,12);
        root.addView(note);
        Button scan = new Button(this);
        scan.setText("Quét thiết bị USB");
        scan.setOnClickListener(v -> scan());
        root.addView(scan);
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
