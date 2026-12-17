"""Run with:  python -m unittest tests/python/test_pkg.py   (pure CPython, no Android needed)"""
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "python"))
import pycode_pkg as P  # noqa: E402


class WheelKindTest(unittest.TestCase):
    def setUp(self):
        P.init(tempfile.mkdtemp(), "arm64-v8a", 29)

    def test_pure_python(self):
        self.assertEqual(P.wheel_kind("requests-2.32.0-py3-none-any.whl"), "pure")
        self.assertEqual(P.wheel_kind("six-1.16.0-py2.py3-none-any.whl"), "pure")

    def test_native_wheel_for_this_python(self):
        self.assertEqual(P.wheel_kind("numpy-1.26.2-0-cp313-cp313-android_24_arm64_v8a.whl"), "android")

    def test_helper_libraries_are_accepted(self):
        # numpy needs chaquopy-openblas, pillow needs chaquopy-freetype, pyyaml needs chaquopy-libyaml
        self.assertEqual(P.wheel_kind("chaquopy_openblas-0.2.20-3-py3-none-android_21_arm64_v8a.whl"), "android")
        self.assertEqual(P.wheel_kind("chaquopy_freetype-2.9.1-2-py3-none-android_21_arm64_v8a.whl"), "android")

    def test_wrong_cpu_or_python_or_android_is_rejected(self):
        self.assertIsNone(P.wheel_kind("chaquopy_openblas-0.2.20-3-py3-none-android_21_x86_64.whl"))
        self.assertIsNone(P.wheel_kind("numpy-1.26.2-0-cp312-cp312-android_24_arm64_v8a.whl"))
        self.assertIsNone(P.wheel_kind("chaquopy_openblas-0.2.20-3-py3-none-android_30_arm64_v8a.whl"))   # needs a newer Android than 29
        self.assertIsNone(P.wheel_kind("numpy-1.26.2-cp313-cp313-manylinux_2_17_x86_64.whl"))


if __name__ == "__main__":
    unittest.main()
