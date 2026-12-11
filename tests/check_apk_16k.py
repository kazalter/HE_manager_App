"""Read-only ELF LOAD and ZIP alignment check for native libraries in one or more APKs.

Usage: python tests/check_apk_16k.py app/build/outputs/apk/debug/app-debug.apk
Checks 64-bit Android ABIs by default; --all-abis also checks 32-bit libraries.
Exit status: 0 = aligned, 1 = alignment failure, 2 = unreadable/malformed input.
Uses only the Python standard library and never extracts or changes APK contents.
"""

import argparse
from pathlib import Path, PurePosixPath
import struct
import sys
import zipfile

PAGE_SIZE = 16_384
ABI_64 = {"arm64-v8a", "x86_64", "riscv64"}


def load_segments(data):
    """Return (file offset, virtual address, alignment) for each ELF PT_LOAD."""
    if len(data) < 16 or data[:4] != b"\x7fELF":
        raise ValueError("not an ELF binary")
    if data[5] not in (1, 2):
        raise ValueError("unsupported ELF byte order")
    endian = "<" if data[5] == 1 else ">"
    if data[4] == 2:
        if len(data) < 64:
            raise ValueError("truncated ELF64 header")
        table = struct.unpack_from(endian + "Q", data, 32)[0]
        entry_size, count = struct.unpack_from(endian + "HH", data, 54)
        minimum_size, number = 56, "Q"
        offset_pos, address_pos, size_pos, align_pos = 8, 16, 32, 48
    elif data[4] == 1:
        if len(data) < 52:
            raise ValueError("truncated ELF32 header")
        table = struct.unpack_from(endian + "I", data, 28)[0]
        entry_size, count = struct.unpack_from(endian + "HH", data, 42)
        minimum_size, number = 32, "I"
        offset_pos, address_pos, size_pos, align_pos = 4, 8, 16, 28
    else:
        raise ValueError("unsupported ELF class")
    if count == 0xFFFF:
        raise ValueError("extended ELF program-header count is unsupported")
    if entry_size < minimum_size or table + entry_size * count > len(data):
        raise ValueError("invalid ELF program-header table")
    segments = []
    for index in range(count):
        header = table + index * entry_size
        if struct.unpack_from(endian + "I", data, header)[0] != 1:
            continue
        offset = struct.unpack_from(endian + number, data, header + offset_pos)[0]
        address = struct.unpack_from(endian + number, data, header + address_pos)[0]
        file_size = struct.unpack_from(endian + number, data, header + size_pos)[0]
        alignment = struct.unpack_from(endian + number, data, header + align_pos)[0]
        if offset + file_size > len(data):
            raise ValueError("ELF LOAD segment exceeds the binary")
        segments.append((offset, address, alignment))
    if not segments:
        raise ValueError("ELF has no LOAD segments")
    return segments


def zip_data_offset(apk_file, entry):
    apk_file.seek(entry.header_offset)
    header = apk_file.read(30)
    if len(header) != 30 or struct.unpack_from("<I", header)[0] != 0x04034B50:
        raise ValueError("invalid ZIP local header")
    name_size, extra_size = struct.unpack_from("<HH", header, 26)
    return entry.header_offset + 30 + name_size + extra_size


def check_apk(path, all_abis=False):
    result = 0
    checked = skipped = 0
    print(f"APK: {path}")
    try:
        with path.open("rb") as apk_file, zipfile.ZipFile(path) as archive:
            for entry in archive.infolist():
                parts = PurePosixPath(entry.filename).parts
                if len(parts) != 3 or parts[0] != "lib" or not parts[2].endswith(".so"):
                    continue
                if not all_abis and parts[1] not in ABI_64:
                    skipped += 1
                    continue
                checked += 1
                try:
                    segments = load_segments(archive.read(entry))
                    elf_aligned = all(alignment >= PAGE_SIZE and alignment & (alignment - 1) == 0
                        and (address - offset) % PAGE_SIZE == 0
                        for offset, address, alignment in segments)
                    offset = zip_data_offset(apk_file, entry)
                    stored = entry.compress_type == zipfile.ZIP_STORED
                    zip_aligned = not stored or offset % PAGE_SIZE == 0
                    aligns = ",".join(hex(segment[2]) for segment in segments)
                    zip_status = (f"stored data_offset={offset} remainder={offset % PAGE_SIZE}"
                        if stored else "compressed (ZIP page alignment not required)")
                    passed = elf_aligned and zip_aligned
                    print(f"  {'PASS' if passed else 'FAIL'} {entry.filename}: "
                        f"ELF_LOAD_align=[{aligns}] ELF_16K={elf_aligned}; ZIP={zip_status}")
                    if not passed:
                        result = max(result, 1)
                except (ValueError, struct.error, OSError, RuntimeError, zipfile.BadZipFile) as error:
                    print(f"  ERROR {entry.filename}: {error}")
                    result = 2
    except (OSError, ValueError, zipfile.BadZipFile) as error:
        print(f"  ERROR: {error}")
        return 2
    print(f"  Checked {checked} native libraries; skipped {skipped} non-64-bit libraries; "
        f"result={'PASS' if result == 0 else 'FAIL' if result == 1 else 'ERROR'}")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("apks", type=Path, nargs="+", help="APK files to inspect without modifying them")
    parser.add_argument("--all-abis", action="store_true", help="also require 16 KB alignment for 32-bit ABIs")
    args = parser.parse_args()
    return max(check_apk(path, args.all_abis) for path in args.apks)


if __name__ == "__main__":
    sys.exit(main())
