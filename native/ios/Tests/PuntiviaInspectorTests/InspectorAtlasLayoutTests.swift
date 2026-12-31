import SwiftUI
import XCTest
@testable import PuntiviaInspector

/// Exercises the production views without opening a location runtime, a map or a persistent store.
final class InspectorAtlasLayoutTests: XCTestCase {
    @MainActor func testLegacyAccentsMapToAvailableChoicesWithoutWritingOnRead() throws {
        let suite = "PuntiviaTests." + UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        for (previous, current) in [("pine", "silver"), ("lake", "blue"), ("clay", "auto")] {
            defaults.set(["accent": previous], forKey: "puntivia.inspector.display")
            let panel = InspectorDisplay(embedded: false, source: .init(), defaults: defaults)
            XCTAssertEqual(panel.choice(.accent), current)
            XCTAssertEqual(defaults.dictionary(forKey: "puntivia.inspector.display")?["accent"] as? String, previous)
        }
        let panel = InspectorDisplay(embedded: true, source: .init(accent: { .systemPink }), defaults: defaults)
        XCTAssertEqual(panel.accent, .systemPink)
        panel.choose(.accent, "gold")
        XCTAssertEqual(panel.choice(.accent), "gold")
        XCTAssertEqual(defaults.dictionary(forKey: "puntivia.inspector.display")?["accent"] as? String, "clay")
    }

    @MainActor func testBearingCrossesNorthByTheShortArcAndSettlesAtTheSensorAngle() {
        let clockwise = InspectorReticle.nextHeading(from: 359, to: 1, elapsed: 0.016)
        let counterclockwise = InspectorReticle.nextHeading(from: 1, to: 359, elapsed: 0.016)
        XCTAssertTrue(clockwise > 359 && clockwise < 361)
        XCTAssertTrue(counterclockwise < 1 && counterclockwise > -1)
        XCTAssertEqual(InspectorReticle.nextHeading(from: 359, to: 1, elapsed: 0.032),
                       InspectorReticle.nextHeading(from: clockwise, to: 1, elapsed: 0.016), accuracy: 1e-8)
        XCTAssertEqual(InspectorReticle.nextHeading(from: 360.99, to: 1, elapsed: 0.016), 1)
        XCTAssertEqual(InspectorReticle.nextHeading(from: -0.99, to: 359, elapsed: 0.016), 359)
    }

    @MainActor func testReticleFollowsTheLiveAnnotationWithoutAnotherCameraProjection() {
        let viewport = UIView(frame: CGRect(x: 0, y: 0, width: 340, height: 450))
        let container = UIView(frame: viewport.bounds.offsetBy(dx: 7, dy: 12))
        viewport.addSubview(container)
        let marker = UIView(frame: CGRect(x: 108.5, y: 150.25, width: 20, height: 20))
        container.addSubview(marker)
        let reticle = InspectorReticle()
        reticle.attach(to: marker)
        reticle.update(northAngle: -52)
        XCTAssertFalse(reticle.isHidden)
        XCTAssertFalse(reticle.isUserInteractionEnabled)
        reticle.setHeading(359)
        reticle.setHeading(1)
        XCTAssertNil(reticle.hitTest(CGPoint(x: reticle.bounds.midX, y: reticle.bounds.midY), with: nil))
        // Moving the provider's view alone must also move the centre of the scale.
        for point in [CGPoint(x: 175.5, y: 220), CGPoint(x: 120, y: 135), CGPoint(x: 12, y: 160)] {
            marker.center = point
            XCTAssertEqual(reticle.convert(CGPoint(x: reticle.bounds.midX, y: reticle.bounds.midY), to: viewport),
                           container.convert(point, to: viewport))
        }
        for edge in [CGPoint(x: 1, y: 125), CGPoint(x: 339, y: 125), CGPoint(x: 112, y: 1), CGPoint(x: 112, y: 449)] {
            marker.center = container.convert(edge, from: viewport)
            reticle.update(northAngle: 0)
            XCTAssertFalse(reticle.isHidden)
        }
        reticle.signalFix()
        reticle.clearReading()
        reticle.update(northAngle: 24)
        XCTAssertFalse(reticle.isHidden)
        let images = reticle.subviews.compactMap { $0 as? UIImageView }
        XCTAssertEqual(images.filter { !$0.isHidden }.count, 2)
        XCTAssertTrue(reticle.subviews.flatMap { $0.layer.sublayers ?? [] }.allSatisfy { $0.animation(forKey: "arrival") == nil })
        reticle.setHeading(42)
        XCTAssertEqual(images.filter { !$0.isHidden }.count, 3)
        let replacement = UIView(frame: CGRect(x: 144, y: 152, width: 24, height: 24))
        container.addSubview(replacement)
        reticle.attach(to: replacement)
        XCTAssertTrue(marker.subviews.isEmpty)
        XCTAssertEqual(reticle.center, CGPoint(x: 12, y: 12))
        reticle.update(northAngle: .nan)
        XCTAssertTrue(reticle.isHidden)
        reticle.update(northAngle: 0)
        XCTAssertFalse(reticle.isHidden)
        reticle.update(northAngle: nil)
        XCTAssertTrue(reticle.isHidden)
    }

