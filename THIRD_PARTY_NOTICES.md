# Third-party components

Puntivia integrates Baidu Maps Platform SDKs. Android resolves the location and map components from Maven Central. The iOS preparation script downloads the Baidu Location Kit 2.1.4 and Baidu Map Kit 8.0.0.1 XCFramework archives, including the map distribution's bundled zstd library. SDK binaries and map assets are obtained from their publishers. Applications using Baidu services need platform-specific credentials and must review the applicable terms and privacy disclosures. [Baidu Maps Platform](https://lbsyun.baidu.com/) · [Baidu Maps Platform privacy policy](https://lbsyun.baidu.com/index.php?title=openprivacy)

The Android Gradle wrapper is distributed by the Gradle project under the Apache License 2.0. [Gradle](https://github.com/gradle/gradle) · [Wrapper license](licenses/gradle-wrapper-LICENSE.txt)

The Inspector uses Fluvetro (Copyright 2026 SandroX), licensed under the Apache License, Version 2.0. Its rendering and motion code includes work derived from Osservio (Copyright 2026 SandroX) and AndroidLiquidGlass (Copyright 2025 Kyant). Retain the license and attribution notices distributed with Fluvetro.

The optional inspector distributes Instrument Serif by the Instrument Serif project authors under the SIL Open Font License 1.1. Each inspector resource bundle includes the original copyright and license in OFL.txt.

The optional iOS indoor variant uses Baidu’s 2.1.4 indoor device distribution and ZipArchive 2.6.0 with its bundled minizip sources. The preparation script keeps their upstream licenses with the local source inputs. [Baidu iOS downloads](https://lbsyun.baidu.com/docs/ios?title=ios-locsdk/getsdk-ios-download) · [ZipArchive license](https://github.com/ZipArchive/ZipArchive/blob/2.6.0/LICENSE.txt)

The optional walking and cycling integration uses Baidu's Android Map-BWNavi 9.0.2 distribution and iOS 8.0.0 device frameworks. The iOS distribution includes WalkNavi, Masonry, OpenCV and zstd. The local build prepares the required components and resources from the verified vendor archive. Review the distributed components and license requirements before shipping an application. [Android cycling guidance](https://lbsyun.baidu.com/docs/android?title=androidsdk/guide/navigation/bikenavi) · [iOS setup](https://lbsyun.baidu.com/docs/ios?title=iossdk/guide/navigation/allocation)
