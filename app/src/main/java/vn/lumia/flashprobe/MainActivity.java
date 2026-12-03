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
    private volatile boolean rm885LoaderVerified = false;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        usb = (UsbManager)getSystemService(Context.USB_SERVICE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(1);
        root.setPadding(18,18,18,18);
        TextView title = new TextView(this);
        title.setText("Lumia Flash Probe 1.3 — MTP STORAGE TEST");
        title.setTextSize(21);
        title.setPadding(0,0,0,12);
        root.addView(title);
        TextView note = new TextView(this);
        note.setText("DTPT/PPP decoder + DeviceReg GetStatus codec đã tích hợp. Hiện chưa khởi tạo DTPT trên WP8.1; không gửi lệnh USB/TCP, không ghi flash, không mở khóa.");
        note.setPadding(0,0,0,12);
        root.addView(note);
        Button flashRrkh = new Button(this);
        flashRrkh.setText("ĐỌC RRKH QUA NOKIA FLASH APP (CHỈ ĐỌC)");
        flashRrkh.setOnClickListener(v -> readNokiaFlashRrkh());
        root.addView(flashRrkh);
        Button edl = new Button(this);
        edl.setText("ĐỌC THÔNG TIN QUALCOMM / RRKH (CHỈ ĐỌC)");
        edl.setOnClickListener(v -> readQualcommRkh());
        root.addView(edl);
        Button boot = new Button(this);
        boot.setText("NẠP EMERGENCY LOADER RM-885 (DLOAD)");
        boot.setOnClickListener(v -> bootRm885EmergencyLoader());
        root.addView(boot);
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
        dtpt.setText("THỬ MTP GETDEVICEINFO (ĐỌC)");
        dtpt.setOnClickListener(v -> startDtptHandshake());
        root.addView(dtpt);
        Button openSession = new Button(this);
        openSession.setText("CHẠY KIỂM TRA MTP LIÊN TIẾP (STORAGE)");
        openSession.setOnClickListener(v -> testMtpOpenSession());
        root.addView(openSession);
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


    // Nokia Flash App only: VID 0421 PID 066E. Never send this packet to MTP PID 0661.
    // Implements WPInternals ReadParam("RRKH"): 11-byte NOKXFR request, parameter at offset 7.
    private void readNokiaFlashRrkh() {
        UsbDevice target=null; UsbInterface intf=null; UsbEndpoint in=null,out=null;
        for (UsbDevice d : usb.getDeviceList().values()) {
            if (d.getVendorId()!=0x0421 || d.getProductId()!=0x066E) continue;
            for (int i=0;i<d.getInterfaceCount();i++) {
                UsbInterface x=d.getInterface(i); UsbEndpoint ei=null,eo=null;
                for (int j=0;j<x.getEndpointCount();j++) {
                    UsbEndpoint e=x.getEndpoint(j);
                    if (e.getType()!=UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
                    if (e.getDirection()==UsbConstants.USB_DIR_IN) ei=e; else eo=e;
                }
                if (ei!=null && eo!=null) { target=d; intf=x; in=ei; out=eo; break; }
            }
            if (target!=null) break;
        }
        if (target==null) {
            add("Không thấy Nokia Flash App 0421:066E. Máy đang ở MTP 0421:0661 thì app KHÔNG gửi lệnh nào.");
            add("Chỉ tiếp tục khi Lumia hiện màn hình tia sét + bánh răng (Flash mode).");
            return;
        }
        if (!usb.hasPermission(target)) {
            add("Chưa có quyền USB cho Flash App. Bấm Quét thiết bị USB để cấp quyền, rồi bấm đọc RRKH.");
            return;
        }
        final UsbDevice dev=target; final UsbInterface iface=intf;
        final UsbEndpoint epIn=in,epOut=out;
        new Thread(() -> {
            UsbDeviceConnection c=usb.openDevice(dev);
            if (c==null) { add("Không mở được Nokia Flash App."); return; }
            boolean claimed=false;
            try {
                claimed=c.claimInterface(iface,true);
                if (!claimed) { add("Không claim được Flash App interface; không gửi lệnh."); return; }
                // First identify the active app with the documented read-only NOKV query.
                byte[] infoReq={'N','O','K','V'};
                int sent=c.bulkTransfer(epOut,infoReq,infoReq.length,2000);
                if (sent!=4) { add("Flash App NOKV handshake thất bại; dừng, chưa hỏi RRKH."); return; }
                byte[] info=readNokiaBulk(c,epIn,64,2500);
                if (info==null || info.length<11 || info[0]!='N' || info[1]!='O' || info[2]!='K' || info[3]!='V') {
                    add("Phản hồi không phải Nokia Flash App hợp lệ; dừng, không gửi RRKH.");
                    return;
                }
                add("Đã xác nhận Nokia Flash App. App type="+(info[5]&255)+", protocol="+(info[6]&255)+"."+(info[7]&255));
                byte[] req=new byte[11];
                byte[] header={'N','O','K','X','F','R'};
                System.arraycopy(header,0,req,0,header.length);
                byte[] param={'R','R','K','H'};
                System.arraycopy(param,0,req,7,param.length);
                sent=c.bulkTransfer(epOut,req,req.length,2000);
                if (sent!=req.length) { add("Gửi NOKXFR RRKH không đủ 11 byte; dừng."); return; }
                byte[] response=readNokiaBulk(c,epIn,128,3000);
                if (response==null || response.length<17) { add("Không nhận được phản hồi RRKH hợp lệ."); return; }
                int n=response[16]&255;
                if (n==0 || n>response.length-17) { add("Độ dài RRKH không hợp lệ: "+n); return; }
                byte[] hash=Arrays.copyOfRange(response,17,17+n);
                add("RRKH ("+n+" byte): "+toHex(hash,n));
                reportRm885LoaderMatch(hash);
                add("Chỉ đọc RRKH. Không ghi flash, không đổi bootloader.");
            } catch(Exception e) { add("Flash App: "+e.getClass().getSimpleName()+": "+e.getMessage()); }
            finally { if(claimed) c.releaseInterface(iface); c.close(); }
        }).start();
    }

    private static byte[] readNokiaBulk(UsbDeviceConnection c,UsbEndpoint ep,int max,int timeout) {
        byte[] buf=new byte[max];
        int n=c.bulkTransfer(ep,buf,buf.length,timeout);
        if(n<=0) return null;
        return Arrays.copyOf(buf,n);
    }

    // RM-885 emergency programmer stage: upload signed FAST8930 image to RAM, then jump.
    // This boots the RAM programmer only; it does not write eMMC or unlock partitions.
    private void bootRm885EmergencyLoader() {
        if (!rm885LoaderVerified) {
            add("DỪNG: phải đọc RRKH và xác nhận khớp loader RM-885 trước. Chưa gửi lệnh nạp.");
            return;
        }
        new Thread(() -> {
            UsbDevice target=null; UsbInterface intf=null; UsbEndpoint in=null,out=null;
            for (UsbDevice d : usb.getDeviceList().values()) {
                if (d.getVendorId()!=0x05C6 || (d.getProductId()!=0x9008 && d.getProductId()!=0x900E)) continue;
                for(int i=0;i<d.getInterfaceCount();i++) {
                    UsbInterface x=d.getInterface(i); UsbEndpoint ei=null,eo=null;
                    for(int j=0;j<x.getEndpointCount();j++) {
                        UsbEndpoint e=x.getEndpoint(j);
                        if(e.getType()==UsbConstants.USB_ENDPOINT_XFER_BULK) {
                            if(e.getDirection()==UsbConstants.USB_DIR_IN) ei=e; else eo=e;
                        }
                    }
                    if(ei!=null && eo!=null) { target=d; intf=x; in=ei; out=eo; break; }
                }
                if(target!=null) break;
            }
            if(target==null) { add("Không thấy Qualcomm DLOAD 05C6:9008/900E. Đưa Lumia vào emergency/flash mode rồi thử lại."); return; }
            if(!usb.hasPermission(target)) { add("Chưa cấp quyền USB Qualcomm. Bấm Quét USB, cấp quyền, rồi chạy lại."); return; }
            UsbDeviceConnection connection=usb.openDevice(target);
            if(connection==null) { add("Không mở được Qualcomm USB."); return; }
            final UsbInterface iface=intf;
            try {
                if(!connection.claimInterface(iface,true)) { add("Không claim được Qualcomm interface."); return; }
                EmergencyHexImage image;
                try(java.io.InputStream stream=getAssets().open("FAST8930_RM885.hex")) { image=EmergencyHexImage.parse(stream); }
                add("FAST8930 RM-885: "+image.data.length+" byte; RAM=0x"+Long.toHexString(image.baseAddress)+", entry=0x"+Long.toHexString(image.entryAddress));
                QualcommArmprgTransport transport=new QualcommArmprgTransport(connection,in,out);
                add("DLOAD ping..."); transport.dloadPing();
                add("ACK. Đang nạp emergency loader vào RAM...");
                transport.dloadUploadToMemory(image.baseAddress,image.data);
                add("Nạp RAM xong. Đang nhảy vào entry point...");
                transport.dloadStartBootloader(image.entryAddress);
                add("Đã gửi lệnh start. Chưa ghi eMMC, chưa unlock.");
            } catch(Exception e) { add("NẠP LOADER LỖI: "+e.getClass().getSimpleName()+": "+e.getMessage()); }
            finally { try { connection.releaseInterface(iface); } catch(Exception ignored) {} connection.close(); }
        }).start();
    }
    // Lumia Spec-A Qualcomm legacy DLOAD path (not Sahara/Firehose).
    // This read-only method uses the same framed DLOAD transport as the ARMPRG path.
    private void readQualcommRkh() {
        new Thread(() -> {
            UsbDevice target=null; UsbInterface intf=null; UsbEndpoint in=null,out=null;
            for (UsbDevice d : usb.getDeviceList().values()) {
                if (d.getVendorId()!=0x05C6 || (d.getProductId()!=0x9008 && d.getProductId()!=0x900E)) continue;
                for(int i=0;i<d.getInterfaceCount();i++) {
                    UsbInterface x=d.getInterface(i); UsbEndpoint ei=null,eo=null;
                    for(int j=0;j<x.getEndpointCount();j++) {
                        UsbEndpoint e=x.getEndpoint(j);
                        if(e.getType()==UsbConstants.USB_ENDPOINT_XFER_BULK) {
                            if(e.getDirection()==UsbConstants.USB_DIR_IN) ei=e; else eo=e;
                        }
                    }
                    if(ei!=null && eo!=null) { target=d; intf=x; in=ei; out=eo; break; }
                }
                if(target!=null) break;
            }
            if(target==null) { add("Chưa thấy Qualcomm DLOAD 05C6:9008/900E."); return; }
            if(!usb.hasPermission(target)) { add("Chưa cấp quyền USB Qualcomm. Quét USB và cấp quyền một lần."); return; }
            UsbDeviceConnection connection=usb.openDevice(target);
            if(connection==null) { add("Không mở được Qualcomm USB."); return; }
            final UsbInterface iface=intf;
            try {
                if(!connection.claimInterface(iface,true)) { add("Không claim được giao diện Qualcomm."); return; }
                byte[] ping=QualcommSpecAProtocol.encodeDloadFrame(QualcommSpecAProtocol.buildDloadPing());
                if(connection.bulkTransfer(out,ping,ping.length,2000)!=ping.length) { add("DLOAD ping không gửi đủ dữ liệu."); return; }
                byte[] pingResponse=readDloadResponse(connection,in);
                if(pingResponse==null || pingResponse.length!=1 || pingResponse[0]!=0x02) {
                    add("Thiết bị không xác nhận Qualcomm DLOAD; dừng."); return;
                }
                byte[] request=QualcommSpecAProtocol.encodeDloadFrame(QualcommSpecAProtocol.buildDloadReadRrkh());
                if(connection.bulkTransfer(out,request,request.length,2000)!=request.length) { add("DLOAD RRKH request không gửi đủ dữ liệu."); return; }
                byte[] response=readDloadResponse(connection,in);
                byte[] rrkh=QualcommSpecAProtocol.parseDloadRrkh(response);
                add("Qualcomm DLOAD RRKH: "+toHex(rrkh,rrkh.length));
                reportRm885LoaderMatch(rrkh);
                add("Đã dùng giao thức DLOAD Spec-A, không phải Sahara/Firehose.");
            } catch(Exception e) { add("DLOAD: "+e.getClass().getSimpleName()+": "+e.getMessage()); }
            finally { connection.releaseInterface(iface); connection.close(); }
        }).start();
    }

    private static byte[] readDloadResponse(UsbDeviceConnection connection, UsbEndpoint endpoint) {
        java.io.ByteArrayOutputStream raw=new java.io.ByteArrayOutputStream();
        for(int attempt=0;attempt<8;attempt++) {
            byte[] chunk=new byte[0x4000];
            int n=connection.bulkTransfer(endpoint,chunk,chunk.length,2000);
            if(n<=0) return null;
            raw.write(chunk,0,n);
            byte[] bytes=raw.toByteArray();
            try { return QualcommSpecAProtocol.decodeDloadFrame(bytes); }
            catch(IllegalArgumentException incompleteOrBadFrame) {
                // Keep collecting only while the HDLC closing flag has not arrived.
                int flags=0; for(byte b:bytes) if((b&255)==0x7E) flags++;
                if(flags>=2) throw incompleteOrBadFrame;
            }
        }
        return null;
    }

    private static byte[] readBulkExact(UsbDeviceConnection c,UsbEndpoint ep,int wanted,int timeout) {
        byte[] result=new byte[wanted]; int pos=0;
        while(pos<wanted) {
            byte[] chunk=new byte[Math.min(4096,wanted-pos)];
            int n=c.bulkTransfer(ep,chunk,chunk.length,timeout);
            if(n<=0) return null;
            System.arraycopy(chunk,0,result,pos,n); pos+=n;
        }
        return result;
    }
    private static long le32(byte[] b,int p) {
        return (b[p]&255L)|((b[p+1]&255L)<<8)|((b[p+2]&255L)<<16)|((b[p+3]&255L)<<24);
    }
    private static void put32(byte[] b,int p,long v) {
        b[p]=(byte)v; b[p+1]=(byte)(v>>>8); b[p+2]=(byte)(v>>>16); b[p+3]=(byte)(v>>>24);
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


    // MTP diagnostic: query GetDeviceInfo before opening a session.
    // No DTPT, no flash writes.
    private void startDtptHandshake() {
        UsbDevice d=findLumia();
        if(d==null || !usb.hasPermission(d)){add("Không thấy Lumia hoặc chưa cấp quyền USB.");return;}
        if(d.getInterfaceCount()<1){add("Thiếu Interface 0.");return;}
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
        add("MTP TEST: GetDeviceInfo trước OpenSession; KHÔNG gửi DTPT.");
        new Thread(() -> {
            UsbDeviceConnection c=usb.openDevice(d);
            if(c==null){add("openDevice thất bại.");return;}
            boolean claimed=false;
            try {
                claimed=c.claimInterface(mtp,true);
                add("CLAIM Interface 0: "+claimed);
                if(!claimed)return;
                add("MTP Bulk IN=0x"+Integer.toHexString(fi.getAddress())+" OUT=0x"+Integer.toHexString(fo.getAddress()));
                byte[] cmd={12,0,0,0,1,0,1,16,0,0,0,0};
                int w=c.bulkTransfer(fo,cmd,cmd.length,2500);
                add("MTP GetDeviceInfo OUT="+w+"/12");
                if(w==12){
                    byte[] resp=new byte[512];
                    int n=c.bulkTransfer(fi,resp,resp.length,5000);
                    add("MTP GetDeviceInfo IN="+n+(n>0?" raw="+toHex(resp,n):""));
                    if(n>=12){
                        long len=(resp[0]&255L)|((resp[1]&255L)<<8)|((resp[2]&255L)<<16)|((resp[3]&255L)<<24);
                        int type=(resp[4]&255)|((resp[5]&255)<<8);
                        int code=(resp[6]&255)|((resp[7]&255)<<8);
                        long tx=(resp[8]&255L)|((resp[9]&255L)<<8)|((resp[10]&255L)<<16)|((resp[11]&255L)<<24);
                        add("MTP header length="+len+" type=0x"+Integer.toHexString(type)+" code=0x"+Integer.toHexString(code)+" tx="+tx);
                        if(len==n && type==2 && code==0x1001) parseMtpDeviceInfo(resp,n);
                        else add("Header không khớp GetDeviceInfo Data; bỏ qua giải mã dataset.");
                        add("Chỉ đọc thông tin thiết bị; chưa mở session, chưa gửi DTPT.");
                    } else add("Không đủ header MTP; cần kiểm tra USB transport.");
                } else add("Không gửi đủ lệnh GetDeviceInfo; dừng an toàn.");
            } catch(Exception e){add("MTP diagnostic exception: "+e.getClass().getSimpleName()+": "+e.getMessage());}
            finally {if(claimed)add("Release Interface 0: "+c.releaseInterface(mtp));c.close();add("Đã đóng USB; không ghi flash.");}
        }).start();
    }
    // Bounded MTP OpenSession test only; no DTPT or flash operations.
    private void testMtpOpenSession() {
        UsbDevice d=findLumia();
        if(d==null || !usb.hasPermission(d)){add("Không thấy Lumia hoặc chưa cấp quyền USB.");return;}
        if(d.getInterfaceCount()<1){add("Thiếu Interface 0.");return;}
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
        add("MTP Storage test: OpenSession -> GetStorageIDs -> CloseSession.");
        new Thread(() -> {
            UsbDeviceConnection c=usb.openDevice(d);
            if(c==null){add("openDevice thất bại.");return;}
            boolean claimed=false;
            try {
                claimed=c.claimInterface(mtp,true);
                add("CLAIM Interface 0: "+claimed);
                if(!claimed)return;
                boolean session=false;
                byte[] open={16,0,0,0,1,0,2,16,0,0,0,0,1,0,0,0};
                int w=c.bulkTransfer(fo,open,open.length,3000);
                add("OpenSession OUT="+w+"/16");
                if(w==16){
                    byte[] resp=new byte[512]; int n=c.bulkTransfer(fi,resp,resp.length,5000);
                    add("OpenSession IN="+n+(n>0?" raw="+toHex(resp,n):""));
                    if(n>=12 && u32(resp,0)==n && u16(resp,4)==3 && u16(resp,6)==0x2001 && u32(resp,8)==0){
                        session=true; add("MTP SESSION OK.");
                    } else add("OpenSession chưa được xác nhận; dừng lệnh tiếp theo.");
                }
                if(session){
                    byte[] getIds={12,0,0,0,1,0,4,16,1,0,0,0};
                    int sw=c.bulkTransfer(fo,getIds,getIds.length,3000);
                    add("GetStorageIDs OUT="+sw+"/12");
                    if(sw==12){
                        byte[] data=new byte[512]; int dn=c.bulkTransfer(fi,data,data.length,5000);
                        add("GetStorageIDs DATA IN="+dn+(dn>0?" raw="+toHex(data,dn):""));
                        if(dn>=16 && u32(data,0)==dn && u16(data,4)==2 && u16(data,6)==0x1004 && u32(data,8)==1){
                            long count=u32(data,12);
                            if(count<=32 && 16+count*4<=dn){
                                add("Số vùng lưu trữ="+count);
                                for(int k=0;k<count;k++) add("StorageID["+k+"]=0x"+Long.toHexString(u32(data,16+k*4)));
                            } else add("StorageIDs count không hợp lệ hoặc gói chưa đủ.");
                        } else add("Data container không khớp GetStorageIDs.");
                        byte[] ack=new byte[64]; int an=c.bulkTransfer(fi,ack,ack.length,5000);
                        add("GetStorageIDs RESPONSE IN="+an+(an>0?" raw="+toHex(ack,an):""));
                        if(an>=12 && u32(ack,0)==an && u16(ack,4)==3 && u16(ack,6)==0x2001 && u32(ack,8)==1)
                            add("GetStorageIDs: OK.");
                        else add("GetStorageIDs chưa xác nhận OK.");
                    } else add("Không gửi đủ GetStorageIDs.");
                    byte[] close={12,0,0,0,1,0,3,16,2,0,0,0};
                    int cw=c.bulkTransfer(fo,close,close.length,3000);
                    add("CloseSession OUT="+cw+"/12");
                    if(cw==12){
                        byte[] cr=new byte[64]; int cn=c.bulkTransfer(fi,cr,cr.length,5000);
                        add("CloseSession IN="+cn+(cn>0?" raw="+toHex(cr,cn):""));
                        if(cn>=12 && u32(cr,0)==cn && u16(cr,4)==3 && u16(cr,6)==0x2001 && u32(cr,8)==2)
                            add("ĐÓNG SESSION OK.");
                        else add("Chưa xác nhận phản hồi CloseSession.");
                    }
                }
            } catch(Exception e){add("OpenSession exception: "+e.getClass().getSimpleName()+": "+e.getMessage());}
            finally {if(claimed)add("Release Interface 0: "+c.releaseInterface(mtp));c.close();add("Đóng USB; không ghi flash.");}
        }).start();
    }

    private static long u32(byte[] b,int p){return (b[p]&255L)|((b[p+1]&255L)<<8)|((b[p+2]&255L)<<16)|((b[p+3]&255L)<<24);}
    private static int u16(byte[] b,int p){return (b[p]&255)|((b[p+1]&255)<<8);}

    private void parseMtpDeviceInfo(byte[] b,int n) {
        try {
            MtpCursor p=new MtpCursor(b,12,n);
            int standard=p.u16();
            long vendor=p.u32();
            int version=p.u16();
            String extensions=p.string();
            int mode=p.u16();
            int[] ops=p.array16();
            int[] events=p.array16();
            int[] props=p.array16();
            int[] capture=p.array16();
            int[] playback=p.array16();
            String manufacturer=p.string();
            String model=p.string();
            String deviceVersion=p.string();
            String serial=p.string();
            add("=== MTP DEVICE INFO ĐÃ GIẢI MÃ ===");
            add("StandardVersion="+standard+" ("+(standard/100.0)+")");
            add("VendorExtensionID=0x"+Long.toHexString(vendor)+" MTPVersion="+version);
            add("Extensions: "+extensions);
            add("FunctionalMode="+mode);
            add("OperationsSupported ("+ops.length+"): "+codes(ops));
            add("EventsSupported ("+events.length+"): "+codes(events));
            add("DeviceProperties ("+props.length+"): "+codes(props));
            add("CaptureFormats ("+capture.length+"): "+codes(capture));
            add("PlaybackFormats ("+playback.length+"): "+codes(playback));
            add("Manufacturer: "+manufacturer);
            add("Model: "+model);
            add("DeviceVersion: "+deviceVersion);
            add("SerialNumber: "+serial);
            add("Dataset parsed bytes="+p.position()+"/"+n);
            add("=== HẾT DEVICE INFO ===");
        } catch(Exception e) {
            add("Giải mã DeviceInfo lỗi tại offset/dữ liệu: "+e.getMessage());
        }
    }
    private static String codes(int[] a) {
        StringBuilder s=new StringBuilder();
        for(int i=0;i<a.length;i++) {
            if(i>0)s.append(", ");
            s.append(String.format(java.util.Locale.US,"0x%04X",a[i]));
        }
        return s.toString();
    }
    private static final class MtpCursor {
        private final byte[] b; private final int end; private int p;
        MtpCursor(byte[] data,int start,int limit){b=data;p=start;end=Math.min(limit,data.length);}
        int position(){return p;}
        void need(int count){if(count<0||p+count>end)throw new IllegalArgumentException("offset "+p+", cần "+count+" byte, còn "+(end-p));}
        int u8(){need(1);return b[p++]&255;}
        int u16(){need(2);int v=(b[p]&255)|((b[p+1]&255)<<8);p+=2;return v;}
        long u32(){need(4);long v=(b[p]&255L)|((b[p+1]&255L)<<8)|((b[p+2]&255L)<<16)|((b[p+3]&255L)<<24);p+=4;return v;}
        String string(){
            int count=u8();
            if(count==0)return "";
            need(count*2);
            StringBuilder out=new StringBuilder();
            for(int i=0;i<count;i++){
                int ch=u16();
                if(ch!=0)out.append((char)ch);
            }
            return out.toString();
        }
        int[] array16(){
            long count=u32();
            if(count>2048)throw new IllegalArgumentException("array16 count quá lớn: "+count);
            need((int)count*2);
            int[] a=new int[(int)count];
            for(int i=0;i<a.length;i++)a[i]=u16();
            return a;
        }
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

    // Root certificate hash extracted from the RM-885 FAST8930 emergency HEX package.
    // A match only validates loader compatibility; it does not unlock or flash the phone.
    private static final String RM885_LOADER_ROOT_SHA256 =
        "26323c81cfbfd503f6c530f0ea1c2e7a34039581a56274f9fcc73e1b9e272887";

    private void reportRm885LoaderMatch(byte[] rrkh) {
        rm885LoaderVerified = false;
        if (rrkh == null || rrkh.length != 32) {
            add("KHÔNG THỂ ĐỐI CHIẾU: RRKH không đủ 32 byte.");
            return;
        }
        String actual = toHex(rrkh, rrkh.length).replace(" ", "").toLowerCase(java.util.Locale.US);
        if (RM885_LOADER_ROOT_SHA256.equals(actual)) {
            add("KHỚP ROOT HASH: FAST8930 RM-885 có chuỗi chứng thư cùng Root Key Hash với máy.");
            rm885LoaderVerified = true;
            add("Kết quả chỉ xác nhận chữ ký loader phù hợp; chưa chứng minh quy trình mở khóa RM-885.");
        } else {
            add("KHÔNG KHỚP ROOT HASH: tuyệt đối không nạp loader RM-885 này vào máy.");
            add("Root hash loader: " + RM885_LOADER_ROOT_SHA256);
            add("Root hash máy: " + actual);
        }
    }

}