    @MainActor func testMenuAndReadingSurfacesFitBothLocales() throws {
        guard #available(iOS 16, *) else { throw XCTSkip("Uses UIHostingController.sizeThatFits") }
        for language in ["zh-Hans", "en"] {
            let t = InspectorText(locale: Locale(identifier: language))
            XCTAssertEqual(t.usesChineseLabels, language == "zh-Hans")
            let width: CGFloat = t.usesChineseLabels ? 390 : 320
            for dark in [true, false] {
                let menu = InspectorTaskMenu(t: t, open: { _ in XCTFail("Layout must not navigate") },
                    recording: InspectorRecording(), background: nil, tasks: { XCTFail("Layout must not open tasks") },
                    record: { XCTFail("Layout must not start recording") })
                try render(menu, width: width, dark: dark, name: "directory", t: t)
                let rows = ["fixAccepted","coordinateRejected","providerFailed"].enumerated().map { index, outcome in
                    InspectorHistoryRecord(id: String(index), receivedAtMs: Int64(1700000000000 - 1000 * index),
                        outcome: outcome, fields: index == 0 ? ["accuracyMeters":"18","coordinateSystem":"bd09ll","source":"system"] : [:],
                        arguments: [:], actual: [:])
                }
                let reading = VStack(alignment: .leading,spacing: 0) {
                    InspectorCoordinateFace(t: t, system: "BD-09LL", status: t("coordinate_shared"), editable: true)
                    Text(t("logbook_title")).font(Font(InspectorStyle.display(30,chinese: t.usesChineseLabels))).padding(.vertical,24)
                    ForEach(rows) { row in
                        InspectorLogEntry(t: t, record: row, first: row.id == "0", last: row.id == "2", sameSecond: false)
                    }
                }
                try render(reading, width: width, dark: dark, name: "readings", t: t)
            }
        }
    }

