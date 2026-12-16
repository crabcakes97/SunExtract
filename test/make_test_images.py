#!/usr/bin/env python3
"""Build IMAGEWTY test images for the SunExtract parser tests.

- plain-v3.img:  v3 layout (header_version 0x300), plaintext.
- enc-v1.img:    v1 layout (header_version 0x100), RC6-encrypted
  (header key 0x00*31+'i', fileheaders key 0x01*31+'m',
   content key 0x02*31+'g'), matching awimage's scheme.
- split-v3.img:  v3 with a 3-part split file (big.fex x3) + its
  Vbig.fex add32 checksum over the concatenation, a sparse
  partition (system.fex), and a small boot.fex.
- sparse.img:    standalone Android sparse image (same bytes as
  split-v3's system.fex payload) for direct unsparse tests.
- corrupt-v3.img: v3 where one entry's data range runs past EOF.

demo-v3.img / demo-v4.img are copied from SunFlasher's testdata
(imagewty-tool synthetic demos) — not rebuilt here.

RC6 here is a from-spec implementation, self-checked against the
standard RC6-32/20/16 zero-key test vector before use.
"""
import os
import struct
import zlib

ROOT = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(ROOT, "testdata")

M32 = 0xFFFFFFFF
P32 = 0xB7E15163
Q32 = 0x9E3779B9
R = 20


def rotl(x, n):
    n &= 31
    return ((x << n) | (x >> (32 - n))) & M32


