// swift-tools-version: 5.9
import PackageDescription

let indoor = false
let vendor = "native/ios/Vendor/"
let sources = "native/ios/Sources/"
let package = Package(
    name: "Puntivia",
    defaultLocalization: "en",
    platforms: [.iOS(indoor ? "15.5" : "15.0")],
    products: [
        .library(name: "PuntiviaLocation", targets: ["PuntiviaLocation"]),
        .library(name: "PuntiviaMap", targets: ["PuntiviaMap"]),
        .library(name: "PuntiviaInspector", targets: ["PuntiviaInspector"])
    ],
    dependencies: indoor ? [.package(path: "ZipArchive")] : [],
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
        .target(name: "PuntiviaInspector", dependencies: ["PuntiviaLocation", "PuntiviaMap", "BaiduMapAPI_Base", "BaiduMapAPI_Map", "BaiduMapAPI_Search", "BaiduMapAPI_Utils"], path: sources + "PuntiviaInspector",
                resources: [.process("Resources")]),
        .testTarget(name: "PuntiviaInspectorTests", dependencies: ["PuntiviaInspector", "PuntiviaLocation"], path: "native/ios/Tests/PuntiviaInspectorTests"),
        .testTarget(name: "PuntiviaMapTests", dependencies: ["PuntiviaMap", "BaiduMapDriver"], path: "native/ios/Tests/PuntiviaMapTests"),
        .testTarget(name: "PuntiviaLocationTests", dependencies: ["PuntiviaLocation", "BaiduLocationDriver"], path: "native/ios/Tests/PuntiviaLocationTests")
    ]
)