    @available(iOS 16, *)
    @MainActor func testSharedReportLinksAndRequestWindowOnNarrowScreens() throws {
        let db = try InspectorHistoryDatabase(url:nil)
        let map = InspectorHistoryRecord(id:"map",receivedAtMs:100000,outcome:"cancelled",
            fields:["recordKind":"request","origin":"map","endedAtMs":"160000"],arguments:[:],actual:[:])
        let caller = InspectorHistoryRecord(id:"watch",receivedAtMs:125000,outcome:"cancelled",
            fields:["recordKind":"request","origin":"caller","endedAtMs":"147000"],arguments:[:],actual:[:])
        try db.saveRequests([map,caller],events:[],now:160000)
        var data = [InspectorHistoryRecord]()
        for i in 0..<60 {
            let fields = ["requestIDs":(25..<47).contains(i) ? "map\nwatch" : "map","sequence":String(i+1),
                "session":"test","attempt":"1","coordinateSystem":"wgs84","latitude":"1","longitude":"1"]
            data.append(.init(id:"s"+String(i),receivedAtMs:100000+Int64(i)*1000,
                outcome:i%3 == 0 ? "sampleOutOfOrder" : "fixAccepted",fields:fields,arguments:[:],actual:[:]))
        }
        try db.append(data,now:160000)
        let link = InspectorHistoryLink(.init(from:121000,until:141000),anchor:"s30")
        let parents = try db.evidence(data[30],link:link,now:160001)
        let archive = try InspectorRecordingArchive(url:nil), id = UUID()
        let opening = InspectorHistoryRecord(id:"trip",receivedAtMs:125000,outcome:"open",
                                             fields:["request":"watch"],arguments:[:],actual:[:])
        try archive.append(id,[.init(.open,125000,0,opening),.init(.report,130000,5000,data[30]),.init(.end,147000,22000)])
        try archive.rename(id,"Morning walk across the station to the office")
        let matches = try archive.associations(["map","watch"],receipt:"s30")
        let detail = try XCTUnwrap(db.evidence(map,link:link,now:160001).first)
        XCTAssertEqual(parents.count,2)
        XCTAssertEqual(detail.total.count,60)
        XCTAssertEqual(detail.hits.count,20)
        for language in ["zh-Hans","en"] {
            let t = InspectorText(locale:Locale(identifier:language))
            let reading = VStack(alignment:.leading,spacing:12) {
                InspectorReceiptParents(t:t,record:data[30],parents:parents,captures:matches,tasks:[],canReturn:{ $0 == "watch" }) { _ in }
                InspectorRequestContext(t:t,evidence:detail,animate:false) { _ in }
            }
            for dark in [true,false] { try render(reading,width:320,dark:dark,name:"links",t:t) }
        }
    }

    @available(iOS 16, *)
    @MainActor func testPinsKeepBothSnapshotClocksInACompactHeader() throws {
        let history = try InspectorHistoryDatabase(url:nil)
        let archive = try InspectorRecordingArchive(url:nil)
        for i in 0..<4 {
            let request = i == 0 || i == 3
            let fields = request ? ["recordKind":"request","profile":"watch","callbackCount":"2","session":"s\(i)"]
                                 : ["accuracyMeters":"118.5"]
            let report = InspectorHistoryRecord(id:"r\(i)",receivedAtMs:1000,outcome:request ? "stopped":"sampleOutOfOrder",
                                                fields:fields,arguments:[:],actual:[:])
            if request {
                try history.saveRequests([report],events:[],now:10000)
                for n in 1...2 {
                    let clock: Int64 = n == 1 ? 1100 : 9100
                    let data = ["session":"s\(i)","requestIDs":report.id,"attempt":"1","sequence":String(n),
                                "sampledAtMs":String(clock),"latitude":"31","longitude":"121.00\(n)","coordinateSystem":"wgs84"]
                    try history.append(InspectorHistoryRecord(id:"p\(i)-\(n)",receivedAtMs:clock,outcome:"fixAccepted",
                                                             fields:data,arguments:[:],actual:[:]),now:10000)
                }
            } else { try history.append(report,now:10000) }
            let view = request ? try history.evidence(report,link:.init(.init()),now:10000)[0] : nil
            let batch = try history.collect(.init(report,evidence:view,interrupted:false),now:10000)
            _ = try archive.save(batch,name:request ? "Site A":"Walk",stored:10020+Int64(i),pin:true)
        }
        let pinned = try archive.pins(page:0,excluding:nil)
        var items = pinned.items
        let mark = InspectorReviewMark(id:UUID(),reading:.received,first:1,last:2,
            startID:"p3-1",endID:"p3-2",frame:nil,name:"Long pause near the entrance to the underground station")
        items[0].shortcut = InspectorPinFocus(mark:mark,preview:"8000")
        let page = InspectorRecordingArchive.PinnedPage(items:items,total:pinned.total,index:pinned.index)
        let last = try archive.pins(page:1,excluding:nil)
        XCTAssertTrue(page.items[0].showSavedTime && page.items[0].showMilliseconds)
        XCTAssertTrue(last.items[1].showSavedTime && last.items[1].showMilliseconds)
        XCTAssertNotEqual(last.items[1].id,page.items[0].id)
        XCTAssertEqual(page.total,4)
        for language in ["zh-Hans","en"] {
            let t = InspectorText(locale:Locale(identifier:language))
            let view = VStack(spacing:12) {
                InspectorPinnedStrip(t:t,page:.init(items:[page.items[2]],total:1,index:0),previews:[:],
                    expanded:false,open:{ _ in },follow:{ _ in },toggle:{},jump:{ _ in })
                ForEach([false,true],id:\.self) { expanded in
                    InspectorPinnedStrip(t:t,page:page,previews:[:],expanded:expanded,
                        open:{ _ in },follow:{ _ in },toggle:{},jump:{ _ in })
                }
            }
            let list = InspectorPinList(t:t,page:page,previews:[:],selection:page.items[2].id,lifted:nil,
                                       undoIndex:1,select:{ _ in },change:{ _,_ in },restore:{},previous:{},more:{})
            for dark in [true,false] {
                try render(view,width:320,dark:dark,name:"pins",t:t)
                try render(list,width:320,dark:dark,name:"organizer",t:t)
            }
        }
    }

