#!/usr/bin/env python3
"""Install pinned Baidu binary dependencies from their published CocoaPods archives."""
import hashlib
import os
from pathlib import Path
import shutil
import tempfile
from urllib.request import urlopen
from zipfile import ZipFile
import fcntl

ROOT = Path(__file__).resolve().parents[1]
CACHE = ROOT / ".build" / "baidu"
VENDOR = ROOT / "native" / "ios" / "Vendor"
BASE = "https://lbsyun-baidu.cdn.bcebos.com/iossdk/"
PACKAGES = [
    ("location/2.1.4/BMKLocationKit-XCFrameworkV2.1.4.zip",
     "2516c3ec048426445db14d26b20b603e14502c39122ccb6925e82fc5d71bdbaa",
     ["BMKLocationKit-XCFramework/BMKLocationKit.xcframework"]),
    ("map/8.0.0.1/BaiduMapKit-XCFrameworkV8.0.0.1.zip",
     "6650c008a0db975cf4ab47ace49d52062938a8815fc5f0f6432951f77d85faca",
     ["BaiduMapKit-XCFramework/BaiduMapAPI_Base.xcframework",
      "BaiduMapKit-XCFramework/BaiduMapAPI_Map.xcframework",
      "BaiduMapKit-XCFramework/BaiduMapAPI_Search.xcframework",
      "BaiduMapKit-XCFramework/thirdlibs/libzstd.xcframework"]),
]


def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def prepare(relative_url, expected, frameworks):
    archive = CACHE / Path(relative_url).name
    if not archive.is_file() or digest(archive) != expected:
        with tempfile.NamedTemporaryFile(dir=CACHE, delete=False) as download:
            try:
                with urlopen(BASE + relative_url, timeout=90) as source:
                    shutil.copyfileobj(source, download)
                download.flush()
                if digest(Path(download.name)) != expected:
                    raise RuntimeError("Baidu archive checksum differs: " + archive.name)
                os.replace(download.name, archive)
            finally:
                Path(download.name).unlink(missing_ok=True)
    with ZipFile(archive) as package:
        for prefix in frameworks:
            target = VENDOR / Path(prefix).name
            stamp = VENDOR / (target.name + ".sha256")
            if (target / "Info.plist").is_file() and stamp.is_file() and stamp.read_text() == expected:
                continue
            with tempfile.TemporaryDirectory(dir=VENDOR) as workspace:
                for entry in package.infolist():
                    if not entry.filename.startswith(prefix + "/") or entry.is_dir():
                        continue
                    relative = Path(entry.filename).relative_to(prefix)
                    if ".." in relative.parts:
                        raise ValueError("Invalid archive entry")
                    dest = Path(workspace) / target.name / relative
                    dest.parent.mkdir(parents=True, exist_ok=True)
                    with package.open(entry) as src, dest.open("wb") as dst:
                        shutil.copyfileobj(src, dst)
                prepared = Path(workspace) / target.name
                if not (prepared / "Info.plist").is_file():
                    raise ValueError("Incomplete framework: " + prefix)
                if target.exists():
                    target.rename(Path(workspace) / "previous")
                prepared.rename(target)
                stamp.write_text(expected)


if __name__ == "__main__":
    CACHE.mkdir(parents=True, exist_ok=True)
    VENDOR.mkdir(parents=True, exist_ok=True)
    with (CACHE / "prepare.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        for package in PACKAGES:
            prepare(*package)
    print("Verified Baidu SDK inputs for iOS.")