def expand_key(key: bytes):
    c = max(1, (len(key) + 3) // 4)
    L = [0] * c
    for i, b in enumerate(key):
        L[i // 4] |= b << (8 * (i % 4))
    t = 2 * R + 4
    S = [0] * t
    S[0] = P32
    for i in range(1, t):
        S[i] = (S[i - 1] + Q32) & M32
    a = b = i = j = 0
    for _ in range(3 * max(t, c)):
        a = S[i] = rotl((S[i] + a + b) & M32, 3)
        b = L[j] = rotl((L[j] + a + b) & M32, (a + b) & 31)
        i = (i + 1) % t
        j = (j + 1) % c
    return S


def encrypt_block(S, block: bytes) -> bytes:
    A, B, C, D = struct.unpack("<4I", block)
    B = (B + S[0]) & M32
    D = (D + S[1]) & M32
    for i in range(1, R + 1):
        t = rotl((B * (2 * B + 1)) & M32, 5)
        u = rotl((D * (2 * D + 1)) & M32, 5)
        A = (rotl(A ^ t, u & 31) + S[2 * i]) & M32
        C = (rotl(C ^ u, t & 31) + S[2 * i + 1]) & M32
        A, B, C, D = B, C, D, A
    A = (A + S[2 * R + 2]) & M32
    C = (C + S[2 * R + 3]) & M32
    return struct.pack("<4I", A, B, C, D)


def rc6_encrypt(key: bytes, data: bytes) -> bytes:
    S = expand_key(key)
    out = bytearray()
    for off in range(0, len(data) - (len(data) % 16), 16):
        out += encrypt_block(S, data[off:off + 16])
    out += data[len(out):]
    return bytes(out)


def self_check():
    # RC6-32/20/16, zero key, zero plaintext.
    ct = rc6_encrypt(bytes(16), bytes(16))
    assert ct.hex() == "8fc3a53656b1f778c129df4e9848a41e", ct.hex()
    print("RC6 self-check ok")


def pad512(n):
    return (n + 511) & ~511


def add32(data: bytes) -> int:
    pad = (-len(data)) % 4
    data = data + b"\0" * pad
    s = 0
    for i in range(0, len(data), 4):
        s = (s + struct.unpack_from("<I", data, i)[0]) & M32
    return s


FILES = [
    ("boot.fex", "BOOT", b"ANDROID!" + bytes(range(256)) * 8 + b"fake-boot-image-tail"),
    ("u-boot.fex", "UBOOT", b"\x00\x01\x02\x03" * 1000),
    ("sys_config.fex", "CFG", b"[target]\nboot_clock = 1008\n" * 10),
    ("empty.fex", "EMPTY", b""),
]


def build_v3(path, files):
    num = len(files)
    data_off = 1024 * (num + 1)
    headers = bytearray()
    datas = bytearray()
    off = data_off
    for name, mtype, content in files:
        stored = pad512(len(content)) if content else 0
        fh = bytearray(1024)
        struct.pack_into("<I", fh, 0, len(name))
        struct.pack_into("<I", fh, 4, 1024)
        fh[8:8 + len(mtype)] = mtype.encode()
        fh[16:16 + 4] = b"SUBT"
        fh[36:36 + len(name)] = name.encode()
        struct.pack_into("<I", fh, 292, stored)
        struct.pack_into("<I", fh, 300, len(content))
        struct.pack_into("<I", fh, 308, off)
        headers += fh
        datas += content + bytes(stored - len(content))
        off += stored
    total = off
    gh = bytearray(1024)
    gh[0:8] = b"IMAGEWTY"
    struct.pack_into("<I", gh, 8, 0x300)     # header_version
    struct.pack_into("<I", gh, 12, 96)       # header_size
    struct.pack_into("<I", gh, 16, 0x40000000)  # base_ram
    struct.pack_into("<I", gh, 20, 0x100234)    # format_version
    struct.pack_into("<I", gh, 24, total)       # total_image_size
    struct.pack_into("<I", gh, 28, 1024)        # header_size_aligned
    struct.pack_into("<I", gh, 32, 1024)        # file_header_length
    struct.pack_into("<I", gh, 36, 0xEFE8)      # usb pid
    struct.pack_into("<I", gh, 40, 0x1F3A)      # usb vid
    struct.pack_into("<I", gh, 44, 0x1855)      # hardware id
    struct.pack_into("<I", gh, 48, 0x1234)      # firmware id
    struct.pack_into("<I", gh, 60, num)         # num_files
    with open(path, "wb") as f:
        f.write(gh + headers + datas)
    print(f"wrote {path} ({total} bytes)")


def build_v1_encrypted(path, files):
    num = len(files)
    data_off = 1024 * (num + 1)
    headers = bytearray()
    datas = bytearray()
    off = data_off
    for name, mtype, content in files:
        stored = pad512(len(content)) if content else 0
        fh = bytearray(1024)
        struct.pack_into("<I", fh, 0, len(name))
        struct.pack_into("<I", fh, 4, 1024)
        fh[8:8 + len(mtype)] = mtype.encode()
        fh[16:16 + 4] = b"SUBT"
        struct.pack_into("<I", fh, 36, stored)          # stored_length (v1)
        struct.pack_into("<I", fh, 40, len(content))     # original_length (v1)
        struct.pack_into("<I", fh, 44, off)              # offset (v1)
        fh[52:52 + len(name)] = name.encode()           # filename (v1)
        headers += fh
        datas += content + bytes(stored - len(content))
        off += stored
    total = off
    gh = bytearray(1024)
    gh[0:8] = b"IMAGEWTY"
    struct.pack_into("<I", gh, 8, 0x100)     # header_version v1
    struct.pack_into("<I", gh, 12, 80)
    struct.pack_into("<I", gh, 16, 0x40000000)
    struct.pack_into("<I", gh, 20, 0x100234)
    struct.pack_into("<I", gh, 24, total)
    struct.pack_into("<I", gh, 28, 1024)
    struct.pack_into("<I", gh, 32, 0xEFE8)   # pid (v1 offset)
    struct.pack_into("<I", gh, 36, 0x1F3A)   # vid (v1 offset)
    struct.pack_into("<I", gh, 40, 0x1855)   # hardware id (v1 offset)
    struct.pack_into("<I", gh, 44, 0x1234)   # firmware id (v1 offset)
    struct.pack_into("<I", gh, 56, num)      # num_files (v1 offset)

    key_h = bytes(31) + b"i"
    key_f = bytes([1] * 31) + b"m"
    key_c = bytes([2] * 31) + b"g"
    enc_gh = rc6_encrypt(key_h, bytes(gh))
    enc_headers = rc6_encrypt(key_f, bytes(headers))
    # contents encrypted per file over its stored slot
    enc_datas = bytearray()
    pos = 0
    for name, mtype, content in files:
        stored = pad512(len(content)) if content else 0
        slot = bytes(datas[pos:pos + stored])
        enc_datas += rc6_encrypt(key_c, slot)
        pos += stored
    with open(path, "wb") as f:
        f.write(enc_gh + enc_headers + enc_datas)
    print(f"wrote {path} ({total} bytes, encrypted)")


def build_sparse():
    """Android sparse image: RAW(2 blk) + FILL(1 blk) + DONT_CARE(1 blk)
    + CRC32 chunk. Returns (sparse_bytes, raw_bytes)."""
    blk = 4096
    raw_data = bytes((i * 7 + 1) % 256 for i in range(blk * 2))
    fill_val = 0xAABBCCDD
    fill_data = struct.pack("<I", fill_val) * (blk // 4)
    zero_data = bytes(blk)
    expanded = raw_data + fill_data + zero_data
    crc = zlib.crc32(expanded) & M32

    out = bytearray()
    # header: magic, major, minor, file_hdr_sz, chunk_hdr_sz,
    # blk_sz, total_blks, total_chunks, image_checksum
    out += struct.pack("<IHHHHIIII", 0xED26FF3A, 1, 0, 28, 12, blk, 4, 4, crc)
    # RAW chunk: 2 blocks
    out += struct.pack("<HHII", 0xCAC1, 0, 2, 12 + len(raw_data))
    out += raw_data
    # FILL chunk: 1 block
    out += struct.pack("<HHII", 0xCAC2, 0, 1, 12 + 4)
    out += struct.pack("<I", fill_val)
    # DONT_CARE chunk: 1 block
    out += struct.pack("<HHII", 0xCAC3, 0, 1, 12)
    # CRC32 chunk
    out += struct.pack("<HHII", 0xCAC4, 0, 0, 12 + 4)
    out += struct.pack("<I", crc)
    return bytes(out), expanded


def build_split(path):
    part1 = b"BIG-PART-1:" + bytes(range(256)) * 4          # 1036 bytes
    part2 = b"BIG-PART-2:" + b"\xAB" * 2000                  # 2011 bytes
    part3 = b"BIG-PART-3:" + bytes(range(255, -1, -1)) * 2   # 523 bytes
    big = part1 + part2 + part3
    sparse_bytes, raw_bytes = build_sparse()
    boot = b"ANDROID!" + b"\x00" * 100 + b"boot-tail"
    files = [
        ("big.fex", "PART", part1),
        ("big.fex", "PART", part2),
        ("big.fex", "PART", part3),
        ("Vbig.fex", "VERIFY", struct.pack("<I", add32(big))),
        ("system.fex", "PART", sparse_bytes),
        ("boot.fex", "BOOT", boot),
    ]
    build_v3(path, files)
    return big, raw_bytes, boot


def build_corrupt(path):
    files = [
        ("good.fex", "BOOT", b"good-data" * 10),
        ("bad.fex", "BOOT", b"bad-data" * 10),
    ]
    build_v3(path, files)
    # Corrupt bad.fex's offset (entry 1, v3 offset field @ header+308)
    with open(path, "r+b") as f:
        f.seek(1024 + 1024 + 308)
        f.write(struct.pack("<I", 0x7FFFFFF0))
    print(f"corrupted bad.fex offset in {path}")


def main():
    os.makedirs(OUT, exist_ok=True)
    self_check()
    build_v3(os.path.join(OUT, "plain-v3.img"), FILES)
    build_v1_encrypted(os.path.join(OUT, "enc-v1.img"), FILES)
    for name, _, content in FILES:
        with open(os.path.join(OUT, f"expected-{name}"), "wb") as f:
            f.write(content)
    big, raw, boot = build_split(os.path.join(OUT, "split-v3.img"))
    with open(os.path.join(OUT, "expected-big.fex"), "wb") as f:
        f.write(big)
    with open(os.path.join(OUT, "expected-system.raw"), "wb") as f:
        f.write(raw)
    with open(os.path.join(OUT, "expected-boot2.fex"), "wb") as f:
        f.write(boot)
    sparse_bytes, _ = build_sparse()
    with open(os.path.join(OUT, "sparse.img"), "wb") as f:
        f.write(sparse_bytes)
    print("wrote sparse.img")
    build_corrupt(os.path.join(OUT, "corrupt-v3.img"))
    print("expected payloads written")


if __name__ == "__main__":
    main()
