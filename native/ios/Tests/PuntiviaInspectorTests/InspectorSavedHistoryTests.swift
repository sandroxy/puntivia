import SQLite3
import XCTest
import PuntiviaLocation
@testable import PuntiviaInspector

final class InspectorSavedHistoryTests: XCTestCase {
    private func row(_ id: String, _ ms: Int64, _ status: String, _ fields: [String:String]) -> InspectorHistoryRecord {
        .init(id:id,receivedAtMs:ms,outcome:status,fields:fields,arguments:["rate":"1"],actual:["rate":"0"])
    }

    func testSnapshotsDistinguishMissingReportsFromZeroAndKeepTheirOwnBoundary() throws {
        let source = try InspectorHistoryDatabase(url:nil)
        let store = try InspectorRecordingArchive(url:nil)
        let watch = row("s:w",100,"active",["recordKind":"request","session":"s","callbackCount":"2"])
        let failed = row("s:f",101,"failed",["recordKind":"request","session":"s","callbackCount":"0","nativeCode":"506"])
        try source.saveRequests([watch,failed],events:[],now:104)
        for r in [failed,watch] {
            let view = try source.evidence(r,link:.init(.init()),now:104)[0]
            let draft = InspectorSavedHistory.Draft(r,evidence:view,interrupted:false)
            XCTAssertEqual(draft.summary.incomplete,r == watch)
            XCTAssertEqual(draft.summary.ongoing,r == watch)
            XCTAssertTrue(try store.save(source.collect(draft,now:104),name:"test",pin:r == watch).created)
        }
        try source.append(row("p",102,"sampleOutOfOrder",["session":"s","requestIDs":"s:w"]),now:104)
        let next = try source.evidence(watch,link:.init(.init()),now:104)[0]
        let draft = InspectorSavedHistory.Draft(watch,evidence:next,interrupted:false)
        let captured = try source.collect(draft,now:104)
        XCTAssertTrue(try store.save(captured,name:"test").created)
        try source.clear()
        let files = try store.page(excluding:nil,search:"",from:0,until:200,page:0).items
        XCTAssertEqual(files.count,3)
        guard files.count == 3 else { return }
        XCTAssertEqual(files[0].saved?.code,"506")
        XCTAssertNil(try store.saved(files[0]).track)
        XCTAssertEqual(files[1].saved?.skipped,1)
        XCTAssertEqual(files[2].saved?.count,0)
        let siblings = try store.related(watch)
        XCTAssertEqual(siblings.count,2)
        XCTAssertFalse(siblings[0].pinned)
        XCTAssertTrue(siblings[1].pinned)
        XCTAssertEqual(try store.pins(page:0,excluding:nil).items.first?.id,siblings[1].id)
        XCTAssertEqual(siblings[0].id,files[1].id)
        XCTAssertEqual(try store.timelines(siblings)[0].last,102)
        XCTAssertNil(try store.timelines(siblings)[1].last)
        XCTAssertEqual(try store.page(excluding:nil,search:"506",from:0,until:200,page:0).items.count,1)
        try store.renameSaved(siblings[0].id,name:"  日常  ")
        let first = try XCTUnwrap(store.page(excluding:nil,search:"日常",from:0,until:200,page:0).items.first)
        XCTAssertEqual(first.name,"日常")
        XCTAssertEqual(first.updated,siblings[0].updated)
        XCTAssertTrue(try store.related(row(watch.id,100,"fixAccepted",[:])).isEmpty)
        let duplicate = try store.save(captured,name:"changed")
        XCTAssertFalse(duplicate.created)
        XCTAssertEqual(duplicate.id,first.id)
        XCTAssertEqual(try store.related(watch)[0].name,"日常")
        XCTAssertEqual(try store.related(watch)[1].name,"test")
        try store.renameSaved(first.id,name:"  ")
        XCTAssertNil(try store.related(watch)[0].name)
        XCTAssertThrowsError(try store.renameSaved(UUID(),name:"x"))
        XCTAssertEqual(files[2].saved?.incomplete,true)
    }

