"""Assemble the optional arm64 walking/cycling distribution from Baidu's verified iOS release."""
import hashlib
import os
from concurrent.futures import ThreadPoolExecutor
import plistlib
import shutil
import subprocess
import tempfile
from pathlib import Path
from zipfile import ZipFile

ARCHIVE = "BaiduMap_IOSSDK_v8.0.0_Frameworks.zip"
URL = "https://mapopen-pub-iossdk.cdn.bcebos.com/map/v_8_0_0/" + ARCHIVE
SHA256 = "2886a23459e31d1aff51ca94864406bfeeff5fb9895895ab3f77faf79cc3a50f"
MAP_COMPONENTS = ("BaiduMapAPI_Base", "BaiduMapAPI_Map", "BaiduMapAPI_Search", "BaiduMapAPI_Utils", "BaiduMapAPI_WalkNavi")


def device_slice(root, name, library):
    bundle = root / (name + ".xcframework")
    folder = bundle / "ios-arm64"
    folder.mkdir(parents=True)
    info = {"CFBundlePackageType": "XFWK", "XCFrameworkFormatVersion": "1.0",
            "AvailableLibraries": [{"LibraryIdentifier": "ios-arm64", "LibraryPath": library,
                                    "BinaryPath": library + "/" + name if library.endswith(".framework") else library,
                                    "SupportedArchitectures": ["arm64"], "SupportedPlatform": "ios"}]}
    (bundle / "Info.plist").write_bytes(plistlib.dumps(info))
    return folder / library


def arm64(binary):
    archs = subprocess.check_output(["xcrun", "lipo", "-archs", str(binary)], text=True).split()
    if "arm64" not in archs:
        raise ValueError(f"The navigation distribution has no device slice for {binary.name}")
    if len(archs) > 1:
        thin = binary.with_name(binary.name + ".arm64")
        subprocess.run(["xcrun", "lipo", str(binary), "-thin", "arm64", "-output", str(thin)], check=True)
        os.replace(thin, binary)


def build_device_objects(binary):
    """Compile the release's LTO members for Xcode's device linker. Keep duplicate archive member names."""
    with tempfile.TemporaryDirectory(dir=binary.parent) as directory:
        root = Path(directory)
        objects, bitcode = [], []
        with binary.open("rb") as archive:
            if archive.read(8) != b"!<arch>\n":
                raise ValueError("Expected a thin Darwin static library")
            while header := archive.read(60):
                if len(header) != 60 or header[58:] != b"`\n":
                    raise ValueError("Invalid Darwin archive header")
                size = int(header[48:58])
                name = header[:16].decode().strip()
                data = archive.read(size)
                if size % 2:
                    archive.read(1)
                if name.startswith("#1/"):
                    length = int(name[3:])
                    name, data = data[:length].rstrip(b"\0").decode(), data[length:]
                if name.startswith("__.SYMDEF"):
                    continue
                if len(data) < 4 or Path(name).name != name:
                    raise ValueError("Invalid navigation library member")
                target = root / str(len(objects)) / name
                target.parent.mkdir()
                objects.append(target)
                if data[:4] in (bytes.fromhex("dec0170b"), b"BC\xc0\xde"):
                    source = target.with_suffix(".bc")
                    source.write_bytes(data)
                    bitcode.append((source, target))
                else:
                    target.write_bytes(data)

        def compile_member(pair):
            source, target = pair
            subprocess.run(["xcrun", "--sdk", "iphoneos", "clang", "-target", "arm64-apple-ios15.0",
                            "-Wno-override-module", "-O2", "-x", "ir", "-c", source, "-o", target], check=True)
        with ThreadPoolExecutor(max_workers=4) as workers:
            list(workers.map(compile_member, bitcode))
        members = root / "objects.txt"
        members.write_text("".join(str(obj) + "\n" for obj in objects))
        rebuilt = root / "navigation.a"
        subprocess.run(["xcrun", "libtool", "-static", "-filelist", members, "-o", rebuilt], check=True)
        os.replace(rebuilt, binary)


def extract_tree(z, prefix, target):
    for item in z.infolist():
        if not item.filename.startswith(prefix) or item.is_dir():
            continue
        rel = Path(item.filename[len(prefix):])
        if rel.is_absolute():
            raise ValueError("Unexpected absolute navigation path")
        if not rel.parts or any(x in (".DS_Store", "..") or x.startswith("._") for x in rel.parts):
            continue
        dest = target / rel
        dest.parent.mkdir(parents=True, exist_ok=True)
        # The pinned OpenCV framework stores its public paths as relative symlinks.
        if item.external_attr >> 16 & 0o170000 == 0o120000:
            link = z.read(item).decode()
            if Path(link).is_absolute() or not (dest.parent / link).resolve().is_relative_to(target.resolve()):
                raise ValueError("Unexpected navigation framework symlink")
            dest.symlink_to(link)
        else:
            with z.open(item) as source, dest.open("wb") as out:
                shutil.copyfileobj(source, out)


FRAMEWORKS = (*MAP_COMPONENTS, "Masonry", "opencv2")


def link_folder(link, source):
    if not source.is_dir():
        raise ValueError(f"Missing SDK component: {source.name}")
    if link.is_symlink():
        if link.resolve() == source.resolve():
            return
        link.unlink()
    link.symlink_to(os.path.relpath(source, link.parent), target_is_directory=True)