    @available(iOS 16, *)
    @MainActor func testArchiveDistinguishesFailureAndMixedReceiptsAtCompactWidth() throws {
        let history = try InspectorHistoryDatabase(url:nil)
        let request = InspectorHistoryRecord(id:"watch",receivedAtMs:1000,outcome:"cancelled",
            fields:["recordKind":"request","profile":"watch","callbackCount":"90","endedAtMs":"151000"],arguments:[:],actual:[:])
        let failure = InspectorHistoryRecord(id:"failed",receivedAtMs:1030,outcome:"failed",
            fields:["recordKind":"request","profile":"single","callbackCount":"0","nativeCode":"506","endedAtMs":"1080"],
            arguments:[:],actual:[:])
        try history.saveRequests([request,failure],events:[],now:151000)
        var rows = [InspectorHistoryRecord]()
        for i in 1...90 {
            rows.append(.init(id:"r\(i)",receivedAtMs:1000+Int64(i*1500),outcome:i%3 == 0 ? "fixAccepted":"sampleOutOfOrder",
                              fields:["session":"s","attempt":"1","sequence":String(i),"requestIDs":"watch","source":"wifi",
                                      "latitude":"31","longitude":"120","coordinateSystem":"wgs84","accuracyMeters":"118.5"],
                              arguments:[:],actual:[:]))
        }
        try history.append(rows,now:151000)
        let evidence = try history.evidence(request,link:.init(.init()),now:151000)[0]
        let mixed = InspectorSavedHistory.Summary(request,evidence:evidence,interrupted:false)
        XCTAssertEqual(mixed.skipped,60)
        XCTAssertEqual(mixed.used,30)
        let empty = InspectorSavedHistory.Summary(failure,evidence:nil,interrupted:false)
        let one = InspectorSavedHistory.Summary(rows[0],evidence:nil,interrupted:false)
        for language in ["zh-Hans","en"] {
            let t = InspectorText(locale:Locale(identifier:language))
            let view = VStack(spacing:0) {
                InspectorArchiveEntry(t:t,summary:mixed,start:1000,name:"Morning station reception",navigable:true)
                InspectorArchiveEntry(t:t,summary:empty,start:1030,navigable:true)
                InspectorArchiveEntry(t:t,summary:one,start:2500,navigable:true)
                InspectorArchiveEntry(t:t,summary:mixed,start:1000)
            }
            for dark in [true,false] { try render(view,width:320,dark:dark,name:"archive",t:t) }
        }
    }