    @MainActor func testSwitchingSavedCopiesReturnsStraightToTheOriginalRequest() throws {
        let source = try InspectorHistoryDatabase(url:nil)
        let store = try InspectorRecordingArchive(url:nil)
        let r = row("s:r",1,"active",["recordKind":"request","profile":"watch","session":"s","callbackCount":"1"])
        try source.saveRequests([r],events:[],now:10)
        for n in 0...1 {
            if n > 0 { try source.append(row("r",2,"sampleOutOfOrder",["requestIDs":r.id]),now:10) }
            let view = try source.evidence(r,link:.init(.init()),now:10)[0]
            _ = try store.save(source.collect(.init(r,evidence:view,interrupted:false),now:10),name:"same",stored:10+Int64(n))
        }
        let files = try store.related(r)
        XCTAssertEqual(files.count,2)
        let runtime = try PuntiviaLocation.configure()
        let owner = PuntiviaInspectorController(runtime:runtime)
        let original = InspectorToolsScreen(owner:owner,page:.historyRecord)
        original.historyRecord = r
        let navigation = UINavigationController(rootViewController:original)
        let prior = runtime.hasConsent
        runtime.setConsent(true)
        defer { runtime.setConsent(prior); owner.disconnect() }
        for item in files {
            let screen = try XCTUnwrap(navigation.topViewController as? InspectorToolsScreen)
            screen.openSavedHistory(try store.saved(item))
            XCTAssertEqual(navigation.viewControllers.count,2)
            XCTAssertEqual((navigation.topViewController as? InspectorToolsScreen)?.savedHistory?.item.id,item.id)
        }
        navigation.popViewController(animated:false)
        XCTAssertTrue(navigation.topViewController === original)
    }

