package vn.lumia.flashprobe;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/** Strict Intel HEX parser for the signed RM-885 emergency programmer. */
public final class EmergencyHexImage {
    public final long baseAddress;
    public final long entryAddress;
    public final byte[] data;

    private EmergencyHexImage(long base, long entry, byte[] bytes) {
        baseAddress=base; entryAddress=entry; data=bytes;
    }

    public static EmergencyHexImage parse(InputStream input) throws IOException {
        if(input==null) throw new IOException("missing Intel HEX asset");
        TreeMap<Long,Byte> memory=new TreeMap<>();
        long upper=0, entry=-1;
        boolean eof=false;
        BufferedReader reader=new BufferedReader(new InputStreamReader(input, StandardCharsets.US_ASCII));
        String line; int lineNo=0;
        while((line=reader.readLine())!=null) {
            lineNo++; line=line.trim();
            if(line.isEmpty()) continue;
            if(eof) throw new IOException("data after EOF at line "+lineNo);
            if(line.charAt(0)!=':' || (line.length()&1)==0) throw new IOException("bad Intel HEX line "+lineNo);
            byte[] record;
            try {
                record=new byte[(line.length()-1)/2];
                for(int i=0;i<record.length;i++) record[i]=(byte)Integer.parseInt(line.substring(1+i*2,3+i*2),16);
            } catch(RuntimeException ex) { throw new IOException("invalid hex at line "+lineNo,ex); }
            if(record.length<5 || (record[0]&255)!=record.length-5) throw new IOException("record length mismatch at line "+lineNo);
            int sum=0; for(byte b:record) sum=(sum+(b&255))&255;
            if(sum!=0) throw new IOException("checksum mismatch at line "+lineNo);
            int address=((record[1]&255)<<8)|(record[2]&255);
            int type=record[3]&255; int count=record[0]&255;
            if(type==0) {
                long start=upper+address;
                for(int i=0;i<count;i++) {
                    long at=start+i; Byte old=memory.put(at,record[4+i]);
                    if(old!=null && old.byteValue()!=record[4+i]) throw new IOException("conflicting overlap at 0x"+Long.toHexString(at));
                }
            } else if(type==1) {
                if(count!=0) throw new IOException("invalid EOF record");
                eof=true;
            } else if(type==4) {
                if(count!=2) throw new IOException("invalid extended linear address");
                upper=(((record[4]&255L)<<8)|(record[5]&255L))<<16;
            } else if(type==5) {
                if(count!=4) throw new IOException("invalid start linear address");
                entry=((record[4]&255L)<<24)|((record[5]&255L)<<16)|((record[6]&255L)<<8)|(record[7]&255L);
            }
        }
        if(!eof || memory.isEmpty() || entry<0) throw new IOException("HEX missing EOF, data, or start address");
        long base=memory.firstKey(), end=memory.lastKey();
        if(end-base+1>2*1024*1024) throw new IOException("image exceeds 2 MiB safety limit");
        if(memory.size()!=end-base+1) throw new IOException("image has address gaps; refusing guessed fill bytes");
        if(entry<base || entry>end) throw new IOException("entry point is outside loaded image");
        byte[] image=new byte[(int)(end-base+1)];
        for(Map.Entry<Long,Byte> item:memory.entrySet()) image[(int)(item.getKey()-base)]=item.getValue();
        return new EmergencyHexImage(base,entry,image);
    }
}
