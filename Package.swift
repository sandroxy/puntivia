// swift-tools-version: 5.9
import PackageDescription

let indoor = false
let navigation = false
let vendor = "native/ios/Vendor/"
let sources = "native/ios/Sources/"
// Optional SDK variants live two levels below the repository root.
let fluvetro = (indoor || navigation) ? "../../../fluvetro" : "../fluvetro"
let package = Package(
    name: "Puntivia",
    defaultLocalization: "en",
    platforms: [.iOS(indoor ? "15.5" : "15.0")],
    products: [
        .library(name: "PuntiviaLocation", targets: ["PuntiviaLocation"]),
        .library(name: "PuntiviaMap", targets: ["PuntiviaMap"]),
        .library(name: "PuntiviaInspector", targets: ["PuntiviaInspector"])
    ] + (navigation ? [.library(name: "PuntiviaNavigation", targets: ["PuntiviaNavigation"])] : []),
    dependencies: [.package(path: fluvetro)] + (indoor ? [.package(path: "ZipArchive")] : []),
    targets: [
        .binaryTarget(name: "BMKLocationKit", path: vendor + "BMKLocationKit.xcframework"),
        .binaryTarget(name: "BaiduMapAPI_Base", path: vendor + "BaiduMapAPI_Base.xcframework"),
        .binaryTarget(name: "BaiduMapAPI_Map", path: vendor + "BaiduMapAPI_Map.xcframework"),
        .binaryTarget(name: "BaiduMapAPI_Utils", path: vendor + "BaiduMapAPI_Utils.xcframework"),
        .binaryTarget(name: "BaiduMapAPI_Search", path: vendor + "BaiduMapAPI_Search.xcframework"),
        .binaryTarget(name: "libzstd", path: vendor + "libzstd.xcframework"),
        .target(name: "BaiduLocationDriver", dependencies: [.target(name: "BMKLocationKit")] + (indoor ? [.product(name: "ZipArchive", package: "ZipArchive")] : []), path: sources + "BaiduLocationDriver",
                cSettings: indoor ? [.define("PUNTIVIA_INDOOR")] : [],
                linkerSettings: [.linkedFramework("CoreLocation"), .linkedFramework("CoreTelephony"),
                                 .linkedFramework("SystemConfiguration"), .linkedFramework("Security"), .linkedLibrary("c++")] + (indoor ? [.linkedFramework("CoreBluetooth"), .linkedFramework("CoreMotion"), .linkedFramework("AdSupport")] : [])),
        .target(name: "PuntiviaLocation", dependencies: ["BaiduLocationDriver", "BMKLocationKit"], path: sources + "PuntiviaLocation"),
        .target(name: "BaiduMapDriver", dependencies: ["BaiduMapAPI_Base", "BaiduMapAPI_Map", "BaiduMapAPI_Search", "libzstd"],
                path: sources + "BaiduMapDriver", linkerSettings: [
                    .linkedFramework("CoreGraphics"), .linkedFramework("CoreLocation"), .linkedFramework("CoreTelephony"),
                    .linkedFramework("OpenGLES"), .linkedFramework("QuartzCore"), .linkedFramework("Security"),
                    .linkedFramework("SystemConfiguration"), .linkedFramework("Accelerate"), .linkedFramework("AVFAudio"),
                    .linkedLibrary("sqlite3"), .linkedLibrary("c++"), .linkedLibrary("z")
                ]),
        .target(name: "PuntiviaMap", dependencies: ["PuntiviaLocation", "BaiduMapDriver", "BaiduMapAPI_Search", "BaiduMapAPI_Map", "BaiduMapAPI_Utils"], path: sources + "PuntiviaMap"),
        .target(name: "PuntiviaInspector", dependencies: [.product(name: "Fluvetro", package: "fluvetro"), "PuntiviaLocation", "PuntiviaMap", "BaiduMapAPI_Base", "BaiduMapAPI_Map", "BaiduMapAPI_Search", "BaiduMapAPI_Utils"], path: sources + "PuntiviaInspector",
                resources: [.process("Resources")]),
        .testTarget(name: "PuntiviaInspectorTests", dependencies: ["PuntiviaInspector", "PuntiviaLocation", .product(name: "Fluvetro", package: "fluvetro")], path: "native/ios/Tests/PuntiviaInspectorTests"),
        .target(name: "BaiduNavigationPlanning", path: sources + "BaiduNavigationPlanning"),
        .testTarget(name: "PuntiviaMapTests", dependencies: ["PuntiviaMap", "BaiduMapDriver", "BaiduNavigationPlanning"], path: "native/ios/Tests/PuntiviaMapTests"),
        .testTarget(name: "PuntiviaLocationTests", dependencies: ["PuntiviaLocation", "BaiduLocationDriver"], path: "native/ios/Tests/PuntiviaLocationTests")
    ] + (navigation ? [
        .binaryTarget(name: "BaiduMapAPI_WalkNavi", path: vendor + "BaiduMapAPI_WalkNavi.xcframework"),
        .binaryTarget(name: "Masonry", path: vendor + "Masonry.xcframework"),
        .binaryTarget(name: "opencv2", path: vendor + "opencv2.xcframework"),
        .target(name: "BaiduNavigationDriver", dependencies: ["BaiduMapAPI_WalkNavi", "BaiduMapAPI_Map", "BaiduMapAPI_Base", "Masonry", "opencv2"],
                path: sources + "BaiduNavigationDriver", linkerSettings: [
                    .linkedFramework("AVFoundation"), .linkedFramework("AudioToolbox"), .linkedFramework("CoreMotion"),
                    .linkedFramework("CoreMedia"), .linkedFramework("CoreVideo"), .linkedFramework("MapKit"),
                    .linkedFramework("VideoToolbox"), .linkedFramework("WebKit"), .linkedLibrary("iconv"), .linkedLibrary("c++")
                ]),
        .target(name: "PuntiviaNavigation", dependencies: ["PuntiviaLocation", "PuntiviaMap", "BaiduNavigationDriver", "BaiduNavigationPlanning", "BaiduMapAPI_WalkNavi"], path: sources + "PuntiviaNavigation")
    ] : [])
)
