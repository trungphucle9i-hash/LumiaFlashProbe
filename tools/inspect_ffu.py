#!/usr/bin/env python3
"""Read-only FFU preflight for legacy Lumia FFU v1 images."""
import argparse
import hashlib
import json
import os
import struct
import sys

SECTOR = 512

def u16(b, o): return struct.unpack_from("<H", b, o)[0]
def u32(b, o): return struct.unpack_from("<I", b, o)[0]
def u64(b, o): return struct.unpack_from("<Q", b, o)[0]
def round_chunks(n, chunk): return ((n + chunk - 1) // chunk) * chunk
def sha256(b): return hashlib.sha256(b).hexdigest()

class Ffu:
    def __init__(self, path):
        self.path = path
        self.fp = open(path, "rb")
        self.file_size = os.path.getsize(path)
        short = self.fp.read(0x20)
        if len(short) != 0x20 or short[4:16] != b"SignedImage ":
            raise ValueError("Not a supported FFU: SignedImage signature missing")
        sec_size = u32(short, 0)
        chunk_kib = u32(short, 0x10)
        catalog_size = u32(short, 0x18)
        hash_size = u32(short, 0x1c)
        self.chunk_size = chunk_kib * 1024
        if self.chunk_size < SECTOR or self.chunk_size % SECTOR:
            raise ValueError("Invalid FFU chunk size")
        self.security_len = round_chunks(sec_size + catalog_size + hash_size, self.chunk_size)
        self.fp.seek(self.security_len)
        ih = self.fp.read(0x1c)
        if len(ih) != 0x1c or ih[4:15] != b"ImageFlash ":
            raise ValueError("ImageFlash header missing")
        image_header_size = u32(ih, 0)
        manifest_size = u32(ih, 0x10)
        self.image_len = round_chunks(image_header_size + manifest_size, self.chunk_size)
        self.fp.seek(self.security_len + self.image_len)
        sh = self.fp.read(248)
        if len(sh) != 248:
            raise ValueError("Store header truncated")
        self.platform = sh[0x0c:0x0c+192].split(b"\x00",1)[0].decode("ascii","replace").strip()
        write_count = u32(sh, 208)
        write_len = u32(sh, 212)
        validate_len = u32(sh, 220)
        if 248 + write_len + validate_len > self.file_size:
            raise ValueError("Implausible FFU descriptor lengths")
        self.store_len = round_chunks(248 + write_len + validate_len, self.chunk_size)
        self.header_len = self.security_len + self.image_len + self.store_len
        self.fp.seek(self.security_len + self.image_len)
        store = self.fp.read(self.store_len)
        if len(store) != self.store_len:
            raise ValueError("Store header truncated")
        pos = 248 + validate_len
        self.chunk_map = {}
        ffu_chunk = 0
        highest = -1
        for _ in range(write_count):
            if pos + 8 > len(store): raise ValueError("Write descriptor outside store header")
            locations = u32(store, pos)
            chunk_count = u32(store, pos+4)
            if locations > 4096 or chunk_count > 0x100000:
                raise ValueError("Implausible write descriptor")
            if pos + 8 + locations*8 > len(store): raise ValueError("Location descriptor truncated")
            for j in range(locations):
                method = u32(store, pos+8+j*8)
                chunk_index = u32(store, pos+12+j*8)
                if method == 0:
                    if chunk_index + chunk_count > 0x1000000:
                        raise ValueError("Chunk index out of range")
                    for k in range(chunk_count):
                        self.chunk_map[chunk_index+k] = ffu_chunk+k
                    highest = max(highest, chunk_index+chunk_count-1)
            pos += 8 + locations*8
            ffu_chunk += chunk_count
        self.total_chunks = ffu_chunk
        self.disk_chunk_count = highest + 1
        expected = self.header_len + self.total_chunks*self.chunk_size
        if expected != self.file_size:
            raise ValueError(f"FFU size mismatch: expected {expected}, got {self.file_size}")
        self.payload_offset = self.header_len

    def close(self): self.fp.close()

    def get_chunk(self, logical_chunk):
        payload_index = self.chunk_map.get(logical_chunk)
        if payload_index is None: return bytes(self.chunk_size)
        self.fp.seek(self.payload_offset + payload_index*self.chunk_size)
        data = self.fp.read(self.chunk_size)
        if len(data) != self.chunk_size: raise ValueError("FFU payload chunk truncated")
        return data

    def sectors(self, start, count):
        if start < 0 or count <= 0: raise ValueError("Invalid sector range")
        spc = self.chunk_size // SECTOR
        first = start // spc
        last = (start+count-1) // spc
        out = bytearray(count*SECTOR)
        outpos = 0
        for ci in range(first,last+1):
            chunk = self.get_chunk(ci)
            lo = (start % spc)*SECTOR if ci == first else 0
            hi = ((start+count-1) % spc + 1)*SECTOR if ci == last else self.chunk_size
            piece = chunk[lo:hi]
            out[outpos:outpos+len(piece)] = piece
            outpos += len(piece)
        if outpos != len(out): raise ValueError("Sector extraction length mismatch")
        return bytes(out)

    def gpt(self):
        buf = self.sectors(1, 0x21)
        off = buf.find(b"EFI PART")
        if off < 0: raise ValueError("GPT signature missing in FFU")
        count = u32(buf, off+0x50)
        entry_size = u32(buf, off+0x54)
        if count == 0 or entry_size < 128 or entry_size > 4096:
            raise ValueError("Invalid GPT entry dimensions")
        table_off = off + SECTOR
        table_len = count*entry_size
        if table_off+table_len > len(buf): raise ValueError("GPT entries exceed extracted GPT range")
        parts=[]
        for i in range(count):
            p=table_off+i*entry_size
            raw_name=buf[p+0x38:p+0x80]
            name=raw_name.decode("utf-16le","ignore").split("\x00",1)[0].strip()
            if not name: break
            first=u64(buf,p+0x20); last=u64(buf,p+0x28)
            parts.append({"name":name,"first_sector":first,"last_sector":last,"sectors":last-first+1,"bytes":(last-first+1)*SECTOR})
        return parts

def intel_hex_bytes(path):
    out=bytearray()
    eof=False
    for line_no,line in enumerate(open(path,encoding="ascii"),1):
        line=line.strip()
        if not line: continue
        if not line.startswith(":"): raise ValueError(f"Invalid Intel HEX line {line_no}")
        rec=bytes.fromhex(line[1:])
        if len(rec)<5 or rec[0]+5!=len(rec): raise ValueError(f"Bad Intel HEX record length at line {line_no}")
        if (sum(rec)&0xff)!=0: raise ValueError(f"Intel HEX checksum error at line {line_no}")
        typ=rec[3]
        if typ==0: out.extend(rec[4:4+rec[0]])
        elif typ==1: eof=True; break
    if not eof: raise ValueError("Intel HEX EOF record missing")
    return bytes(out)

def qualcomm_rkh(binary, start_offset=0):
    long_pat=bytes([0xD1,0xDC,0x4B,0x84,0x34,0x10,0xD7,0x73]+[0xFF]*12)
    long_mask=bytes([0]*8+[0xFF]*4+[0]*8) # 0xFF means wildcard in WPinternals FindPattern
    def masked_find(buf,pat,mask):
        for i in range(len(buf)-len(pat)+1):
            if all(mask[j]==0xFF or buf[i+j]==pat[j] for j in range(len(pat))): return i
        return -1
    off=0
    if binary[:4]==b"\x7fELF":
        raise ValueError("ELF loader not handled by this FFU preflight")
    # SBL1 uses the Qualcomm 8-byte codeword/magic followed by an
    # image-type field; do not mask-match the image-type bytes as 0xFF.
    # The MBN header-size field is at codeword offset + 0x14.
    marker = bytes([0xD1,0xDC,0x4B,0x84,0x34,0x10,0xD7,0x73])
    marker_off = binary.find(marker, start_offset)
    if marker_off >= 0:
        header=marker_off+0x14
        image_offset=u32(binary,header)
        if image_offset == 0: image_offset=marker_off+0x50
    else:
        header=off+8
        image_offset=u32(binary,header)
        if image_offset: pass
        else: image_offset=off+0x28
    image_address=u32(binary,header+4)
    signature_address=u32(binary,header+0x10)
    signature_size=u32(binary,header+0x14)
    certificates_address=u32(binary,header+0x18)
    certificates_size=u32(binary,header+0x1c)
    if image_address==0 or signature_size==0 or certificates_size==0:
        raise ValueError("Qualcomm signed-image header fields are empty")
    sig_off=signature_address-image_address+image_offset
    cert_off=certificates_address-image_address+image_offset
    if sig_off<0 or cert_off<0 or sig_off+signature_size>len(binary) or cert_off+certificates_size>len(binary):
        marker_offsets=[]
        scan_from=0
        while len(marker_offsets)<32:
            hit=binary.find(marker,scan_from)
            if hit<0: break
            marker_offsets.append(hit)
            scan_from=hit+1
        raise ValueError(
            "Qualcomm signature/certificate offsets outside image: "
            f"len={len(binary)} marker_off={marker_off if marker_off >= 0 else -1} "
            f"header={header} image_offset={image_offset} image_address=0x{image_address:x} "
            f"signature_address=0x{signature_address:x} signature_size={signature_size} "
            f"certificates_address=0x{certificates_address:x} certificates_size={certificates_size} "
            f"sig_off={sig_off} cert_off={cert_off} "
            f"head256={binary[:256].hex()} "
            f"marker_offsets={marker_offsets}"
        )
    certs=[]; last=0
    for i in range(max(0,len(binary)-6)):
        if u16(binary,i)==0x8230:
            length=(binary[i+2]<<8)|binary[i+3]
            if length<0 or u16(binary,i+4)!=0x8230: continue
            size=length+4
            if last==0 or last==i:
                if i+size>len(binary): break
                last=i+size; certs.append(binary[i:i+size])
            elif certs: break
    if not certs: raise ValueError("Qualcomm certificate chain not found")
    return {"root_key_hash":sha256(certs[-1]),"certificate_sizes":[len(x) for x in certs],
            "image_offset":image_offset,"signature_offset":sig_off,"signature_size":signature_size,
            "certificates_offset":cert_off,"certificates_size":certificates_size,
            "armprg_marker":("QHSUSB_ARMPRG".encode("utf-16le") in binary)}

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument("--ffu",required=True)
    ap.add_argument("--sbl3",required=True)
    ap.add_argument("--loader",required=True)
    ap.add_argument("--prg",required=True)
    args=ap.parse_args()
    f=Ffu(args.ffu)
    try:
        parts=f.gpt()
        by={p["name"].upper():p for p in parts}
        for required in ("SBL1","SBL2","SBL3","UEFI"):
            if required not in by: raise ValueError("Required GPT partition missing: "+required)
        sbl1=by["SBL1"]
        sbl1_bin=f.sectors(sbl1["first_sector"],sbl1["sectors"])
        try:
            sbl1_info=qualcomm_rkh(sbl1_bin, 0x2800)
        except ValueError as exc:
            marker=bytes([0xD1,0xDC,0x4B,0x84,0x34,0x10,0xD7,0x73])
            partition_scan=[]
            for part in parts:
                data=f.sectors(part["first_sector"],part["sectors"])
                hits=[]
                scan_from=0
                while len(hits)<16:
                    hit=data.find(marker,scan_from)
                    if hit<0: break
                    hits.append(hit)
                    scan_from=hit+1
                if hits:
                    partition_scan.append({
                        "name":part["name"],"first_sector":part["first_sector"],
                        "sectors":part["sectors"],"marker_offsets":hits,
                        "marker_samples":[data[i:i+64].hex() for i in hits[:4]]
                    })
            print(json.dumps({
                "ffu":os.path.basename(args.ffu),"platform_id":f.platform,
                "sbl1_partition":sbl1,"sbl1_head_4k":sbl1_bin[:4096].hex(),
                "partition_marker_scan":partition_scan,"sbl1_parse_error":str(exc)
            },indent=2))
            return
        loader=qualcomm_rkh(intel_hex_bytes(args.loader))
        prg=qualcomm_rkh(intel_hex_bytes(args.prg))
        sbl3_size=os.path.getsize(args.sbl3)
        result={
            "ffu":os.path.basename(args.ffu),"file_size":f.file_size,"platform_id":f.platform,
            "chunk_size":f.chunk_size,"total_chunks":f.total_chunks,
            "gpt_partition_count":len(parts),"partitions":parts,
            "sbl1_rkh":sbl1_info["root_key_hash"],
            "fast_loader":loader,"prg_loader":prg,
            "ffu_sbl1_matches_fast_loader":sbl1_info["root_key_hash"]==loader["root_key_hash"],
            "ffu_sbl1_matches_prg_loader":sbl1_info["root_key_hash"]==prg["root_key_hash"],
            "engineering_sbl3_bytes":sbl3_size,
            "gpt_sbl3_bytes":by["SBL3"]["bytes"],
            "engineering_sbl3_fits":sbl3_size<=by["SBL3"]["bytes"]
        }
        print(json.dumps(result,indent=2))
        if not result["ffu_sbl1_matches_fast_loader"] or not result["ffu_sbl1_matches_prg_loader"]:
            raise SystemExit("Root Key Hash mismatch: no flash plan generated")
        if not result["engineering_sbl3_fits"]:
            raise SystemExit("Engineering SBL3 exceeds GPT SBL3 partition")
    finally:
        f.close()

if __name__=="__main__":
    main()
