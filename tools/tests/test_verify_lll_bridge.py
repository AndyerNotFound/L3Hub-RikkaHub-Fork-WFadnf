"""Packaging regressions use synthetic ELF bytes; no Android compiler is needed."""
import importlib.util
from pathlib import Path
import struct
import tempfile
import unittest
import zipfile

spec = importlib.util.spec_from_file_location("verify_lll_bridge", Path(__file__).parents[1] / "verify-lll-bridge.py")
bridge = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bridge)


def elf(alignment=16384, machine=183):
    data = bytearray(256)
    data[:6] = b"\x7fELF\x02\x01"
    struct.pack_into("<HH", data, 16, 3, machine)
    struct.pack_into("<Q", data, 32, 64)
    struct.pack_into("<HH", data, 54, 56, 2)
    struct.pack_into("<IIQQQQQQ", data, 64, 1, 5, 0, 0, 0, 256, 256, alignment)
    interpreter = b"/system/bin/linker64\0"
    struct.pack_into("<IIQQQQQQ", data, 120, 3, 4, 192, 192, 0, len(interpreter), len(interpreter), 1)
    data[192:192 + len(interpreter)] = interpreter
    return bytes(data)


class BridgePackagingTest(unittest.TestCase):
    def test_android_executable_and_page_size(self):
        bridge.validate_elf(elf())
        for invalid in (b"not ELF", elf(4096), elf(machine=62), elf()[:70]):
            with self.subTest(data=invalid[:20]), self.assertRaises(ValueError):
                bridge.validate_elf(invalid)

    def check_apk(self, payload, *, license=True, executable=True, mit=True):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            expected = root / "bridge.so"
            expected.write_bytes(elf())
            apk = root / "app.apk"
            with zipfile.ZipFile(apk, "w") as archive:
                if executable:
                    archive.writestr(bridge.BRIDGE_ENTRY, payload)
                if license:
                    archive.writestr(bridge.LICENSE_ENTRY, "GNU AFFERO GENERAL PUBLIC LICENSE")
                    archive.writestr(bridge.NOTICE_ENTRY, "https://github.com/AndyerNotFound/LLL-Agent")
                if mit:
                    archive.writestr(bridge.MIT_LICENSE_ENTRY, "MIT License")
            return bridge.verify_apk(apk, expected)

    def test_packaged_payload_matches_the_verified_binary(self):
        self.assertEqual(64, len(self.check_apk(elf())))
        with self.assertRaisesRegex(ValueError, "differs"):
            self.check_apk(elf() + b"changed")

    def test_missing_binary_or_source_attribution_fails(self):
        with self.assertRaisesRegex(ValueError, "exactly one"):
            self.check_apk(elf(), executable=False)
        with self.assertRaisesRegex(ValueError, "exactly one"):
            self.check_apk(elf(), license=False)
        with self.assertRaisesRegex(ValueError, "exactly one"):
            self.check_apk(elf(), mit=False)


if __name__ == "__main__":
    unittest.main()
