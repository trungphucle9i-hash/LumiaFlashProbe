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
        Button dtpt = new Button(this);
        dtpt.setText("THỬ DTPT: MTP + CLIENT");
        dtpt.setOnClickListener(v -> startDtptHandshake());
        root.addView(dtpt);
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


    // Diagnostic only: inspect MTP endpoints and USB status; no DTPT/flash writes.
    private void startDtptHandshake() {
        UsbDevice d=findLumia();
        if(d==null || !usb.hasPermission(d)){add("Không thấy Lumia hoặc chưa cấp quyền USB.");return;}
        if(d.getInterfaceCount()<2){add("Thiếu Interface 0/1.");return;}
        UsbInterface mtp=d.getInterface(0);
        UsbEndpoint in=null,out=null;
        for(int i=0;i<mtp.getEndpointCount();i++){
            UsbEndpoint e=mtp.getEndpoint(i);
            if(e.getType()==UsbConstants.USB_ENDPOINT_XFER_BULK){
                if(e.getDirection()==UsbConstants.USB_DIR_IN) in=e; else out=e;
            }
        }
        if(in==null||out==null){add("Interface 0 thiếu Bulk IN/OUT.");return;}
        final UsbEndpoint fi=in,fo=out;
        add("Bắt đầu chẩn đoán Interface 0 (MTP); KHÔNG gửi DTPT.");
        new Thread(() -> {
            UsbDeviceConnection c=usb.openDevice(d);
            if(c==null){add("openDevice thất bại.");return;}
            boolean claimed=false;
            try {
                claimed=c.claimInterface(mtp,true);
                add("CLAIM Interface 0 force=true: "+claimed);
                if(!claimed)return;
                add("MTP class/subclass/protocol="+mtp.getInterfaceClass()+"/"+mtp.getInterfaceSubclass()+"/"+mtp.getInterfaceProtocol());
                add("Bulk IN=0x"+Integer.toHexString(fi.getAddress())+" maxPacket="+fi.getMaxPacketSize());
                add("Bulk OUT=0x"+Integer.toHexString(fo.getAddress())+" maxPacket="+fo.getMaxPacketSize());
                byte[] raw=c.getRawDescriptors();
                add("Raw descriptors length="+(raw==null?0:raw.length));
                byte[] statusIn=new byte[2],statusOut=new byte[2];
                int si=c.controlTransfer(0x82,0,0,fi.getAddress(),statusIn,2,1000);
                int so=c.controlTransfer(0x82,0,0,fo.getAddress(),statusOut,2,1000);
                add("GET_STATUS IN="+si+" bytes="+toHex(statusIn,Math.max(0,si))+" OUT="+so+" bytes="+toHex(statusOut,Math.max(0,so)));
                int ci=c.controlTransfer(0x02,1,0,fi.getAddress(),null,0,1000);
                int co=c.controlTransfer(0x02,1,0,fo.getAddress(),null,0,1000);
                add("CLEAR_FEATURE HALT IN="+ci+" OUT="+co);
                byte[] cmd={16,0,0,0,1,0,2,16,0,0,0,0,1,0,0,0};
                int w=c.bulkTransfer(fo,cmd,cmd.length,2500);
                add("MTP OpenSession OUT="+w+"/16 (SessionID=1)");
                if(w==16){
                    byte[] resp=new byte[64];
                    int total=0;
                    for(int attempt=1;attempt<=4 && total<12;attempt++){
                        int n=c.bulkTransfer(fi,resp,total,64-total,1800);
                        add("MTP IN read #"+attempt+" = "+n+(n>0?" byte(s): "+toHex(java.util.Arrays.copyOfRange(resp,total,total+n),n):""));
                        if(n<=0) break;
                        total+=n;
                    }
                    add("MTP response total="+total+"/12 byte header; raw="+(total>0?toHex(resp,total):"(none)"));
                    if(total>=12){
                        long declared=(resp[0]&255L)|((resp[1]&255L)<<8)|((resp[2]&255L)<<16)|((resp[3]&255L)<<24);
                        int type=(resp[4]&255)|((resp[5]&255)<<8);
                        int code=(resp[6]&255)|((resp[7]&255)<<8);
                        add("MTP declaredLength="+declared+" type=0x"+Integer.toHexString(type)+" code=0x"+Integer.toHexString(code));
                    } else {
                        add("MTP header chưa đủ; chưa thể kết luận mã phản hồi.");
                    }
                } else {
                    add("OUT thất bại; không đọc response và không thử DTPT.");
                }
            } catch(Exception e){add("MTP diagnostic exception: "+e.getClass().getSimpleName()+": "+e.getMessage());}
            finally {if(claimed)add("Release Interface 0: "+c.releaseInterface(mtp));c.close();add("Đã đóng USB; không ghi flash.");}
        }).start();
    }
    private static String toHex(byte[] b,int n){
        StringBuilder s=new StringBuilder();
        for(int i=0;i<n;i++){if(i>0)s.append(' ');s.append(String.format(java.util.Locale.US,"%02X",b[i]&255));}
        return s.toString();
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
