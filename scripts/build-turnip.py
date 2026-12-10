#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Build iDroid's Android Vulkan loader and stage the A7xx Mesa Turnip driver."""
import os
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
out = root / "build/turnip"
cache = root / "work/toolchain/downloads"
out.mkdir(parents=True, exist_ok=True)
cache.mkdir(parents=True, exist_ok=True)


def download(name, url):
    target = cache / name
    if not target.is_file():
        with tempfile.NamedTemporaryFile(dir=cache, delete=False) as tmp:
            part = Path(tmp.name)
            try:
                with urllib.request.urlopen(url, timeout=90) as src:
                    shutil.copyfileobj(src, tmp)
            except BaseException:
                tmp.close()
                part.unlink()
                raise
        part.replace(target)
    return target


archive = download("Turnip_v27.0.0-R3.zip",
                   "https://github.com/StevenMXZ/Adreno-Tools-Drivers/releases/download/"
                   "v40/Turnip_v27.0.0-R3.zip")
with zipfile.ZipFile(archive) as package:
    (out / "libidroid_turnip.so").write_bytes(package.read("libvulkan_freedreno.so"))
license_file = download("mesa-c5ef4bdf-MIT.txt",
                        "https://raw.githubusercontent.com/chaotic-cx/mesa-mirror/"
                        "c5ef4bdfabf2e1a76d5e41ab8e5d75ddbc121275/licenses/MIT")
(out / "NOTICE.txt").write_text(
    "Mesa Turnip 27.0.0 R3, Android build by StevenMXZ\n"
    "https://github.com/StevenMXZ/Adreno-Tools-Drivers/releases/tag/v40\n\n"
    + license_file.read_text(encoding="utf-8"), encoding="utf-8")

ndk = Path(sys.argv[1])
tools = next((ndk / "toolchains/llvm/prebuilt").iterdir()) / "bin"
compiler = tools / ("clang++.exe" if os.name == "nt" else "clang++")
subprocess.run([str(compiler), "--target=aarch64-linux-android29", "-std=c++17",
                "-O2", "-shared", "-fPIC", "-static-libstdc++", "-fno-exceptions", "-fno-rtti",
                "-Wl,--exclude-libs,ALL", "-Wl,-z,max-page-size=16384", "-Wl,-soname,libidroid_turnip_loader.so",
                "-s", str(root / "gpu/host/turnip-loader.cpp"), "-ldl",
                "-o", str(out / "libidroid_turnip_loader.so")], check=True)
