#!/usr/bin/env python3
"""Generate minimal stored RAR4/RAR5 test fixtures for the HTTPS Shield archive scanner.

All archives contain only STORE-method entries written by this script; no RAR
writer code or third-party archives are used. CRC-32 follows the standard
zlib CRC-32 (RAR4 header/file CRC and RAR5 block CRC).
"""
import io
import struct
import sys
import zipfile
import zlib

RAR4_MARKER = b"Rar!\x1a\x07\x00"
RAR5_MARKER = b"Rar!\x1a\x07\x01\x00"


def vint(value: int) -> bytes:
    out = bytearray()
    while True:
        b = value & 0x7f
        value >>= 7
        if value:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def rar4_header(htype: int, flags: int, body: bytes) -> bytes:
    size = 7 + len(body)
    payload = bytes([htype]) + struct.pack("<HH", flags, size) + body
    crc = zlib.crc32(payload) & 0xffff
    return struct.pack("<H", crc) + payload


def rar4_archive(entries, encrypt_headers=False, encrypt_entry=False):
    """entries: list of (name: str, data: bytes)."""
    out = bytearray(RAR4_MARKER)
    main_flags = 0x0080 if encrypt_headers else 0x0000
    out += rar4_header(0x73, main_flags, b"\x00" * 6)
    # If header encryption is flagged, following headers are expected to be
    # encrypted with an 8-byte salt; we keep them plaintext so a reader detects
    # the encryption flag / missing password.
    for name, data in entries:
        name_b = name.encode("utf-8")
        flags = 0x8000
        extra = b""
        if encrypt_entry:
            flags |= 0x0004  # LHD_PASSWORD
            extra = b"\x11" * 8  # 8-byte salt field expected for encrypted RAR4 file entries
        body = struct.pack(
            "<IIBIIBBHI",
            len(data),  # PACK_SIZE
            len(data),  # UNP_SIZE
            3,          # HOST_OS (Unix)
            zlib.crc32(data) & 0xffffffff,
            0x5A2A3C00,  # FTIME (fixed)
            29,          # UNP_VER
            0x30,        # METHOD store
            len(name_b),  # NAME_SIZE
            0x20,        # ATTR archive
        ) + name_b + extra  # 25 fixed bytes + name + optional salt
        out += rar4_header(0x74, flags, body)
        out += data
    out += rar4_header(0x7B, 0x4000, b"")
    return bytes(out)


def rar5_block(htype: int, flags: int, fields: bytes, extra: bytes = b"", data: bytes = b"") -> bytes:
    hdr = bytearray()
    hdr += vint(htype)
    hdr += vint(flags)
    if flags & 0x01:
        hdr += vint(len(extra))
    if flags & 0x02:
        hdr += vint(len(data))
    hdr += fields
    hdr += extra
    sized = vint(len(hdr)) + bytes(hdr)
    crc = zlib.crc32(sized) & 0xffffffff
    return struct.pack("<I", crc) + sized + data


def rar5_archive(entries, encrypt_headers=False, encrypt_entry=False):
    out = bytearray(RAR5_MARKER)
    out += rar5_block(1, 0, vint(0))  # MAIN: archiveFlags=0
    if encrypt_headers:
        # HEAD_CRYPT (plaintext) followed by plaintext bytes where an encrypted
        # header is expected: a reader without password detects header encryption.
        crypt_fields = vint(0) + vint(0) + bytes([15]) + b"\x22" * 16
        out += rar5_block(4, 0, crypt_fields)
    for name, data in entries:
        name_b = name.encode("utf-8")
        extra = b""
        flags_extra = 0
        if encrypt_entry:
            # FHEXTRA_CRYPT record: encrypted content metadata (no real encryption
            # needed; the scanner must detect the encryption flag before unpacking).
            crypt_payload = vint(0) + vint(0) + bytes([15]) + b"\x33" * 16 + b"\x44" * 16
            record = vint(1 + len(crypt_payload)) + vint(1) + crypt_payload
            extra = record
            flags_extra = 0x01
        fields = bytearray()
        fields += vint(0x04)  # FHFL_CRC32
        fields += vint(len(data))
        fields += vint(0x20)
        fields += struct.pack("<I", zlib.crc32(data) & 0xffffffff)
        fields += vint(0)  # compInfo: store, RAR5 version, 128K window
        fields += vint(0)  # host OS
        fields += vint(len(name_b)) + name_b
        out += rar5_block(2, 0x02 | flags_extra, fields, extra=extra, data=data)
    out += rar5_block(5, 0, vint(0))  # ENDARC
    return bytes(out)


def make_nested_zip(label: str) -> bytes:
    """Deflated ZIP containing EICAR-like marker text (no raw marker in outer archive)."""
    marker = ("X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*" + label).encode()
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("eicar.com", marker)
    return buf.getvalue()


if __name__ == "__main__":
    out_dir = sys.argv[1]
    eicar = b"X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*"
    harmless = b"hello from a RAR fixture\n"
    nested_zip = make_nested_zip("")
    big = b"\x00" * (96 * 1024)

    fixtures = {
        "rar4-harmless.rar": rar4_archive([("hello.txt", harmless)]),
        "rar4-eicar.rar": rar4_archive([("eicar.com", eicar)]),
        "rar4-nested-zip.rar": rar4_archive([("inner.zip", nested_zip)]),
        "rar4-encrypted.rar": rar4_archive([("secret.txt", harmless)], encrypt_headers=True),
        "rar4-encrypted-entry.rar": rar4_archive([("secret.txt", harmless)], encrypt_entry=True),
        "rar4-big.rar": rar4_archive([("zeros.bin", big)]),
        "rar5-harmless.rar": rar5_archive([("hello.txt", harmless)]),
        "rar5-eicar.rar": rar5_archive([("eicar.com", eicar)]),
        "rar5-nested-zip.rar": rar5_archive([("inner.zip", nested_zip)]),
        "rar5-encrypted.rar": rar5_archive([("secret.txt", harmless)], encrypt_headers=True),
        "rar5-encrypted-entry.rar": rar5_archive([("secret.txt", harmless)], encrypt_entry=True),
        "rar5-big.rar": rar5_archive([("zeros.bin", big)]),
    }
    for name, data in fixtures.items():
        with open(f"{out_dir}/{name}", "wb") as f:
            f.write(data)
        print(f"{name}: {len(data)} bytes")