    func testFailingToAttachAPinRollsBackOnlyTheNewSnapshot() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString,isDirectory:true)
        defer { try? FileManager.default.removeItem(at:dir) }
        let file = dir.appendingPathComponent("rollback")
        let source = try InspectorHistoryDatabase(url:nil)
        let prior = row("p",100,"sampleOutOfOrder",[:]), next = row("q",102,"sampleOutOfOrder",[:])
        try source.append([prior,next],now:105)
        let old = try source.collect(.init(prior,evidence:nil,interrupted:false),now:105)
        let data = try source.collect(.init(next,evidence:nil,interrupted:false),now:105)
        let key = try InspectorRecordingArchive(url:file).save(old,name:"old",pin:true).id
        let trip = UUID()
        do {
            let db = try InspectorRecordingArchive(url:file)
            try db.append(trip,[.init(.open,300,0),.init(.end,301,1)])
            try db.setPin(trip,recording:true,pinned:true,protecting:nil)
        }
        var connection: OpaquePointer?
        XCTAssertEqual(sqlite3_open(file.appendingPathExtension("saved").path,&connection),SQLITE_OK)
        let sql = """
            CREATE TRIGGER reject_pin BEFORE INSERT ON home_pins BEGIN SELECT RAISE(ABORT,'busy'); END;
            CREATE TRIGGER reject_move BEFORE UPDATE OF position ON home_pins BEGIN SELECT RAISE(ABORT,'busy'); END;
            """
        XCTAssertEqual(sqlite3_exec(connection,sql,nil,nil,nil),SQLITE_OK)
        XCTAssertEqual(sqlite3_close(connection),SQLITE_OK)
        let store = try InspectorRecordingArchive(url:file)
        XCTAssertThrowsError(try store.save(data,name:"new",pin:true))
        XCTAssertEqual(try store.page(excluding:nil,search:"",from:0,until:200,page:0).items.count,1)
        let pinned = try store.pins(page:0,excluding:nil).items[1]
        XCTAssertEqual(pinned.id,key)
        XCTAssertThrowsError(try store.changePin(pinned,.promote,protecting:nil))
        let after = try store.pins(page:0,excluding:nil)
        XCTAssertEqual(after.items.map(\.id),[trip,key])
        XCTAssertEqual(after.items[1].pinPosition,pinned.pinPosition)
        XCTAssertTrue(try store.save(data,name:"new").created)
    }

    func testHomePinsFollowSpecificCopiesWithoutResortingTheArchive() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString,isDirectory:true)
        defer { try? FileManager.default.removeItem(at:url) }
        let file = url.appendingPathComponent("records"), trip = UUID()
        let source = try InspectorHistoryDatabase(url:nil)
        var ids = [UUID]()
        do {
            let store = try InspectorRecordingArchive(url:file)
            XCTAssertEqual(try store.pins(page:0,excluding:nil).total,0)
            try store.append(trip,[.init(.open,1,0),.init(.end,2,1)])
            XCTAssertThrowsError(try store.setPin(trip,recording:true,pinned:true,protecting:trip))
            for i in 0..<4 {
                let report = row("p\(i)",100+Int64(i),"sampleOutOfOrder",[:])
                try source.append(report,now:105)
                let data = try source.collect(.init(report,evidence:nil,interrupted:false),now:105)
                let id = try store.save(data,name:"same",stored:110).id
                XCTAssertFalse(try store.pinned(id,recording:false))
                XCTAssertEqual(try store.save(data,name:"unused",stored:110,pin:true).id,id)
                XCTAssertFalse(try store.save(data,name:"same",stored:111).created)
                XCTAssertTrue(try store.pinned(id,recording:false))
                ids.append(id)
            }
            try store.setPin(trip,recording:true,pinned:true,protecting:nil)
            try store.setPin(ids[0],recording:false,pinned:true,protecting:nil)
            XCTAssertEqual(try store.pins(page:0,excluding:trip).total,4)
            XCTAssertEqual(try store.pins(page:0,excluding:nil).items.map(\.id),[trip,ids[3],ids[2]])
            XCTAssertEqual(try store.pins(page:1,excluding:nil).items.map(\.id),[trip,ids[1],ids[0]])
            XCTAssertEqual(try store.page(excluding:nil,search:"",from:0,until:200,page:0).items.first?.id,ids[3])
            try store.renameSaved(ids[0],name:"retained")
            try source.clear()
        }
        let store = try InspectorRecordingArchive(url:file)
        XCTAssertEqual(try store.pins(page:1,excluding:nil).items.last?.name,"retained")
        try store.deleteSaved(ids[3])
        try store.delete(trip,entries:2,protecting:nil)
        XCTAssertEqual(try store.pins(page:1,excluding:nil).total,3)
        XCTAssertEqual(try store.pins(page:1,excluding:nil).index,0)
        try store.setPin(ids[0],recording:false,pinned:false,protecting:nil)
        XCTAssertEqual(try store.pins(page:0,excluding:nil).total,2)
        XCTAssertEqual(try store.page(excluding:nil,search:"",from:0,until:200,page:0).items.count,3)
        XCTAssertThrowsError(try store.setPin(UUID(),recording:false,pinned:true,protecting:nil))
    }

    func testLeadStaysVisibleAcrossPagesAndUndoRestoresItsExactSlot() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString,isDirectory:true)
        defer { try? FileManager.default.removeItem(at:dir) }
        let file = dir.appendingPathComponent("pins")
        let ids = (0..<50).map { _ in UUID() }
        do {
            let db = try InspectorRecordingArchive(url:file)
            for (i,id) in ids.enumerated() {
                try db.append(id,[.init(.open,1,0),.init(.end,2,1)])
                try db.setPin(id,recording:true,pinned:true,protecting:nil)
                let tail = try db.pins(page:99,excluding:nil)
                XCTAssertEqual(tail.pages,max(1,(i+1)/2))
                XCTAssertEqual(tail.items.first?.id,id)
                if i == 0 {
                    let only = tail.items[0]
                    try db.changePin(only,.unpin,protecting:nil)
                    XCTAssertEqual(try db.pins(page:0,excluding:nil).total,0)
                    try db.changePin(only,.restore,protecting:nil)
                    XCTAssertEqual(try db.pins(page:0,excluding:nil).items.first?.id,id)
                }
                XCTAssertLessThanOrEqual(tail.items.count,3)
            }
            let tail = try db.pins(page:24,excluding:nil)
            XCTAssertEqual(tail.items.count,2)
            let last = tail.items[1]
            try db.changePin(last,.promote,protecting:nil)
            XCTAssertThrowsError(try db.changePin(last,.unpin,protecting:nil))
            let head = try db.pins(page:0,excluding:nil)
            XCTAssertEqual(head.items.map(\.id),[ids[0],ids[49],ids[48]])
            let slice = try db.pins(page:0,excluding:nil,neighbours:24)
            XCTAssertEqual(slice.items.count,25)
            let selected = slice.items[19]
            XCTAssertEqual(try db.pins(page:0,excluding:nil,anchor:selected).index,9)
            try db.changePin(selected,.unpin,protecting:nil)
            XCTAssertEqual(try db.pins(page:9,excluding:nil).items[1].id,ids[30])
            try db.changePin(selected,.restore,protecting:nil)
            XCTAssertEqual(try db.pins(page:9,excluding:nil).items[1].id,selected.id)
            let lead = head.items[0]
            try db.changePin(lead,.unpin,protecting:nil)
            XCTAssertEqual(try db.pins(page:0,excluding:nil).items[0].id,ids[49])
            try db.changePin(lead,.restore,protecting:nil)
            try db.changePin(selected,.unpin,protecting:nil)
            try db.delete(selected.id,entries:2,protecting:nil)
            XCTAssertThrowsError(try db.changePin(selected,.restore,protecting:nil))
        }
        let reopened = try InspectorRecordingArchive(url:file)
        XCTAssertEqual(try reopened.pins(page:0,excluding:nil).items.first?.id,ids[0])
        XCTAssertEqual(try reopened.pins(page:0,excluding:nil).total,49)
    }

    func testSavingFromReviewFreezesTheDisplayedPrefixAndCommitsTheMarkWithIt() async throws {
        let source = try InspectorHistoryDatabase(url:nil)
        let store = try InspectorRecordingArchive(url:nil)
        let request = row("s:w",100,"active",["recordKind":"request","profile":"watch","session":"s","callbackCount":"4"])
        try source.saveRequests([request],events:[],now:180)
        for i in 1...4 {
            let f = ["session":"s","attempt":"1","sequence":String(i),"requestIDs":request.id,
                     "coordinateSystem":"wgs84","latitude":"31.23","longitude":"121.47"+String(i)]
            try source.append(row("o"+String(i),100+10*Int64(i),i==2 ? "sampleOutOfOrder":"fixAccepted",f),now:180)
        }
        let view = try source.evidence(request,link:.init(.init()),now:180)[0]
        let draft = InspectorSavedHistory.Draft(request,evidence:view,interrupted:false)
        let track = try source.track(view,now:180)
        var focus = InspectorTrackProfile.Focus(track:track)
        focus.compare(.all,at:1)
        var pair = try XCTUnwrap(InspectorReviewMark.analysis(focus))
        pair.name = "  jump  "
        try source.append(row("late",190,"providerUnavailable",["session":"s","requestIDs":request.id]),now:200)
        let batch = try source.collect(draft,now:200)
        XCTAssertEqual(batch.reports.count,4)
        let wrong = InspectorReviewMark(id:pair.id,reading:pair.reading,first:pair.first,last:pair.last,
                                        startID:pair.startID,endID:"other",frame:pair.frame,name:"")
        XCTAssertThrowsError(try store.save(batch,name:"",mark:wrong)) { error in
            XCTAssertTrue(error is InspectorHistoryDatabase.ReceiptsChanged)
        }
        XCTAssertNil(try store.matching(batch))
        let result = try store.save(batch,name:"",mark:pair)
        XCTAssertTrue(result.created)
        XCTAssertEqual(try store.matching(batch),result.id)
        XCTAssertEqual(try store.pins(page:0,excluding:nil).total,0)
        let target = InspectorReviewMark.Target(id:result.id,recording:false)
        XCTAssertEqual(try store.marks(target).first?.name,"jump")
        let point = try XCTUnwrap(InspectorReviewMark.replay(track,at:0,frame:nil))
        XCTAssertFalse(try store.save(batch,name:"",mark:point).created)
        XCTAssertEqual(try store.marks(target).count,2)
        let excluded = try InspectorTrackProcessing(track,rules:.init(accuracy:"10"))
        let rule = try XCTUnwrap(InspectorTrial.mark(excluded,nil,1))
        XCTAssertEqual(rule.trial?.decision,.accuracyUnknown)
        XCTAssertEqual(rule.trial?.result,0)
        XCTAssertFalse(try store.save(batch,name:"",mark:rule).created)
        let sourceLine = InspectorLineSource(try InspectorTrackProcessing(track),processed:false)
        let raw = try await InspectorTrackLine.Engine(sourceLine,coordinates:track.stops.map(\.coordinate)).render(0)
        let rawMark = try XCTUnwrap(InspectorTrial.mark(excluded,raw,1))
        XCTAssertEqual(rawMark.trial?.base,.raw)
        XCTAssertEqual(rawMark.trial?.rules.count,0)
        XCTAssertFalse(try store.save(batch,name:"",mark:rawMark).created)
        XCTAssertEqual(try store.marks(target).count,4)
        let more = try source.evidence(request,link:.init(.init()),now:200)[0]
        let next = try source.collect(.init(request,evidence:more,interrupted:false),now:200)
        // The duplicate mark ID forces an insert failure after writing the second snapshot.
        XCTAssertThrowsError(try store.save(next,name:"",mark:pair))
        XCTAssertNil(try store.matching(next))
        XCTAssertEqual(try store.related(request).count,1)
        try source.clear()
        XCTAssertThrowsError(try source.collect(draft,now:200))
        let copy = try XCTUnwrap(store.saved(store.related(request)[0]).track)
        XCTAssertEqual(copy.retained,4)
        XCTAssertNotNil(pair.resolve(in:copy))
        for saved in try store.marks(target) {
            XCTAssertNotNil(saved.resolve(in:copy))
            guard let trial = saved.trial else { continue }
            let current = try await trial.calculate(copy).current
            XCTAssertTrue(saved.matches(current))
        }
        XCTAssertEqual(try store.pins(page:0,excluding:nil).total,0)
    }

    func testMarkedPairReopensFromFrozenReportsRegardlessOfPinAndPlaybackPosition() throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString,isDirectory:true)
        defer { try? FileManager.default.removeItem(at:folder) }
        let file = folder.appendingPathComponent("records")
        let source = try InspectorHistoryDatabase(url:nil)
        let time: Int64 = 1798693200000
        let now = time + 900000
        let request = row("s:w",time,"stopped",["recordKind":"request","profile":"watch","session":"s","callbackCount":"431"])
        try source.saveRequests([request],events:[],now:now)
        var records = [InspectorHistoryRecord]()
        for i in 1...431 {
            let fields = ["session":"s","attempt":"1","sequence":String(i),"requestIDs":"s:w",
                          "longitude":String(121.470 + Double(min(i,80))*0.00002 + (i>=27 ? 0.0012 : 0)),
                          "latitude":"31.23","coordinateSystem":"wgs84","sampledAtMs":String(time+Int64(i)*2000),
                          "source":i<27 ? "wifi":"network","accuracyMeters":i==27 ? "54":"12","speedMetersPerSecond":"1.3"]
            records.append(row("p\(i)",time+Int64(i)*2000+105,(24...26).contains(i) ? "networkCacheReplay":"fixAccepted",fields))
        }
        try source.append(records,now:now)
        let view = try source.evidence(request,link:.init(.init()),now:now)[0]
        let batch = try source.collect(.init(request,evidence:view,interrupted:false),now:now)
        let target: InspectorReviewMark.Target
        do {
            let db = try InspectorRecordingArchive(url:file)
            target = .init(id:try db.save(batch,name:"",stored:now,pin:true).id,recording:false)
            let item = try XCTUnwrap(db.pins(page:0,excluding:nil).items.first)
            let track = try XCTUnwrap(db.saved(item).track)
            var focus = InspectorTrackProfile.Focus(track:track)
            focus.compare(.all,at:23)
            let pair = try XCTUnwrap(InspectorReviewMark.analysis(focus))
            XCTAssertEqual(pair.span,23...27)
            XCTAssertEqual(track.reports.counts(pair.span).discarded,3)
            try db.editMark(target,pair,replacing:nil,name:"  gap  ",protecting:nil)
            XCTAssertThrowsError(try db.editMark(target,pair,replacing:nil,name:"copy",protecting:nil))
            focus.metric = .intervals
            focus.clock = .received
            let clock = try XCTUnwrap(InspectorReviewMark.analysis(focus))
            try db.editMark(target,clock,replacing:nil,name:"",protecting:nil)
            // Another snapshot of the same request may contain the exact same point IDs.
            try source.append(row("p432",now,"sampleOutOfOrder",["session":"s","requestIDs":"s:w"]),now:now)
            let next = try source.evidence(request,link:.init(.init()),now:now)[0]
            let data = try source.collect(.init(request,evidence:next,interrupted:false),now:now)
            let other = InspectorReviewMark.Target(id:try db.save(data,name:"",stored:now).id,recording:false)
            XCTAssertNotEqual(target,other)
            XCTAssertTrue(try db.marks(other).isEmpty)
            focus.compare(.all,at:23)
            let otherPair = try XCTUnwrap(InspectorReviewMark.analysis(focus))
            XCTAssertTrue(otherPair.matches(pair))
            try db.editMark(other,otherPair,replacing:nil,name:"later",protecting:nil)
            let jump = InspectorPinFocus.make(pair,pair.resolve(in:track))
            XCTAssertThrowsError(try db.choose(other,previous:db.selection(other),next:jump,protecting:nil))
            XCTAssertFalse(try db.pinned(other.id,recording:false))
            try db.choose(target,previous:db.selection(target),next:jump,protecting:nil)
            let first = try XCTUnwrap(db.pins(page:0,excluding:nil).items.first)
            XCTAssertEqual(first.shortcut?.mark.name,"gap")
            XCTAssertEqual(Double(jump.preview),focus.pair?.meters)
            XCTAssertEqual(try InspectorPinDestination(db,item:first)?.start?.focus?.displayedPair?.end,23)
            try db.choose(target,previous:db.selection(target),next:.make(clock,clock.resolve(in:track)),protecting:nil)
            XCTAssertNil(try InspectorPinDestination(db,item:first))
            let fresh = try XCTUnwrap(db.pins(page:0,excluding:nil).items.first)
            XCTAssertEqual(first.pinPosition,fresh.pinPosition)
            XCTAssertEqual(try InspectorPinDestination(db,item:fresh)?.start?.focus?.clock,.received)
            try db.deleteSaved(other.id)
            XCTAssertTrue(try db.marks(other).isEmpty)
            try db.setPin(target.id,recording:false,pinned:false,protecting:nil)
        }
        try source.clear()
        let db = try InspectorRecordingArchive(url:file)
        let marks = try db.marks(target)
        XCTAssertEqual(marks.map(\.name),["gap",""])
        let item = try XCTUnwrap(db.page(excluding:nil,search:"",from:0,until:now+1,page:0).items.first)
        let track = try XCTUnwrap(db.saved(item).track)
        XCTAssertEqual(marks[0].resolve(in:track)?.focus?.displayedPair?.end,23)
        XCTAssertEqual(marks[1].resolve(in:track)?.focus?.clock,.received)
        try db.editMark(target,marks[0],replacing:marks[0],name:"signal",protecting:nil)
        XCTAssertThrowsError(try db.editMark(target,marks[0],replacing:marks[0],name:nil,protecting:nil))
        try db.editMark(target,marks[1],replacing:marks[1],name:nil,protecting:nil)
        XCTAssertEqual(try db.marks(target).map(\.name),["signal"])
        try db.deleteSaved(target.id)
        XCTAssertTrue(try db.marks(target).isEmpty)
        XCTAssertThrowsError(try db.editMark(target,marks[0],replacing:nil,name:"",protecting:nil))
    }

    func testFullFrozenRequestAndOneReceiptSurviveOrdinaryEvictionIndependently() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString,isDirectory:true)
        defer { try? FileManager.default.removeItem(at:url) }
        let source = try InspectorHistoryDatabase(url:nil)
        let r = row("s:a",100,"active",["recordKind":"request","session":"s","attemptKeys":"s:1","callbackCount":"3"])
        let peer = row("s:b",101,"active",r.fields)
        let event = row("e",101,"providerStarted",["attemptKey":"s:1","details":"unrelated"])
        try source.saveRequests([r,peer],events:[event],now:104)
        let data = (1...4).map { i in
            row("p\(i)",100+Int64(i),i == 2 ? "sampleOutOfOrder" : "fixAccepted",
                ["session":"s","attempt":"1","sequence":String(i),"requestIDs":"s:a\ns:b",
                 "longitude":"0","latitude":"0","coordinateSystem":"wgs84"])
        }
        try source.append(Array(data.prefix(3)),now:104)
        let view = try source.evidence(r,link:.init(.init(category:"discarded")),now:104)[0]
        let all = InspectorSavedHistory.Draft(r,evidence:view,interrupted:false)
        try source.append(data[3],now:104)
        try source.saveRequests([],events:[row("late",104,"providerStopped",["attemptKey":"s:1"])],now:104)
        let batch = try source.collect(all,now:104)
        XCTAssertEqual(batch.shared,["s:1"])
        XCTAssertEqual(batch.events.map(\.id),[event.id])
        XCTAssertEqual(batch.events.first?.fields,["attemptKey":"s:1"])
        XCTAssertEqual(batch.events.first?.arguments,[:])
        let file = url.appendingPathComponent("records")
        let id: UUID
        do {
            let store = try InspectorRecordingArchive(url:file)
            id = try store.save(batch,name:"  case  ").id
            let again = try store.save(batch,name:"other")
            XCTAssertFalse(again.created)
            XCTAssertEqual(again.id,id)
            let single = InspectorSavedHistory.Draft(data[1],evidence:nil,interrupted:false)
            _ = try store.save(source.collect(single,now:104),name:"case")
            let live = UUID()
            try store.append(live,[.init(.open,101,0),.init(.end,102,1)])
            XCTAssertEqual(try store.page(excluding:nil,search:"",from:0,until:200,page:0).items.map(\.started),[102,101,100])
            XCTAssertEqual(try store.page(excluding:live,search:"",from:0,until:200,page:0).items.count,2)
        }
        try source.clear()
        XCTAssertThrowsError(try source.collect(all,now:104))
        let store = try InspectorRecordingArchive(url:file)
        let item = try XCTUnwrap(store.page(excluding:nil,search:"CASE",from:0,until:200,page:0,section:.requests).items.first)
        let opened = try store.saved(item)
        XCTAssertEqual(opened.track?.retained,3)
        XCTAssertEqual(item.saved?.skipped,1)
        XCTAssertEqual(item.saved?.same,true)
        XCTAssertEqual(opened.record,r)
        XCTAssertEqual(try store.savedReport(id,number:2,expected:data[1].id),data[1])
        XCTAssertThrowsError(try store.savedReport(id,number:1,expected:data[1].id))
        try store.deleteSaved(id)
        XCTAssertThrowsError(try store.saved(item))
        let page = try store.page(excluding:nil,search:"case",from:0,until:200,page:0,section:.receipts)
        XCTAssertEqual(try store.saved(page.items[0]).record,data[1])
    }
}
