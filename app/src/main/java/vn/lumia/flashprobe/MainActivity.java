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
    private static final int READ_TIMEOUT_MS = 1200;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        usb = (UsbManager)getSystemService(Context.USB_SERVICE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(1);
        root.setPadding(18,18,18,18);
        TextView title = new TextView(this);
        title.setText("Lumia Flash Probe 0.5 — DTPT / DEVICEREG");
        title.setTextSize(21);
        title.setPadding(0,0,0,12);
        root.addView(title);
        TextView note = new TextView(this);
        note.setText("DTPT/PPP decoder + DeviceReg GetStatus codec đã tích hợp. Hiện chưa khởi tạo DTPT trên WP8.1; không gửi lệnh USB/TCP, không ghi flash, không mở khóa.");
        note.setPadding(0,0,0,12);
        root.addView(note);
        Button scan = new Button(this);
        scan.setText("Quét thiết bị USB");
        scan.setOnClickListener(v -> scan());
        root.addView(scan);
        Button check = new Button(this);
        check.setText("Kiểm tra Interface 1 (claim/release)");
        check.setOnClickListener(v -> checkInterfaceOne());
        root.addView(check);
        Button read = new Button(this);
        read.setText("Đọc thử endpoint IN 0x84 (1,2 giây)");
        read.setOnClickListener(v -> readEndpointIn());
        root.addView(read);
        Button protocol = new Button(this);
        protocol.setText("Xem gói DeviceReg GetStatus (chưa gửi)");
        protocol.setOnClickListener(v -> {
            byte[] req = DeviceRegProtocol.buildGetStatusRequest();
            add("DeviceReg WP8 GetStatus request: " + DeviceRegProtocol.hex(req));
            add("Đích dự kiến: 192.168.55.101:" + DeviceRegProtocol.PORT_WP8);
            add("CHƯA GỬI: DTPT WP8.1 chưa được triển khai/xác minh.");
        });
        root.addView(protocol);
        log = new TextView(this);
        log.setTextIsSelectable(true);
        log.setTextSize(13);
        ScrollView sv = new ScrollView(this);
        sv.addView(log);
        root.addView(sv,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        scan();
    }

    private void add(String s) {
        runOnUiThread(() -> log.append(s + "\n"));
    }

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
            add("\\nTên: " + d.getDeviceName());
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

    private UsbDevice findLumia() {
        for (UsbDevice d : usb.getDeviceList().values())
            if (d.getVendorId()==NOKIA_VID && d.getProductId()==LUMIA_PID) return d;
        return null;
    }

    private void checkInterfaceOne() {
        UsbDevice target=findLumia();
        if (target==null) { add("Không tìm thấy Nokia 0421:0661."); return; }
        if (!usb.hasPermission(target)) { add("Chưa có quyền USB. Bấm Quét và cấp quyền."); return; }
        if (target.getInterfaceCount()<=1) { add("Không có Interface 1."); return; }
        UsbInterface intf=target.getInterface(1);
        add("Interface 1: class="+intf.getInterfaceClass()+" subclass="+intf.getInterfaceSubclass()+" protocol="+intf.getInterfaceProtocol());
        UsbDeviceConnection c=usb.openDevice(target);
        if(c==null){add("openDevice thất bại.");return;}
        boolean claimed=false;
        try {
            claimed=c.claimInterface(intf,false);
            add(claimed?"CLAIM THÀNH CÔNG.":"CLAIM THẤT BẠI.");
        } catch(Exception e){add("Lỗi: "+e);}
        finally {
            if(claimed) add("Release: "+c.releaseInterface(intf));
            c.close();
            add("Đã đóng kết nối.");
        }
    }

    private void readEndpointIn() {
        UsbDevice target=findLumia();
        if(target==null){add("Không tìm thấy Nokia 0421:0661.");return;}
        if(!usb.hasPermission(target)){add("Chưa có quyền USB. Bấm Quét và cấp quyền.");return;}
        if(target.getInterfaceCount()<=1){add("Không có Interface 1.");return;}
        UsbInterface intf=target.getInterface(1);
        UsbEndpoint in=null;
        for(int i=0;i<intf.getEndpointCount();i++){
            UsbEndpoint ep=intf.getEndpoint(i);
            if(ep.getAddress()==0x84 && ep.getDirection()==UsbConstants.USB_DIR_IN &&
               ep.getType()==UsbConstants.USB_ENDPOINT_XFER_BULK) in=ep;
        }
        if(in==null){add("DỪNG: không tìm thấy endpoint Bulk IN 0x84 trên Interface 1.");return;}
        final UsbEndpoint endpointIn = in;
        add("Đọc endpoint IN 0x84; timeout "+READ_TIMEOUT_MS+" ms. Không có lệnh OUT.");
        new Thread(() -> {
            UsbDeviceConnection c=usb.openDevice(target);
            if(c==null){add("openDevice thất bại.");return;}
            boolean claimed=false;
            try{
                claimed=c.claimInterface(intf,false);
                if(!claimed){add("CLAIM thất bại; không đọc.");return;}
                byte[] buffer=new byte[64];
                int n=c.bulkTransfer(endpointIn,buffer,buffer.length,READ_TIMEOUT_MS);
                if(n<0) add("Không nhận dữ liệu trong thời gian chờ (bulkTransfer="+n+").");
                else {
                    StringBuilder hex=new StringBuilder();
                    for(int i=0;i<n;i++){
                        if(i>0)hex.append(' ');
                        hex.append(String.format(java.util.Locale.US,"%02X",buffer[i]&0xff));
                    }
                    add("ĐỌC ĐƯỢC "+n+" byte: "+hex);
                    byte[] frame = java.util.Arrays.copyOf(buffer, n);
                    byte[] ppp = PppCodec.unescapeFrame(frame);
                    add("Phân tích PPP: " + (ppp == null ? "không phải khung PPP HDLC hợp lệ (hoặc thiếu FCS)" : PppCodec.describe(ppp)));
                }
            }catch(Exception e){add("Lỗi đọc USB: "+e.getClass().getSimpleName()+": "+e.getMessage());}
            finally{
                if(claimed){boolean released=c.releaseInterface(intf);add("Release Interface 1: "+(released?"thành công":"thất bại"));}
                c.close();add("Đã đóng kết nối USB.");
            }
        }).start();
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