    @available(iOS 16, *)
    @MainActor func testSnapshotsOfOneRequestUseActualClocksAcrossAQuietInterval() throws {
        let db = try InspectorHistoryDatabase(url:nil), archive = try InspectorRecordingArchive(url:nil)
        let start: Int64 = 1798525290000
        var previous = 0
        var request: InspectorHistoryRecord?
        for (n,name) in [(18,"出站前"),(56,"进入开阔区域"),(82,"回到办公室")] {
            var rows = [InspectorHistoryRecord]()
            for i in (previous+1)...n {
                let time = start+Int64(i*1500)+(i > 24 ? 12000:0)
                rows.append(.init(id:"r\(i)",receivedAtMs:time,
                                  outcome:i%7 == 0 || (20...38).contains(i) ? "sampleOutOfOrder":"fixAccepted",
                                  fields:["session":"s","attempt":"1","sequence":String(i),"requestIDs":"watch","source":"wifi",
                                          "latitude":"31","longitude":"120","coordinateSystem":"wgs84"],arguments:[:],actual:[:]))
            }
            previous = n
            let watch = InspectorHistoryRecord(id:"watch",receivedAtMs:start,outcome:"active",
                fields:["recordKind":"request","profile":"watch","session":"s","callbackCount":String(n)],arguments:[:],actual:[:])
            request = watch
            let now = try XCTUnwrap(rows.last).receivedAtMs+4621
            try db.saveRequests([watch],events:[],now:now)
            try db.append(rows,now:now)
            let view = try db.evidence(watch,link:.init(.init()),now:now)[0]
            let draft = InspectorSavedHistory.Draft(watch,evidence:view,interrupted:false)
            _ = try archive.save(db.collect(draft,now:now),name:name,stored:now)
        }
        let files = try archive.related(XCTUnwrap(request))
        XCTAssertEqual(files.count,3)
        for language in ["zh-Hans","en"] {
            let t = InspectorText(locale:Locale(identifier:language))
            for query in ["Wi-Fi",t("profile_watch")] {
                XCTAssertEqual(try archive.page(excluding:nil,search:query,from:0,until:Int64.max,page:0,
                                                section:.requests,t:t).items.count,3)
            }
            var items = files
            if !t.usesChineseLabels {
                let titles = ["Return to the office","Out in the open","At the station"]
                for i in items.indices { items[i].name = titles[i] }
            }
            let bars = try archive.timelines(items)
            XCTAssertEqual(bars[0].bins.prefix(15).map(\.time),bars[2].bins.prefix(15).map(\.time))
            XCTAssertEqual(try InspectorSnapshotTimeline.fraction(XCTUnwrap(bars[2].last),start,XCTUnwrap(bars[0].last)),
                           0.2,accuracy:0.001)
            XCTAssertEqual(InspectorSnapshotTimeline.fraction(5,5,5),0.5)
            let content = VStack(spacing:10) {
                InspectorArchiveReceipt(t:t,item:items[0],total:3,status:nil,expanded:true)
                InspectorSnapshotList(t:t,rows:bars,current:nil,open:{ _ in })
            }
            let saved = VStack(spacing:10) {
                InspectorSnapshotDisclosure(t:t,total:items.count,expanded:true)
                InspectorSnapshotList(t:t,rows:bars,current:items[1].id,open:{ _ in })
            }
            for dark in [true,false] {
                let width: CGFloat = t.usesChineseLabels ? 390:320
                try render(content,width:width,dark:dark,name:"snapshots",t:t)
                try render(saved,width:width,dark:dark,name:"siblings",t:t)
            }
        }
    }

    @available(iOS 16, *)
    @MainActor func testServiceRunCardsUseTheSameWidthInBothLanguages() throws {
        func request(_ id: String, _ a: Int64, _ b: Int64, _ keys: String) -> InspectorHistoryRecord {
            .init(id:"app:request:"+id,receivedAtMs:a,outcome:"completed",
                  fields:["recordKind":"request","session":"app","attemptKeys":keys,"profile":"watch","origin":"caller",
                          "startedAtMs":String(a),"endedAtMs":String(b),"callbackCount":"12000"],arguments:[:],actual:[:])
        }
        let current = request("2",150000,150001,"app:1")
        let peers = [request("1",99999,160001,"app:1"), request("3",150000,180000,"app:1\napp:2")]
        let events = ["checkingPermission","joinedProvider","firstFixTimeout","providerStopped"].enumerated().map { i, name in
            InspectorHistoryRecord(id:"e"+String(i),receivedAtMs:Int64(100000+20000*i),outcome:name,
                fields:["attemptKey":"app:1","failure":String(i==2)],arguments:[:],actual:[:])
        }
        let run = try XCTUnwrap(InspectorServiceRun.group(current,peers:peers,events:events).first)
        let partial = try XCTUnwrap(InspectorServiceRun.group(peers[1],peers:[],events:[]).last)
        for language in ["zh-Hans","en"] {
            let t = InspectorText(locale:Locale(identifier:language))
            let content = VStack(spacing:12) {
                InspectorRunDisclosure(t:t,run:run,index:0,numbered:false,expanded:.constant(true),canReturn:{ _ in false }) { _ in }
                InspectorRunDisclosure(t:t,run:partial,index:1,numbered:true,expanded:.constant(true),canReturn:{ _ in false }) { _ in }
            }
            for dark in [true,false] { try render(content,width:320,dark:dark,name:"service",t:t) }
        }
    }

