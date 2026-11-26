// swift-tools-version: 5.9
import PackageDescription

let vendor = "native/ios/Vendor/"
let sources = "native/ios/Sources/"
let package = Package(
    name: "Puntivia",
    defaultLocalization: "en",
    platforms: [.iOS(.v15)],
    products: [
        .library(name: "PuntiviaLocation", targets: ["PuntiviaLocation"]),
        .library(name: "PuntiviaMap", targets: ["PuntiviaMap"]),
        .library(name: "PuntiviaInspector", targets: ["PuntiviaInspector"])
    ],
    targets: [
        .binaryTarget(name: "BMKLocationKit", path: vendor + "BMKLocationKit.xcframework"),
        .binaryTarget(name: "BaiduMapAPI_Base", path: vendor + "BaiduMapAPI_Base.xcframework"),
        .binaryTarget(name: "BaiduMapAPI_Map", path: vendor + "BaiduMapAPI_Map.xcframework"),
        .binaryTarget(name: "BaiduMapAPI_Search", path: vendor + "BaiduMapAPI_Search.xcframework"),
        .binaryTarget(name: "libzstd", path: vendor + "libzstd.xcframework"),
        .target(name: "BaiduLocationDriver", dependencies: ["BMKLocationKit"], path: sources + "BaiduLocationDriver",
                linkerSettings: [.linkedFramework("CoreLocation"), .linkedFramework("CoreTelephony"),
                                 .linkedFramework("SystemConfiguration"), .linkedFramework("Security"), .linkedLibrary("c++")]),
        .target(name: "PuntiviaLocation", dependencies: ["BaiduLocationDriver"], path: sources + "PuntiviaLocation"),
        .target(name: "BaiduMapDriver", dependencies: ["BaiduMapAPI_Base", "BaiduMapAPI_Map", "BaiduMapAPI_Search", "libzstd"],
                path: sources + "BaiduMapDriver", linkerSettings: [
                    .linkedFramework("CoreGraphics"), .linkedFramework("CoreLocation"), .linkedFramework("CoreTelephony"),
                    .linkedFramework("OpenGLES"), .linkedFramework("QuartzCore"), .linkedFramework("Security"),
                    .linkedFramework("SystemConfiguration"), .linkedFramework("Accelerate"), .linkedFramework("AVFAudio"),
                    .linkedLibrary("sqlite3"), .linkedLibrary("c++"), .linkedLibrary("z")
                ]),
        .target(name: "PuntiviaMap", dependencies: ["PuntiviaLocation", "BaiduMapDriver"], path: sources + "PuntiviaMap"),
        .target(name: "PuntiviaInspector", dependencies: ["PuntiviaLocation", "PuntiviaMap"], path: sources + "PuntiviaInspector",
                resources: [.process("Resources")]),
        .testTarget(name: "PuntiviaInspectorTests", dependencies: ["PuntiviaInspector", "PuntiviaLocation"], path: "native/ios/Tests/PuntiviaInspectorTests"),
        .testTarget(name: "PuntiviaLocationTests", dependencies: ["PuntiviaLocation", "BaiduLocationDriver"], path: "native/ios/Tests/PuntiviaLocationTests")
    ]
)
