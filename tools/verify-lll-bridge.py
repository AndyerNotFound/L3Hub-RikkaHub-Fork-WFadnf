#!/usr/bin/env python3
"""Verify the Android bridge executable and its unchanged APK payload."""
import argparse
import hashlib
from pathlib import Path
import struct
import zipfile

BRIDGE_ENTRY = "lib/arm64-v8a/liblll_agent_bridge.so"
LICENSE_ENTRY = "assets/licenses/LLL-Agent-LICENSE.txt"
MIT_LICENSE_ENTRY = "assets/licenses/LLL-Agent-MIT-LICENSE.txt"
NOTICE_ENTRY = "assets/licenses/LLL-Agent-NOTICE.txt"


def validate_elf(data: bytes) -> None:
    if len(data) < 64 or data[:6] != b"\x7fELF\x02\x01":
        raise ValueError("Bridge must be a little-endian ELF64 executable")
    kind, machine = struct.unpack_from("<HH", data, 16)
    if (kind, machine) != (3, 183):
        raise ValueError("Bridge must be an AArch64 PIE executable")
    offset = struct.unpack_from("<Q", data, 32)[0]
    entry_size, count = struct.unpack_from("<HH", data, 54)
    if entry_size < 56 or offset + entry_size * count > len(data):
        raise ValueError("Invalid ELF program header table")
    interpreter = None
    loads = 0
    for index in range(count):
        header = offset + index * entry_size
        segment, _flags, file_offset, address, _physical, size, _memory, alignment = struct.unpack_from("<IIQQQQQQ", data, header)
        if segment == 1:
            loads += 1
            if alignment < 16384 or file_offset % 16384 != address % 16384:
                raise ValueError("Bridge load segments must support 16 KiB pages")
        if segment == 3:
            interpreter = data[file_offset:file_offset + size].rstrip(b"\0")
    if not loads or interpreter != b"/system/bin/linker64":
        raise ValueError("Bridge must use the Android linker64 interpreter")


def verify_apk(apk: Path, expected: Path) -> str:
    original = expected.read_bytes()
    validate_elf(original)
    with zipfile.ZipFile(apk) as archive:
        for entry in (BRIDGE_ENTRY, LICENSE_ENTRY, MIT_LICENSE_ENTRY, NOTICE_ENTRY):
            if archive.namelist().count(entry) != 1:
                raise ValueError(f"APK must contain exactly one {entry}")
        payload = archive.read(BRIDGE_ENTRY)
        if payload != original:
            raise ValueError("Packaged bridge differs from the verified executable")
        if b"GNU AFFERO GENERAL PUBLIC LICENSE" not in archive.read(LICENSE_ENTRY):
            raise ValueError("LLL source license is missing")
        if b"MIT License" not in archive.read(MIT_LICENSE_ENTRY):
            raise ValueError("lll-agent-loop crate license is missing")
        if b"https://github.com/AndyerNotFound/LLL-Agent" not in archive.read(NOTICE_ENTRY):
            raise ValueError("LLL source attribution is missing")
    return hashlib.sha256(payload).hexdigest()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("paths", nargs="+", type=Path)
    parser.add_argument("--binary", action="store_true")
    args = parser.parse_args()
    if args.binary:
        if len(args.paths) != 1:
            parser.error("--binary requires one executable path")
        validate_elf(args.paths[0].read_bytes())
        print("PASS: AArch64 Android PIE, 16 KiB pages")
    else:
        if len(args.paths) != 2:
            parser.error("requires APK and expected executable paths")
        checksum = verify_apk(*args.paths)
        print(f"PASS: packaged LLL bridge and source attribution; SHA-256 {checksum}")


if __name__ == "__main__":
    main()