    @available(iOS 16, *)
    @MainActor func testEventJournalBracketsKeepTiedEventsAndNeutralRequestsReadable() throws {
        let requests = ["map","caller"].enumerated().map { i, origin in
            InspectorHistoryRecord(id:"app:request:"+String(i),receivedAtMs:100000,outcome:"completed",
                fields:["recordKind":"request","session":"app","attemptKeys":"app:1","profile":"watch","origin":origin,
                        "startedAtMs":"100000","endedAtMs":"150000","callbackCount":"0"],arguments:[:],actual:[:])
        }
        let events = ["checkingPermission","joinedProvider","firstFixTimeout","providerStopped","mapAuthentication"].enumerated().map { i, name in
            InspectorHistoryRecord(id:"e"+String(i),receivedAtMs:100000+Int64(min(i,2)*25000),outcome:name,
                fields:["attemptKey":i==4 ? "app:0" : "app:1","attempt":i==4 ? "0" : "1",
                        "elapsedMs":i==4 ? "0" : String(min(i,2)*25000),"failure":String(i==2 || i==4)],arguments:[:],actual:[:])
        }
        let journal = InspectorEventJournal(events:events,requests:requests,now:200000,age:604800000)
        let matches = journal.select(.init()) { $0.outcome }.groups
        let run = try XCTUnwrap(matches.first { $0.entry.run != nil })
        let independent = try XCTUnwrap(matches.first { $0.entry.run == nil })
        for language in ["zh-Hans","en"] {
            let t = InspectorText(locale:Locale(identifier:language))
            let content = VStack(spacing:12) {
                InspectorJournalRow(t:t,match:run,index:0,filtered:false,
                                    state:.constant(.init(expanded:true,members:true,eventID:"e2"))) { _ in }
                InspectorJournalRow(t:t,match:independent,index:1,filtered:false,
                                    state:.constant(.init(expanded:true))) { _ in }
            }
            for dark in [true,false] { try render(content,width:320,dark:dark,name:"journal",t:t) }
        }
    }

    @available(iOS 16, *)
    @MainActor func testRequestRowsFitPreciseTimesAndLongCounts() throws {
        let request = InspectorHistoryRecord(id:"r", receivedAtMs:1000, outcome:"completed",
            fields:["recordKind":"request","endedAtMs":"386100000","callbackCount":"10000"],arguments:[:],actual:[:])
        var reader = try InspectorTrack.Reader(capacity:10000)
        var cards = [InspectorRequestReading.Card]()
        for count in [0,1,10000] {
            for index in reader.entries.count..<count {
                try reader.accept(.init(id:"s"+String(index),receivedAtMs:1001+Int64(index),outcome:"providerFailed",
                                        fields:[:],arguments:[:],actual:[:]))
            }
            cards.append(.init(request,reader:reader,path:[]))
        }
        for language in ["zh-Hans","en"] {
            let t = InspectorText(locale:Locale(identifier:language))
            let reading = VStack(spacing:0) {
                ForEach(cards.indices,id:\.self) { index in
                    InspectorRequestEntry(t:t,card:cards[index],matched:cards[index].retained,sameSecond:true,last:false)
                    InspectorRequestEntry(t:t,card:cards[index],matched:nil,sameSecond:false,last:false)
                }
            }
            for dark in [true,false] {
                try render(reading,width:320,dark:dark,name:"requests",t:t)
            }
        }
    }