def prepare_combined(root):
    """Reuse both prepared distributions without copying their device binaries."""
    directory = root / ".build/indoor-navigation-package"
    ios = directory / "native/ios"
    vendor = ios / "Vendor"
    vendor.mkdir(parents=True, exist_ok=True)
    indoor = root / ".build/indoor-package"
    navigation = root / ".build/navigation-package"
    for name in ("Sources", "Tests"):
        link_folder(ios / name, root / "native/ios" / name)
    link_folder(directory / "ZipArchive", indoor / "ZipArchive")
    for name in (*FRAMEWORKS, "libzstd", "BMKLocationKit"):
        package = indoor if name == "BMKLocationKit" else navigation
        component = name + ".xcframework"
        link_folder(vendor / component, package / "native/ios/Vendor" / component)
    manifest = (navigation / "Package.swift").read_text().replace("let indoor = false", "let indoor = true", 1)
    (directory / "Package.swift").write_text(manifest)


def framework_metadata(library, name):
    metadata = library / "Info.plist"
    nested = library / "Resources/Info.plist"
    if nested.is_file():
        data = plistlib.loads(nested.read_bytes())
        nested.unlink()
        if not any(nested.parent.iterdir()):
            nested.parent.rmdir()
    elif metadata.is_file():
        data = plistlib.loads(metadata.read_bytes())
    else:
        # The loose Baidu static frameworks have no wrapper metadata for Xcode.
        data = {"CFBundleName": name, "CFBundleIdentifier": "com.baidu.mapsdk." + name.replace("_", "-"),
                "CFBundleInfoDictionaryVersion": "6.0", "CFBundlePackageType": "FMWK",
                "CFBundleShortVersionString": "8.0.0", "CFBundleVersion": "1"}
    data.update(CFBundleExecutable=name, CFBundleSupportedPlatforms=["iPhoneOS"], MinimumOSVersion="15.0")
    metadata.write_bytes(plistlib.dumps(data))


def valid_distribution(vendor, stamp):
    marker = vendor / ".distribution"
    if not marker.is_file() or marker.read_text() != stamp:
        return False
    for name in FRAMEWORKS:
        wrapper = vendor / (name + ".xcframework")
        bundle = wrapper / "ios-arm64" / (name + ".framework")
        if not all(path.is_file() for path in (wrapper / "Info.plist", bundle / "Info.plist", bundle / name)):
            return False
    return ((vendor / "libzstd.xcframework/ios-arm64/libzstd.a").is_file() and
            (vendor / "BaiduMapAPI_Map.xcframework/ios-arm64/BaiduMapAPI_Map.framework/mapapi.bundle").is_dir() and
            (vendor / "BaiduMapAPI_WalkNavi.xcframework/ios-arm64/BaiduMapAPI_WalkNavi.framework/navigation.bundle").is_dir())


def prepare(root, fetch):
    directory = root / ".build/navigation-package"
    ios = directory / "native/ios"
    ios.mkdir(parents=True, exist_ok=True)
    for name in ("Sources", "Tests"):
        link_folder(ios / name, root / "native/ios" / name)
    vendor = ios / "Vendor"
    # Rebuild the derived objects if the distribution, conversion or compiler changes.
    compiler = subprocess.check_output(["xcrun", "--sdk", "iphoneos", "clang", "--version"])
    stamp = SHA256 + "-" + hashlib.sha256(Path(__file__).read_bytes() + compiler).hexdigest()
    if not valid_distribution(vendor, stamp):
        source = fetch(URL, ARCHIVE, SHA256)
        with tempfile.TemporaryDirectory(dir=ios) as temporary, ZipFile(source) as z:
            staged = Path(temporary) / "Vendor"
            suffix = "BaiduMapAPI_WalkNavi.framework/BaiduMapAPI_WalkNavi"
            prefix = next(name[:-len(suffix)] for name in z.namelist() if name.endswith(suffix) and not name.startswith("__MACOSX"))
            for name in FRAMEWORKS:
                file = name + ".framework"
                target = device_slice(staged, name, file)
                archive_dir = "opencv/" + file if name == "opencv2" else file
                extract_tree(z, prefix + archive_dir + "/", target)
                arm64((target / name).resolve())
                if name == "BaiduMapAPI_WalkNavi":
                    build_device_objects(target / name)
                framework_metadata(target, name)
            library = device_slice(staged, "libzstd", "libzstd.a")
            with z.open(prefix + "thirdlibs/libzstd.a") as src, library.open("wb") as dst:
                shutil.copyfileobj(src, dst)
            arm64(library)
            (staged / ".distribution").write_text(stamp)
            if not valid_distribution(staged, stamp):
                raise ValueError("Incomplete Baidu navigation distribution")
            if vendor.exists():
                vendor.rename(Path(temporary) / "previous")
            staged.rename(vendor)
    link_folder(vendor / "BMKLocationKit.xcframework", root / "native/ios/Vendor/BMKLocationKit.xcframework")
    manifest = (root / "Package.swift").read_text().replace("let navigation = false", "let navigation = true", 1)
    (directory / "Package.swift").write_text(manifest)
