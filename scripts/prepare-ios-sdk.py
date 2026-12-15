#!/usr/bin/env python3
"""Install pinned Baidu binary dependencies from their published CocoaPods archives."""
import argparse
import hashlib
import subprocess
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
      "BaiduMapKit-XCFramework/BaiduMapAPI_Utils.xcframework",
      "BaiduMapKit-XCFramework/thirdlibs/libzstd.xcframework"]),
]


def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def fetch(url, name, expected):
    archive = CACHE / name
    if not archive.is_file() or digest(archive) != expected:
        with tempfile.NamedTemporaryFile(dir=CACHE, delete=False) as download:
            try:
                with urlopen(url, timeout=90) as source:
                    shutil.copyfileobj(source, download)
                download.flush()
                if digest(Path(download.name)) != expected:
                    raise RuntimeError("Baidu archive checksum differs: " + archive.name)
                os.replace(download.name, archive)
            finally:
                Path(download.name).unlink(missing_ok=True)
    return archive


def prepare(relative_url, expected, frameworks):
    archive = fetch(BASE + relative_url, Path(relative_url).name, expected)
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


def prepare_indoor():
    """Build a separate local package. Apple Silicon simulators use the standard SDK slice."""
    root = ROOT / ".build" / "indoor-package"
    vendor = root / "native/ios/Vendor"
    vendor.mkdir(parents=True, exist_ok=True)
    for folder in ("Sources", "Tests"):
        link = vendor.parent / folder
        if not link.exists():
            link.symlink_to(VENDOR.parent / folder, target_is_directory=True)
    for source in VENDOR.glob("*.xcframework"):
        target = vendor / source.name
        if source.name != "BMKLocationKit.xcframework" and not target.exists():
            target.symlink_to(source, target_is_directory=True)
    loc_digest = "7bb968d950bf1eb1a958b1dd8c5843195748c80712c7e123b85778b0e84ea5d2"
    loc = fetch("https://mapopen-pub-iossdk.cdn.bcebos.com/locsdk/v2.1.4/BMKLocationKit_indoor.zip",
                "BMKLocationKit_indoor.zip", loc_digest)
    stamp = vendor / "indoor.sha256"
    xc = vendor / "BMKLocationKit.xcframework"
    if not stamp.exists() or stamp.read_text() != loc_digest or not xc.is_dir():
        with tempfile.TemporaryDirectory(dir=vendor) as workspace:
            staged = Path(workspace) / xc.name
            shutil.copytree(VENDOR / xc.name, staged)
            device = staged / "ios-arm64/BMKLocationKit.framework"
            with ZipFile(loc) as archive:
                for name in archive.namelist():
                    if name.startswith("BMKLocationKit.framework/Headers/") and not name.endswith("/"):
                        (device / "Headers" / Path(name).name).write_bytes(archive.read(name))
                fat = Path(workspace) / "device-and-intel-simulator"
                fat.write_bytes(archive.read("BMKLocationKit.framework/BMKLocationKit"))
            subprocess.run(["xcrun", "lipo", "-thin", "arm64", str(fat), "-output", str(device / "BMKLocationKit")], check=True)
            if xc.exists():
                xc.rename(Path(workspace) / "previous")
            staged.rename(xc)
            stamp.write_text(loc_digest)
    source_digest = "41c7cae8a7e905e94708ac7bb92600382aa98d8729cdcbf85bdf3494304117b5"
    zipsource = fetch("https://codeload.github.com/ZipArchive/ZipArchive/zip/refs/tags/2.6.0",
                      "ZipArchive-2.6.0.zip", source_digest)
    dependency = root / "ZipArchive"
    if not (dependency / ".archive-sha256").is_file() or (dependency / ".archive-sha256").read_text() != source_digest:
        with tempfile.TemporaryDirectory(dir=root) as workspace, ZipFile(zipsource) as archive:
            # The checksummed release contains its minizip sources and license.
            archive.extractall(workspace)
            package = Path(workspace) / "ZipArchive-2.6.0"
            if dependency.exists():
                dependency.rename(Path(workspace) / "previous")
            package.rename(dependency)
            (dependency / ".archive-sha256").write_text(source_digest)
    manifest = (ROOT / "Package.swift").read_text().replace("let indoor = false", "let indoor = true", 1)
    (root / "Package.swift").write_text(manifest)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--indoor", action="store_true", help="also prepare .build/indoor-package for iOS 15.5+ devices")
    parser.add_argument("--navigation", action="store_true", help="also prepare the independent iOS arm64 walking and cycling distribution")
    options = parser.parse_args()
    CACHE.mkdir(parents=True, exist_ok=True)
    VENDOR.mkdir(parents=True, exist_ok=True)
    with (CACHE / "prepare.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        for package in PACKAGES:
            prepare(*package)
        if options.indoor:
            prepare_indoor()
        if options.navigation:
            import prepare_navigation
            prepare_navigation.prepare(ROOT, fetch)
            if options.indoor:
                prepare_navigation.prepare_combined(ROOT)
    print("Verified Baidu SDK inputs for iOS.")