    @available(iOS 16, *)
    @MainActor func testHistoryDatesWithDenseDaysQuietDaysAndAShortSelection() throws {
        let day = InspectorHistoryActivity.midnight(1_765_789_000_000)
        var data = InspectorHistoryActivity(captured:day+72_000_000,age:604_800_000,byReport:false)
        let start = day+48_000_000
        data.request(.init(id:"run",receivedAtMs:start,outcome:"completed",
                           fields:["endedAtMs":String(start+1_200_000)],arguments:[:],actual:[:]))
        for i in 0..<10_000 { data.receipt(start+Int64(i)*120,requests:"run") }
        data.finish()
        XCTAssertEqual(data.days[0].reports,10_000)
        XCTAssertEqual(data.days[0].requests,1)
        XCTAssertEqual(data.days[1].reports,0)
        for second in 0..<60 {
            let point = start+Int64(second)*1000
            let result = data.count(.init(point,point+60_000))
            XCTAssertEqual(result.reports,500)
            XCTAssertEqual(result.requests,1)
        }
        for language in ["zh-Hans","en"] {
            let t = InspectorText(locale:Locale(identifier:language))
            for dark in [false,true] {
                let draft = InspectorHistoryFilter(from:start,until:start+1000)
                let picker = InspectorHistoryDates(t:t,activity:data,draft:.constant(draft))
                try render(picker,width:320,dark:dark,name:"dates",t:t)
                let overnight = InspectorHistoryFilter(from:day-3_600_000,until:start+1_200_000)
                let adjacent = InspectorHistoryDates(t:t,activity:data,draft:.constant(overnight))
                try render(adjacent,width:320,dark:dark,name:"dates-overnight",t:t)
            }
        }
    }

    @available(iOS 16, *)
    @MainActor private func render<V: View>(_ content: V, width: CGFloat, dark: Bool, name: String, t: InspectorText) throws {
        let style: UIUserInterfaceStyle = dark ? .dark : .light
        let view = content.padding(.horizontal,24).padding(.vertical,20)
            .frame(maxWidth: .infinity, alignment: .leading)
            .foregroundColor(Color(uiColor: .pvInk))
            .background(InspectorMaterial(kind: .canvas))
            .environment(\.locale, t.locale)
            .environment(\.sizeCategory,t.usesChineseLabels ? .large : .extraExtraExtraLarge)
            .environment(\.colorScheme, dark ? .dark : .light)
        let controller = UIHostingController(rootView: view)
        controller.overrideUserInterfaceStyle = style
        if #available(iOS 16.4, *) { controller.safeAreaRegions = [] }
        let proposal = CGSize(width: width,height: 4000)
        let window = UIWindow(frame: CGRect(origin:.zero,size:controller.sizeThatFits(in:proposal)))
        window.overrideUserInterfaceStyle = style
        window.rootViewController = controller
        window.isHidden = false
        defer { window.isHidden = true; window.rootViewController = nil }
        controller.view.frame = window.bounds
        controller.view.layoutIfNeeded()
        // Mount before measuring. Opening a selected interval expands the editor in onAppear.
        CATransaction.flush()
        RunLoop.main.run(until: Date(timeIntervalSinceNow: 0.05))
        let size = controller.sizeThatFits(in:proposal)
        XCTAssertEqual(size.width,width,accuracy: 1)
        XCTAssertGreaterThan(size.height,350)
        XCTAssertLessThan(size.height,4000)
        window.frame = CGRect(origin:.zero,size:size)
        controller.view.frame = window.bounds
        controller.view.layoutIfNeeded()
        XCTAssertEqual(InspectorStyle.display(22,chinese: true).fontName,"PuntiviaDisplaySC-Regular")
        guard ProcessInfo.processInfo.environment["PUNTIVIA_REVIEW"] == "1" else { return }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 2
        let renderer = UIGraphicsImageRenderer(bounds: controller.view.bounds,format: format)
        // SwiftPM's logic-test host has no foreground application scene for drawHierarchy.
        CATransaction.flush()
        RunLoop.main.run(until: Date(timeIntervalSinceNow: 0.05))
        let image = renderer.image { context in controller.view.layer.render(in: context.cgContext) }
        XCTAssertEqual(image.size.width, width, accuracy: 1)
        let attachment = XCTAttachment(image: image, quality: .original)
        attachment.name = name + (dark ? "-dark" : "-light") + (t.usesChineseLabels ? "" : "-en")
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
