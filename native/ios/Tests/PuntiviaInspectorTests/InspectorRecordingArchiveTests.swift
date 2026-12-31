import SQLite3
import XCTest

@testable import PuntiviaInspector

final class InspectorRecordingArchiveTests: XCTestCase {
    private typealias Event = InspectorRecordingArchive.Event

    private func report(_ i: Int, _ outcome: String = "fixAccepted", _ setting: String = "high") -> Event {
        let fields = [
            "session": "s", "attempt": "1", "sequence": String(i), "latitude": "31",
            "longitude": "120", "coordinateSystem": "wgs84",
        ]
        let wall = Int64(i) * 1000
        let row = InspectorHistoryRecord(
            id: "id\(i)", receivedAtMs: wall, outcome: outcome, fields: fields,
            arguments: ["preference": setting], actual: ["value": "0"])
        return Event(.report, wall, wall - 500, row)
    }

    func testBackgroundReceiptsFollowTheClockEvenIfDeliveredAfterReturning() throws {
        let data = try InspectorRecording.Capture(capacity:8)
        data.begin(0,wall:500,timeout:nil,background:true)
        data.visibility(true,wall:1000)
        try data.append(XCTUnwrap(report(1).row))
        data.visibility(false,wall:3000)
        XCTAssertEqual(data.lastBackgroundReceipts,1)
        try data.append(XCTUnwrap(report(2,"sampleOutOfOrder").row))
        try data.append(XCTUnwrap(report(3).row))
        XCTAssertEqual(data.lastBackgroundReceipts,2)
        data.visibility(true,wall:4000)
        data.mark(.full,wall:5000,issue:nil)
        XCTAssertEqual(data.lastBackgroundReceipts,0)
        XCTAssertNil(data.hiddenSince)
        XCTAssertEqual(data.backgroundSpans.last,4000..<5000)
    }

    func testLinksVerifyTheOwningRequestAndExactReceiptSeparately() throws {
        let db = try InspectorRecordingArchive(url:nil)
        let id = UUID(), first = "s:request:1", other = "s:request:10", second = "s:request:2"
        let keys: Set<String> = [first,other,second]
        func record(_ id: String,_ ms: Int64,_ outcome: String,_ fields:[String:String]) -> InspectorHistoryRecord {
            .init(id:id,receivedAtMs:ms,outcome:outcome,fields:fields,arguments:[:],actual:[:])
        }
        let start = record("r",500,"open",["request":first])
        let resume = record("r",2000,"open",["request":second])
        let shared = record("same",1000,"fixAccepted",["requestIDs":other+"\n"+first])
        let neighbor = record("same2",1000,"sampleOutOfOrder",["requestIDs":other])
        try db.append(id,[Event(.open,500,0,start),Event(.enterBackground,600,100),Event(.report,1000,500,shared)])
        let open = try db.captureLinks(id)
        XCTAssertNil(open.parts.first?.end)
        XCTAssertEqual(open.parts.first?.count,1)
        try db.append(id,[Event(.report,1000,500,neighbor),Event(.returnForeground,1000,500),
                          Event(.pause,1100,600),Event(.open,2000,600,resume),Event(.failure,2000,600)])
        let result = try db.associations(keys,receipt:"same")
        XCTAssertEqual(result.count,2)
        XCTAssertNil(result[other])
        XCTAssertEqual(result[first]?.retained,true)
        XCTAssertEqual(result[second]?.retained,false)
        XCTAssertEqual(try db.associations(keys,receipt:"same2")[first]?.retained,false)
        XCTAssertEqual(try db.associations(keys,receipt:"sam")[first]?.retained,false)
        XCTAssertEqual(try db.associations(keys,receipt:nil)[first]?.retained,false)
        XCTAssertEqual(result[second]?.index,1)
        let links = try XCTUnwrap(result[first]?.capture)
        XCTAssertEqual(links.parts.map(\.count),[2,0])
        XCTAssertTrue(links.parts[1].interruption)
        XCTAssertNil(open.parts.first?.end)
        XCTAssertTrue(links.drawable)
        try db.delete(id,entries:links.item.entries,protecting:nil)
        XCTAssertTrue(try db.associations(keys,receipt:"same").isEmpty)
        XCTAssertThrowsError(try db.captureLinks(id))
    }

    func testClearingHistoryKeepsTheTaskSummaryAndTheIndependentRecording() throws {
        let archive = try InspectorRecordingArchive(url:nil)
        let history = try InspectorHistoryDatabase(url:nil)
        var task = InspectorBackgroundTask.Run()
        let id = UUID(), key = "s:request:7", background = "s:request:9"
        task.started = 500
        task.request = background
        task.visibility = .init(start:500)
        task.ended = 3000
        let request = InspectorHistoryRecord(id:key,receivedAtMs:500,outcome:"completed",
                                        fields:["recordKind":"request"],arguments:[:],actual:[:])
        try history.saveRequests([request],events:[],now:3000)
        let opening = InspectorHistoryRecord(id:"r",receivedAtMs:500,outcome:"open",
                                           fields:["request":key],arguments:[:],actual:[:])
        var events = [Event(.open,500,0,opening)]
        for i in 1...2 {
            let row = try XCTUnwrap(report(i).row)
            var fields = row.fields
            fields["requestIDs"] = key+"\n"+background
            fields["backgroundTaskID"] = task.id
            fields["sampledAtMs"] = String(row.receivedAtMs)
            let shared = InspectorHistoryRecord(id:row.id,receivedAtMs:row.receivedAtMs,outcome:row.outcome,
                                                fields:fields,arguments:row.arguments,actual:row.actual)
            try history.append(shared,now:3000)
            _ = task.receive(Double(row.receivedAtMs),outcome:row.outcome)
            events.append(Event(.report,row.receivedAtMs,row.receivedAtMs-500,shared))
        }
        try archive.append(id,events+[Event(.end,3000,2500)])
        let before = try history.backgroundSnapshot(task,captured:3000)
        XCTAssertEqual(before.entire.count,2)
        XCTAssertNotNil(try history.requestSummary(key,now:3000))
        try history.clear()
        let after = try history.backgroundSnapshot(task,captured:3001)
        XCTAssertFalse(after.complete)
        XCTAssertEqual(after.total,2)
        XCTAssertEqual(after.entire.count,0)
        XCTAssertThrowsError(try history.backgroundTrack(before,part:before.entire,now:3001)) {
            XCTAssertTrue($0 is InspectorHistoryDatabase.ReceiptsChanged)
        }
        XCTAssertNil(try history.requestSummary(key,now:3001))
        XCTAssertEqual(try archive.associations([key],receipt:"id2")[key]?.retained,true)
        let saved = try archive.read(id).review(archive)
        XCTAssertEqual(saved.retained,2)
        XCTAssertEqual(try archive.observation(XCTUnwrap(saved.recording),number:2,expected:"id2").id,"id2")
    }

    @MainActor func testClosingEmbeddedPresentationDiscardsPendingLinksAndPrivateRows() async throws {
        let owner = InspectorRecording(), id = UUID()
        defer { owner.clear() }
        let events = [Event(.open,500,0),report(1)]
        owner.access({ db in
            try db.append(id,events)
            return try db.captureLinks(id)
        }) { _ in XCTFail("A closed presentation must not receive a pending result") }
        owner.clear()
        let latest: InspectorRecording.Capture? = try await withCheckedThrowingContinuation { continuation in
            owner.access({ try $0.latest() }) { continuation.resume(with:$0) }
        }
        XCTAssertNil(latest)
    }

    func testIntervalFrameCannotSwitchClocksEvenWithEqualTimestamps() throws {
        let db = try InspectorRecordingArchive(url:nil), id = UUID()
        let opening = InspectorHistoryRecord(id:"r",receivedAtMs:500,outcome:"open",
            fields:["continueInBackground":"true"],arguments:[:],actual:[:])
        var events = [Event(.open,500,0,opening),report(1),Event(.enterBackground,1500,1000)]
        for i in 2...3 {
            let row = try XCTUnwrap(report(i).row)
            var fields = row.fields
            fields["sampledAtMs"] = String(row.receivedAtMs)
            let timed = InspectorHistoryRecord(id:row.id,receivedAtMs:row.receivedAtMs,outcome:row.outcome,
                                               fields:fields,arguments:row.arguments,actual:row.actual)
            events.append(Event(.report,row.receivedAtMs,row.receivedAtMs-500,timed))
        }
        try db.append(id,events+[Event(.end,3600,3100)])
        let capture = try db.read(id)
        let full = try capture.review(db)
        let local = try capture.review(db,period:capture.distribution(db).periods[1])
        XCTAssertTrue(full.receiptTimeline)
        XCTAssertFalse(local.receiptTimeline)
        let frame = try XCTUnwrap(InspectorReviewMark.replay(local,at:0,frame:500))
        XCTAssertNotNil(frame.resolve(in:local))
        XCTAssertNil(frame.inRecording(from:local,to:full))
        XCTAssertEqual(InspectorReviewMark.replay(local,at:0,frame:nil)?.inRecording(from:local,to:full)?.point,1)
    }

    func testIntervalMarksStayWithinTheirSealedRecording() throws {
        let db = try InspectorRecordingArchive(url:nil), id = UUID()
        let opening = InspectorHistoryRecord(id:"r",receivedAtMs:500,outcome:"open",
            fields:["continueInBackground":"true"],arguments:[:],actual:[:])
        try db.append(id,[Event(.open,500,0,opening),report(1),report(2),Event(.enterBackground,2500,2000),
            report(3),report(4,"sampleOutOfOrder"),report(5),Event(.returnForeground,6000,5500),
            report(6),Event(.enterBackground,6500,6000),Event(.returnForeground,10500,10000),
            report(11),Event(.end,11500,11000)])
        let target = InspectorReviewMark.Target(id:id,recording:true)
        let capture = try db.read(id)
        let data = try capture.distribution(db)
        let full = try capture.review(db)
        let front = try capture.review(db,period:data.periods[0])
        let local = try capture.review(db,period:data.periods[1])
        var focus = InspectorTrackProfile.Focus(track:local)
        focus.compare(.all,at:1)
        let pair = try XCTUnwrap(InspectorReviewMark.analysis(focus))
        XCTAssertEqual(pair.span,1...3)
        XCTAssertNil(pair.resolve(in:full))
        XCTAssertNil(pair.resolve(in:front))
        XCTAssertEqual(pair.inRecording(from:local,to:full)?.point,3)
        let frame = try XCTUnwrap(InspectorReviewMark.replay(local,at:0,frame:500))
        XCTAssertEqual(frame.inRecording(from:local,to:full)?.frame,2500)
        let gap = try XCTUnwrap(InspectorReviewMark.interval(data,index:3))
        XCTAssertEqual(gap.period?.range.count,0)
        XCTAssertNil(gap.resolve(in:full))
        let marks = [pair,frame,gap,try XCTUnwrap(InspectorReviewMark.interval(data,index:1)),
            try XCTUnwrap(InspectorReviewMark.replay(full,at:0,frame:nil)),
            try XCTUnwrap(InspectorReviewMark.replay(front,at:0,frame:nil)),
            try XCTUnwrap(InspectorReviewMark.replay(local,at:0,frame:nil)),
            try XCTUnwrap(InspectorReviewMark.replay(full,at:2,frame:nil))]
        for mark in marks { try db.editMark(target,mark,replacing:nil,name:"",protecting:nil) }
        let items = try db.marks(target)
        XCTAssertEqual(items.count,marks.count)
        XCTAssertEqual(items[2].directoryPosition.0,2)
        XCTAssertEqual(items[2].reading,.period)
        XCTAssertTrue(gap.matches(try XCTUnwrap(items.last)))
        let directory = try InspectorMarkedPeriods(db,db.read(id),marks:items)
        for item in items {
            XCTAssertTrue(marks.contains(where:item.matches))
            if item.period == nil { XCTAssertNotNil(item.resolve(in:full)) }
            else if item.reading == .period { XCTAssertNotNil(directory.index(item)) }
            else { XCTAssertNotNil(item.resolve(in:try XCTUnwrap(directory.track(item)))) }
        }
        let wrong = InspectorReviewMark(id:UUID(),reading:pair.reading,first:1,last:3,
            startID:"id3",endID:"other",frame:nil,name:"",period:pair.period)
        XCTAssertNil(wrong.inRecording(from:local,to:full))
        XCTAssertFalse(try db.pinned(id,recording:true))
        try db.editMark(target,gap,replacing:gap,name:nil,protecting:nil)
        XCTAssertEqual(try db.marks(target).count,items.count-1)
        try db.delete(id,entries:13,protecting:nil)
        XCTAssertTrue(try db.marks(target).isEmpty)
    }

    func testSummaryIntervalsKeepReceiptOrderAndArchiveAddresses() throws {
        let db = try InspectorRecordingArchive(url:nil)
        let id = UUID()
        let opening = InspectorHistoryRecord(id:"r",receivedAtMs:500,outcome:"open",
            fields:["continueInBackground":"true"],arguments:[:],actual:[:])
        try db.append(id,[Event(.open,500,0,opening),report(1),Event(.enterBackground,2000,1500),
            report(2),Event(.returnForeground,4000,3500),report(3),report(4),Event(.pause,4500,4000),
            Event(.open,93500,4000,opening),report(94),Event(.end,94500,5000)])
        let capture = try db.read(id)
        let data = try capture.distribution(db)
        XCTAssertTrue(data.ordered)
        XCTAssertEqual(data.backgroundDuration,2000)
        XCTAssertEqual(data.backgroundIndex(at:2000),1)
        XCTAssertNil(data.backgroundIndex(at:4000))
        XCTAssertEqual(data.background,2)
        XCTAssertEqual(data.entire.longest,1000)
        XCTAssertEqual(data.periods.map(\.count),[1,2,1,0,1])
        let selected = try capture.review(db,period:data.periods[1])
        XCTAssertEqual(selected.playback?.durationMs,1000)
        XCTAssertEqual(selected.measured,2)
        XCTAssertEqual(selected.stops.first?.vertex,1)
        let source = try XCTUnwrap(selected.recording)
        XCTAssertEqual(try db.observation(source,number:1,expected:"id2").arguments["preference"],"high")
        XCTAssertEqual(try db.observation(source,number:2,expected:"id3").id,"id3")
        XCTAssertNil(try capture.review(db,period:data.periods[2]).playback)
        XCTAssertTrue(data.periods[3].phase.idle)
        XCTAssertNil(data.periods[3].firstWait)
        XCTAssertEqual(try capture.review(db).retained,5)
    }

    func testIncompleteVisibilityAndReversedReceiptsCannotInventWaits() throws {
        let db = try InspectorRecordingArchive(url:nil)
        let id = UUID()
        let opening = InspectorHistoryRecord(id:"r",receivedAtMs:500,outcome:"open",
            fields:["continueInBackground":"true"],arguments:[:],actual:[:])
        let open = Event(.open,500,0,opening)
        try db.append(id,[open,report(1),Event(.enterBackground,1500,1000),report(2,"providerFailed")])
        let saved = try db.read(id)
        let data = try saved.distribution(db)
        XCTAssertTrue(data.interrupted)
        XCTAssertNil(data.backgroundDuration)
        XCTAssertNil(data.entire.lastWait)
        XCTAssertEqual(data.periods[1].failed,1)
        XCTAssertNil(data.periods[1].lastWait)
        let failed = try saved.review(db,period:data.periods[1])
        XCTAssertNil(failed.playback)
        let index = try XCTUnwrap(failed.recording)
        XCTAssertEqual(try db.observation(index,number:1,expected:"id2").outcome,"providerFailed")

        let other = UUID()
        try db.append(other,[open,report(2),report(1),Event(.end,3000,2500)])
        let reversed = try db.read(other).distribution(db)
        XCTAssertFalse(reversed.ordered)
        XCTAssertNil(InspectorReviewMark.interval(reversed,index:0))
        XCTAssertTrue(reversed.periods.isEmpty)
        XCTAssertNil(reversed.entire.longest)
        XCTAssertEqual(reversed.entire.accepted,2)
    }

    func testBackgroundVisibilityPreservesReportIndicesAndContinuousMovement() throws {
        let db = try InspectorRecordingArchive(url:nil)
        let id = UUID()
        let opening = InspectorHistoryRecord(id:"r",receivedAtMs:500,outcome:"open",
            fields:["continueInBackground":"true"],arguments:[:],actual:[:])
        try db.append(id,[Event(.open,500,0,opening),report(1),Event(.enterBackground,1500,1000),
            report(2),Event(.returnForeground,2500,2000),report(3),Event(.enterBackground,3100,2600),
            Event(.returnForeground,3800,3300),Event(.pause,4000,3500),Event(.open,5500,3500,opening),
            report(6),Event(.end,6200,4200)])
        let data = try db.read(id)
        XCTAssertTrue(data.backgroundAllowed)
        XCTAssertEqual(data.pauseCount,1)
        XCTAssertEqual(data.backgroundSpans,[1500..<2500,3100..<3800])
        XCTAssertEqual(data.accumulated,4.2,accuracy:0.001)
        let track = try data.review(db)
        // The single fix after the pause is retained, but cannot play as a segment.
        XCTAssertEqual(track.retained,4)
        XCTAssertEqual(track.measured,3)
        XCTAssertEqual(track.sections,1)
        XCTAssertNil(track.recording?.boundary(previous:1,current:3))
        XCTAssertEqual(track.recording?.boundary(previous:3,current:4)?.reason,.pause)
        XCTAssertEqual(track.recording?.address(3).ordinal,6)
        XCTAssertEqual(track.playback?.durationMs,2000)
        let legacy = UUID()
        try db.append(legacy,[Event(.open,500,0),Event(.background,1000,500),Event(.end,1600,500)])
        let old = try db.read(legacy)
        let partial = try old.distribution(db)
        XCTAssertNil(partial.backgroundDuration)
        XCTAssertEqual(partial.periods.map(\.phase),[.unknown,.automaticPause])
        XCTAssertNil(InspectorReviewMark.interval(partial,index:0))
        XCTAssertNil(InspectorReviewMark.interval(partial,index:1))
        XCTAssertFalse(old.backgroundAllowed)
        XCTAssertTrue(old.backgroundSpans.isEmpty)
        XCTAssertEqual(old.pauseCount,1)
    }

    func testRetryKeepsFailuresSeparateFromObservationsAndManualPauses() throws {
        let db = try InspectorRecordingArchive(url:nil)
        let id = UUID()
        let error = InspectorHistoryRecord(id:"r",receivedAtMs:2500,outcome:"unavailable",
            fields:["nativeCode":"506"],arguments:[:],actual:[:])
        try db.append(id,[Event(.open,500,0),report(1),report(2),Event(.failure,2500,2000,error),
            Event(.open,4500,2000),report(5),report(6),Event(.end,6500,4000)])
        let saved = try db.read(id)
        let timeline = try saved.distribution(db)
        XCTAssertEqual(timeline.periods[1].phase,.interruption)
        XCTAssertEqual(timeline.periods[1].count,0)
        XCTAssertEqual(timeline.entire.longest,1000)
        XCTAssertEqual(saved.interruptions.count,1)
        XCTAssertEqual(saved.interruptions.first?.row?.fields["nativeCode"],"506")
        XCTAssertEqual(saved.pauseCount,0)
        XCTAssertEqual(saved.errors,0)
        let track = try saved.review(db)
        XCTAssertEqual(track.retained,4)
        XCTAssertEqual(track.sections,2)
        XCTAssertEqual(track.recording?.boundary(previous:2,current:3)?.reason,.failure)
        XCTAssertEqual(track.recording?.boundary(previous:2,current:3)?.elapsed,2000)
        XCTAssertEqual(track.playback?.durationMs,2000)
        let other = UUID()
        try db.append(other,[Event(.open,500,0),Event(.failure,2500,2000,error),Event(.end,3500,2000)])
        let empty = try db.read(other)
        XCTAssertTrue(empty.reports.isEmpty)
        XCTAssertEqual(empty.interruptions.first?.row?.outcome,"unavailable")
    }

    func testCapacityNoticeReflectsTheCommittedBatchAndRemoval() throws {
        let db = try InspectorRecordingArchive(url:nil,bytes:512*1024)
        let id = UUID()
        var near = try db.append(id,[Event(.open,500,0)])
        var count = 1
        while !near && count < 5000 {
            near = try db.append(id,[report(count)])
            XCTAssertEqual(near,try db.nearLimit())
            count += 1
        }
        XCTAssertTrue(near)
        XCTAssertFalse(try db.delete(id,entries:count,protecting:nil))
    }

    func testReviewKeepsEvidenceAndHardRestartsOutsideHistory() throws {
        let db = try InspectorRecordingArchive(url: nil)
        let id = UUID()
        try db.append(id, [
            Event(.open,500,0), report(1), report(2,"sampleOutOfOrder"), report(3),
            Event(.background,3500,3000), Event(.open,6500,3000), report(7), report(8,"fixAccepted","low"),
            Event(.pause,8500,5000), Event(.open,9500,5000), report(10,"fixAccepted","low"), Event(.end,10500,6000)
        ])
        let saved = try db.read(id)
        let track = try saved.review(db)
        let index = try XCTUnwrap(track.recording)
        XCTAssertEqual(track.sections,2)
        XCTAssertEqual(track.retained,6)
        XCTAssertEqual(track.measured,4)
        XCTAssertEqual(track.playback?.durationMs,3000)
        XCTAssertEqual(track.distanceMeters,0)
        XCTAssertFalse(track.hasGaps)
        XCTAssertNil(track.reports.stop(2))
        XCTAssertNil(track.reports.stop(6))
        XCTAssertEqual(track.stops[1].progressMs,track.stops[2].progressMs)
        XCTAssertEqual(index.boundary(previous:3,current:4)?.reason,.background)
        XCTAssertEqual(index.boundary(previous:3,current:4)?.elapsed,3000)
        XCTAssertNil(index.boundary(previous:4,current:5))
        XCTAssertEqual(try db.observation(index,number:4,expected:"id7").arguments["preference"],"high")
        XCTAssertEqual(try db.observation(index,number:6,expected:"id10").arguments["preference"],"low")
        XCTAssertThrowsError(try db.observation(index,number:2,expected:"id3"))
    }

    // Fifteen fixes on an arc, one isolated excursion and two unused reports.
    static func appendCurve(_ db: InspectorRecordingArchive,_ id: UUID) throws {
        let open = InspectorHistoryRecord(id:"r",receivedAtMs:500,outcome:"open",fields:["continueInBackground":"true"],
                                          arguments:[:],actual:[:])
        var events = [Event(.open,500,0,open), Event(.enterBackground,750,250)]
        for i in 1...17 {
            let ms = Int64(i)*1000
            let lat = 31.23+0.000235*sin(Double.pi*Double(i-1)/16)+(i == 8 ? 0.002 : 0.0)
            let fields = ["session":"walk","attempt":"1","sequence":String(i),"sampledAtMs":String(ms),
                          "accuracyMeters":"12","coordinateSystem":"wgs84","latitude":String(lat),
                          "longitude":String(121.47+Double(i)*0.000076)]
            let row = InspectorHistoryRecord(id:"report\(i)",receivedAtMs:ms,
                outcome:i == 7 || i == 9 ? "sampleOutOfOrder" : "fixAccepted",fields:fields,arguments:[:],actual:[:])
            events.append(Event(.report,ms,ms-500,row))
        }
        events += [Event(.returnForeground,17250,16750),Event(.end,17500,17000)]
        try db.append(id,events)
    }

    func testShortcutRestoresOneReadingWithoutReorderingOrApplyingATrial() throws {
        let id = UUID(), target = InspectorReviewMark.Target(id:id,recording:true)
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(id.uuidString)
        try FileManager.default.createDirectory(at:folder,withIntermediateDirectories:true)
        defer { try? FileManager.default.removeItem(at:folder) }
        let file = folder.appendingPathComponent("shortcut.sqlite")
        do {
            let db = try InspectorRecordingArchive(url:file)
            try Self.appendCurve(db,id)
            let capture = try db.read(id), track = try capture.review(db)
            let trial = try XCTUnwrap(InspectorTrial.mark(try InspectorTrackProcessing(track,rules:.init(speed:"30")),nil,6))
            try db.editMark(target,trial,replacing:nil,name:"jump",protecting:nil)
            let old = try db.selection(target), choice = InspectorPinFocus.make(trial,trial.resolve(in:track))
            XCTAssertThrowsError(try db.choose(target,previous:old,next:choice,protecting:id))
            try db.choose(target,previous:old,next:choice,protecting:nil)
            XCTAssertThrowsError(try db.choose(target,previous:old,next:nil,protecting:nil))
            let pin = try XCTUnwrap(db.pins(page:0,excluding:nil).items.first)
            XCTAssertNil(try XCTUnwrap(InspectorPinDestination(db,item:pin)).start?.calculation)
            let local = try capture.review(db,period:capture.distribution(db).periods[1])
            let replay = try XCTUnwrap(InspectorReviewMark.replay(local,at:1,frame:nil))
            try db.editMark(target,replay,replacing:nil,name:"local",protecting:nil)
            try db.choose(target,previous:db.selection(target),next:.make(replay,replay.resolve(in:local)),protecting:nil)
            XCTAssertThrowsError(try db.changePin(pin,.unpin,protecting:nil))
            let current = try XCTUnwrap(db.pins(page:0,excluding:nil).items.first)
            try db.changePin(current,.promote,protecting:nil)
            XCTAssertEqual(try db.selection(target).focus?.mark.id,replay.id)
        }
        let db = try InspectorRecordingArchive(url:file)
        let pin = try XCTUnwrap(db.pins(page:0,excluding:nil).items.first)
        let dest = try XCTUnwrap(InspectorPinDestination(db,item:pin))
        XCTAssertEqual(dest.intervals?.index(dest.mark),1)
        XCTAssertEqual(dest.start?.point,1)
        try db.changePin(pin,.unpin,protecting:nil)
        XCTAssertNil(try InspectorPinDestination(db,item:pin))
        try db.changePin(pin,.restore,protecting:nil)
        try db.editMark(target,dest.mark,replacing:dest.mark,name:"new",protecting:nil)
        let renamed = try XCTUnwrap(db.selection(target).focus?.mark)
        XCTAssertEqual(renamed.name,"new")
        try db.changePin(pin,.unpin,protecting:nil)
        try db.editMark(target,renamed,replacing:renamed,name:nil,protecting:nil)
        try db.changePin(pin,.restore,protecting:nil)
        XCTAssertNil(try db.selection(target).focus)
        let remaining = try XCTUnwrap(db.marks(target).first)
        let track = try db.read(id).review(db)
        try db.choose(target,previous:db.selection(target),next:.make(remaining,remaining.resolve(in:track)),protecting:nil)
        try db.editMark(target,remaining,replacing:remaining,name:nil,protecting:nil)
        XCTAssertTrue(try db.pinned(id,recording:true))
        XCTAssertNil(try db.selection(target).focus)
    }

    func testFailedShortcutWritesPreserveThePinAndMissingMarksKeepTheArchiveAccessible() throws {
        let id = UUID(), target = InspectorReviewMark.Target(id:id,recording:true)
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(id.uuidString)
        try FileManager.default.createDirectory(at:folder,withIntermediateDirectories:true)
        defer { try? FileManager.default.removeItem(at:folder) }
        let file = folder.appendingPathComponent("links.sqlite")
        func run(_ sql: String) throws {
            var connection: OpaquePointer?
            XCTAssertEqual(sqlite3_open(file.path,&connection),SQLITE_OK)
            let db = try XCTUnwrap(connection)
            defer { XCTAssertEqual(sqlite3_close(db),SQLITE_OK) }
            XCTAssertEqual(sqlite3_exec(db,sql,nil,nil,nil),SQLITE_OK)
        }
        let first, other: InspectorPinFocus
        do {
            let db = try InspectorRecordingArchive(url:file)
            try Self.appendCurve(db,id)
            let track = try db.read(id).review(db)
            let a = try XCTUnwrap(InspectorReviewMark.replay(track,at:1,frame:nil))
            let b = try XCTUnwrap(InspectorReviewMark.replay(track,at:2,frame:nil))
            try db.editMark(target,a,replacing:nil,name:"first",protecting:nil)
            try db.editMark(target,b,replacing:nil,name:"other",protecting:nil)
            first = .make(a,a.resolve(in:track))
            other = .make(b,b.resolve(in:track))
            try db.choose(target,previous:db.selection(target),next:first,protecting:nil)
        }
        try run("CREATE TRIGGER reject_link BEFORE INSERT ON pin_focus BEGIN SELECT RAISE(ABORT,'busy'); END")
        do {
            let db = try InspectorRecordingArchive(url:file)
            let old = try db.selection(target)
            XCTAssertThrowsError(try db.choose(target,previous:old,next:other,protecting:nil))
            XCTAssertEqual(try db.selection(target).focus?.mark.id,first.mark.id)
            try db.setPin(id,recording:true,pinned:false,protecting:nil)
            let plain = try db.selection(target)
            XCTAssertThrowsError(try db.choose(target,previous:plain,next:first,protecting:nil))
            XCTAssertFalse(try db.selection(target).pinned)
        }
        try run("DROP TRIGGER reject_link")
        let previous: InspectorRecordingArchive.Item
        do {
            let db = try InspectorRecordingArchive(url:file)
            try db.choose(target,previous:db.selection(target),next:first,protecting:nil)
            previous = try XCTUnwrap(db.pins(page:0,excluding:nil).items.first)
        }
        try run("DELETE FROM review_marks WHERE id='\(first.mark.id.uuidString)'")
        let db = try InspectorRecordingArchive(url:file)
        XCTAssertNil(try InspectorPinDestination(db,item:previous))
        let pin = try XCTUnwrap(db.pins(page:0,excluding:nil).items.first)
        XCTAssertNil(pin.shortcut)
        XCTAssertEqual(try db.marks(target).first?.id,other.mark.id)
        try db.choose(target,previous:db.selection(target),next:other,protecting:nil)
        XCTAssertEqual(try db.selection(target).focus?.mark.id,other.mark.id)
    }

    func testTrialFocusAndRecipeSurviveReopeningWithoutChangingTheArchive() async throws {
        let id = UUID(), target = InspectorReviewMark.Target(id:id,recording:true)
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(id.uuidString)
        try FileManager.default.createDirectory(at:folder,withIntermediateDirectories:true)
        defer { try? FileManager.default.removeItem(at:folder) }
        let file = folder.appendingPathComponent("curve.sqlite")
        do {
            let db = try InspectorRecordingArchive(url:file)
            try Self.appendCurve(db,id)
            let capture = try db.read(id), track = try capture.review(db)
            let play = try XCTUnwrap(InspectorReviewMark.replay(track,at:6,frame:nil))
            try db.editMark(target,play,replacing:nil,name:"original",protecting:nil)
            XCTAssertNil(InspectorTrial.mark(try InspectorTrackProcessing(track),nil,6))
            let data = try InspectorTrackProcessing(track,rules:.init(speed:"30"))
            let jump = try XCTUnwrap(InspectorTrial.mark(data,nil,6))
            let join = try XCTUnwrap(InspectorTrial.mark(data,nil,7))
            XCTAssertEqual(jump.span,6...10)
            XCTAssertEqual(jump.span,join.span)
            XCTAssertEqual(jump.trial?.decision,.spike)
            XCTAssertEqual(join.trial?.decision,.join)
            XCTAssertFalse(jump.matches(join))
            let same = try InspectorTrackProcessing(track,rules:.init(speed:"30.00"))
            XCTAssertTrue(jump.matches(try XCTUnwrap(InspectorTrial.mark(same,nil,6))))
            try db.editMark(target,jump,replacing:nil,name:"excluded",protecting:nil)
            try db.editMark(target,join,replacing:nil,name:"link",protecting:nil)
            let source = InspectorLineSource(data,processed:true)
            let edge = try await InspectorTrackLine.Engine(source,coordinates:track.stops.map(\.coordinate)).render(36)
            let sketch = try XCTUnwrap(InspectorTrial.mark(data,edge,7))
            XCTAssertEqual(sketch.trial?.baseline,14)
            XCTAssertEqual(sketch.trial?.result,2)
            XCTAssertEqual(sketch.trial?.skipped,12)
            XCTAssertEqual(sketch.span,1...17)
            XCTAssertFalse(try XCTUnwrap(sketch.trial).samples.contains(8))
            try db.editMark(target,sketch,replacing:nil,name:"arc",protecting:nil)
            let local = try capture.review(db,period:capture.distribution(db).periods[1])
            let part = try XCTUnwrap(InspectorTrial.mark(try InspectorTrackProcessing(local,rules:data.rules),nil,6))
            XCTAssertNil(part.resolve(in:track))
            XCTAssertNil(part.inRecording(from:local,to:track))
            try db.editMark(target,part,replacing:nil,name:"local",protecting:nil)
        }
        let db = try InspectorRecordingArchive(url:file)
        let marks = try db.marks(target)
        XCTAssertEqual(marks.count,5)
        let capture = try db.read(id), full = try capture.review(db)
        let directory = try InspectorMarkedPeriods(db,capture,marks:marks)
        for mark in marks {
            let track = directory.track(mark) ?? full
            let position = try XCTUnwrap(mark.resolve(in:track))
            guard let trial = mark.trial else { continue }
            XCTAssertEqual(trial.identity,"report\(trial.report)")
            XCTAssertEqual(trial.report,track.stops[position.point].report)
            let current = try await trial.calculate(track).current
            XCTAssertTrue(mark.matches(current))
            XCTAssertEqual(trial,current.trial)
            try db.editMark(target,mark,replacing:mark,name:nil,protecting:nil)
        }
        XCTAssertEqual(try db.marks(target).count,1)
        XCTAssertFalse(try db.pinned(id,recording:true))
    }

    func testMarksOnCoincidentStopsPreserveBothSidesOfAPause() throws {
        let db = try InspectorRecordingArchive(url:nil)
        let id = UUID(), target = InspectorReviewMark.Target(id:id,recording:true)
        try db.append(id,[Event(.open,500,0),report(1),report(2),Event(.pause,2500,2000),
                          Event(.open,3500,2000),report(4),report(5),Event(.end,5500,4000)])
        let track = try db.read(id).review(db)
        XCTAssertTrue(track.singlePlace)
        XCTAssertEqual(track.stops[1].progressMs,track.stops[2].progressMs)
        XCTAssertNil(InspectorReviewMark.replay(track,at:1,frame:1500))
        let frame = try XCTUnwrap(InspectorReviewMark.replay(track,at:0,frame:500))
        XCTAssertEqual(frame.resolve(in:track)?.frame,500)
        for i in [1,2] {
            let point = try XCTUnwrap(InspectorReviewMark.replay(track,at:i,frame:nil))
            XCTAssertThrowsError(try db.editMark(target,point,replacing:nil,name:"",protecting:id))
            try db.editMark(target,point,replacing:nil,name:"",protecting:nil)
        }
        XCTAssertEqual(try db.marks(target).compactMap { $0.resolve(in:track)?.point },[1,2])
        XCTAssertFalse(try db.pinned(id,recording:true))
        let wrong = InspectorReviewMark(id:UUID(),reading:.spacing,first:2,last:3,startID:"id2",endID:"id4",frame:nil,name:"")
        XCTAssertNil(wrong.resolve(in:track))
        _ = try db.delete(id,entries:8,protecting:nil)
        XCTAssertTrue(try db.marks(target).isEmpty)
    }

    func testCommittedPrefixReopensWithPauseAndSettings() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let url = dir.appendingPathComponent("archive.sqlite")
        addTeardownBlock { try FileManager.default.removeItem(at: dir) }
        let a = UUID()
        let b = UUID()
        do {
            let db = try InspectorRecordingArchive(url: url)
            XCTAssertNil(try db.latest())
            try db.append(a, [Event(.open, 500, 0), report(1)])
            try db.append(a, [report(2, "sampleOutOfOrder"), report(3), Event(.background, 3500, 3000)])
        }
        let db = try InspectorRecordingArchive(url: url)
        let prefix = try XCTUnwrap(db.latest())
        XCTAssertEqual(prefix.lastEvent, .background)
        XCTAssertEqual(prefix.accumulated, 3)
        XCTAssertEqual(prefix.frozen, 3500)
        XCTAssertEqual(prefix.discarded, 1)
        XCTAssertEqual(prefix.path.last?.distance, 0)
        var settings = [String]()
        try db.visit(a) { event in
            if event.kind == .report {
                settings.append(try XCTUnwrap(event.row?.arguments["preference"]))
                XCTAssertEqual(event.row?.actual["value"], "0")
            }
        }
        XCTAssertEqual(settings, ["high", "high", "high"])
        try db.append(
            a,
            [
                Event(.open, 101000, 3000), report(102, "fixAccepted", "low"),
                Event(.pause, 103000, 5000), Event(.end, 104000, 5000),
            ])
        try db.rename(a, "河岸")
        try db.append(b, [Event(.open, 500, 0), Event(.end, 520, 20)])
        try db.rename(b, "河岸")
        XCTAssertEqual(try db.latest()?.id, b)
        XCTAssertNil(try db.latest()?.path.last?.distance)
        let saved = try db.read(a)
        XCTAssertEqual(saved.name, "河岸")
        XCTAssertEqual(saved.path.last?.link, .separate)
        XCTAssertEqual(saved.pauseCount, 2)
        XCTAssertEqual(saved.pauses, [3500...101000, 103000...104000])
        XCTAssertEqual(saved.accumulated, 5)
        XCTAssertThrowsError(try db.append(a, [report(4)]))
    }

    func testHistoryExpiryDoesNotChangeActiveEvidence() throws {
        let db = try InspectorRecordingArchive(url: nil)
        let history = try InspectorHistoryDatabase(url: nil)
        let a = UUID()
        let first = report(1)
        let second = report(2, "sampleOutOfOrder", "low")
        try db.append(a, [Event(.open, 500, 0), first, second, Event(.end, 2500, 2000)])
        try history.append(try XCTUnwrap(first.row), now: 1000)
        try history.append(try XCTUnwrap(second.row), now: 2000)
        XCTAssertEqual(try history.read(category: nil, limit: 10, now: 2000).total, 2)
        XCTAssertEqual(try history.read(category: nil, limit: 10, now: 800_000_000).total, 0)
        var settings = [String]()
        try db.visit(a) { event in
            if event.kind == .report { settings.append(try XCTUnwrap(event.row?.arguments["preference"])) }
        }
        XCTAssertEqual(settings, ["high", "low"])
        XCTAssertEqual(try db.latest()?.discarded, 1)
        XCTAssertEqual(try db.latest()?.reports.count, 2)
        let review = try db.read(a).review(db)
        XCTAssertNil(review.playback)
        XCTAssertEqual(review.retained,2)
        let source = try XCTUnwrap(review.recording)
        XCTAssertEqual(try db.observation(source,number:2,expected:"id2").arguments["preference"],"low")
    }

    func testCapacityFailurePreservesLastTransaction() throws {
        let db = try InspectorRecordingArchive(url: nil, bytes: 128 * 1024)
        let id = UUID()
        try db.append(id, [Event(.open, 500, 0)])
        XCTAssertThrowsError(try db.append(id, (1...1000).map { report($0) }))
        XCTAssertEqual(try db.latest()?.lastEvent, .open)
        try db.append(id, [report(1)])
        XCTAssertEqual(try db.latest()?.reports.count, 1)
    }

    @MainActor func testFullRecordingKeepsAllEvidence() throws {
        let db = try InspectorRecordingArchive(url: nil)
        let rows = [Event(.open, 500, 0)] + (1...InspectorRecording.limit).map { report($0) }
        try db.append(UUID(), rows + [Event(.full, 10_000_000, 9_999_500)])
        let data = try XCTUnwrap(db.latest())
        XCTAssertEqual(data.lastEvent, .full)
        let timeline = try data.distribution(db)
        XCTAssertEqual(timeline.entire.count,10000)
        XCTAssertEqual(timeline.periods.count,1)
        XCTAssertEqual(timeline.entire.longest,1000)
        XCTAssertEqual(data.path.count, 10000)
        XCTAssertEqual(data.sections, 1)
        let preview = try db.index(data)
        XCTAssertEqual(preview.points,1)
        XCTAssertEqual(preview.distance,0)
        for i in 0..<InspectorRecordingPreview.bins { XCTAssertEqual(preview.data[2*i],63) }
        try db.rename(data.id,"Still")
        let item = try XCTUnwrap(db.page(excluding:nil,search:"Still",from:0,until:1000,page:0).items.first)
        XCTAssertEqual(try db.preview(item).data,preview.data)
        let owner = InspectorRecording()
        let summary = owner.snapshot(item,data:data)
        XCTAssertEqual(summary.state,.full)
        XCTAssertFalse(summary.hasTask)
        XCTAssertFalse(owner.hasTask)
        let review = try db.read(item.id).review(db)
        XCTAssertEqual(review.retained,10000)
        XCTAssertEqual(review.measured,10000)
        XCTAssertEqual(review.playback?.durationMs,9_999_000)
        let source = try XCTUnwrap(review.recording)
        XCTAssertEqual(try db.observation(source,number:10000,expected:"id10000").arguments["preference"],"high")
        XCTAssertGreaterThan(try db.usedBytes(), 0)
        XCTAssertFalse(try db.nearLimit())
    }

    func testLibraryChecksIdentityAndPrefix() throws {
        let db = try InspectorRecordingArchive(url:nil)
        var ids = [UUID]()
        for _ in 0...InspectorRecordingArchive.pageSize {
            let id = UUID()
            ids.append(id)
            try db.append(id,[Event(.open,500,0),report(1),Event(.end,1500,1000)])
            try db.rename(id,"Walk 100%")
        }
        let live = UUID()
        try db.append(live,[Event(.open,501,0)])
        let page = try db.page(excluding:live,search:"walk 100%",from:500,until:501,page:0)
        XCTAssertEqual(page.pages,2)
        let item = try XCTUnwrap(page.items.first)
        XCTAssertEqual(item.id,ids.last)
        XCTAssertEqual(try db.page(excluding:live,search:"%",from:500,until:501,page:1).items.count,1)
        XCTAssertTrue(try db.page(excluding:live,search:"_",from:500,until:501,page:0).items.isEmpty)
        XCTAssertTrue(try db.page(excluding:live,search:"",from:0,until:500,page:0).items.isEmpty)
        XCTAssertNil(try db.preview(item).distance)
        XCTAssertEqual(try db.preview(item).points,1)
        XCTAssertThrowsError(try db.delete(live,entries:1,protecting:live))
        XCTAssertThrowsError(try db.delete(item.id,entries:item.entries-1,protecting:live))
        let snapshot = try db.read(item.id)
        let source = try XCTUnwrap(snapshot.review(db).recording)
        try db.delete(item.id,entries:item.entries,protecting:live)
        XCTAssertThrowsError(try snapshot.review(db))
        XCTAssertThrowsError(try db.observation(source,number:1,expected:"id1"))
        XCTAssertThrowsError(try db.read(item.id))
        XCTAssertEqual(try db.page(excluding:live,search:"",from:0,until:1000,page:8).pages,1)
        XCTAssertEqual(try db.latest()?.id,live)
        XCTAssertEqual(try db.read(ids[0]).reports.count,1)
    }

    func testPreviewPreservesBreaksPausesAndReportLanes() throws {
        let db = try InspectorRecordingArchive(url:nil)
        let id = UUID(), row = try XCTUnwrap(report(6).row)
        var fields = row.fields
        fields["longitude"] = "120.00001"
        let moved = InspectorHistoryRecord(id:row.id,receivedAtMs:6000,outcome:row.outcome,fields:fields,
                                           arguments:row.arguments,actual:row.actual)
        try db.append(id,[Event(.open,500,0),report(1),report(2,"sampleOutOfOrder"),report(3),
                          Event(.pause,3200,2700),Event(.open,5200,2700),Event(.report,6000,3500,moved),
                          Event(.end,6900,4400)])
        let item = try XCTUnwrap(db.page(excluding:nil,search:"",from:0,until:1000,page:0).items.first)
        let p = try db.preview(item)
        XCTAssertEqual(p.points,2)
        XCTAssertTrue(p.starts(1))
        XCTAssertLessThan(p.x(1)-p.x(0),12)
        XCTAssertEqual(p.distance,0)
        XCTAssertEqual(p.data[5*2],1)
        XCTAssertEqual(p.data[15*2+1],1)
        XCTAssertTrue(p.data[35*2] & InspectorRecordingPreview.pause != 0)
        XCTAssertEqual(try db.preview(item).data,p.data)
    }

    func testEmptyPrefixAndShortDatelineCrossingStayDistinct() throws {
        let db = try InspectorRecordingArchive(url:nil)
        let id = UUID()
        try db.append(id,[Event(.open,500,0)])
        let interrupted = try XCTUnwrap(db.page(excluding:nil,search:"",from:0,until:1000,page:0).items.first)
        XCTAssertEqual(try db.preview(interrupted).points,0)
        XCTAssertNil(try db.preview(interrupted).distance)
        var rows = [Event]()
        for (i,x) in ["179.99999","-179.99999","-179.99998"].enumerated() {
            let r = report(i+1), row = try XCTUnwrap(r.row)
            var fields = row.fields
            fields["longitude"] = x
            rows.append(Event(.report,r.wall,r.active,InspectorHistoryRecord(id:row.id,receivedAtMs:r.wall,
                outcome:row.outcome,fields:fields,arguments:row.arguments,actual:row.actual)))
        }
        try db.append(id,rows+[Event(.end,3500,3000)])
        let ended = try XCTUnwrap(db.page(excluding:nil,search:"",from:0,until:1000,page:0).items.first)
        let p = try db.preview(ended)
        XCTAssertEqual(p.points,3)
        XCTAssertTrue(p.x(0)<p.x(1) && p.x(1)<p.x(2))
        XCTAssertLessThan(p.x(2)-p.x(0),24)
        XCTAssertThrowsError(try db.delete(id,entries:interrupted.entries,protecting:nil))
        XCTAssertEqual(try db.read(id).reports.count,3)
    }

    @MainActor func testRemovingTheLatestSummaryRevealsThePreviousRecording() async throws {
        let owner = InspectorRecording()
        defer { owner.clear() }
        let a = UUID(), b = UUID()
        let rows = [Event(.open,500,0),report(1),Event(.end,1500,1000)]
        func access<T>(_ work: @escaping (InspectorRecordingArchive) throws -> T) async throws -> T {
            try await withCheckedThrowingContinuation { continuation in
                owner.access(work) { continuation.resume(with:$0) }
            }
        }
        let item = try await access { db in
            try db.append(a,rows)
            try db.append(b,rows)
            return try XCTUnwrap(db.page(excluding:nil,search:"",from:0,until:2000,page:0).items.first)
        }
        owner.prepare()
        let data = try await access { try $0.read(item.id) }
        let viewer = owner.snapshot(item,data:data)
        XCTAssertFalse(owner.capture === viewer.capture)
        XCTAssertEqual(owner.capture?.id,b)
        XCTAssertFalse(owner.hasTask)
        XCTAssertFalse(viewer.hasTask)
        viewer.rename("Morning")
        XCTAssertFalse(viewer.hasTask)
        let renamed = try await access { try $0.read(b) }
        XCTAssertEqual(renamed.name,"Morning")
        XCTAssertEqual(owner.capture?.name,renamed.name)
        let failure: Error? = await withCheckedContinuation { continuation in
            viewer.delete { continuation.resume(returning:$0) }
        }
        XCTAssertNil(failure)
        let remaining = try await access { try $0.page(excluding:nil,search:"",from:0,until:2000,page:0) }
        XCTAssertEqual(remaining.items.map(\.id),[a])
        XCTAssertEqual(owner.capture?.id,a)
        XCTAssertNil(owner.capture?.name)
        XCTAssertEqual(owner.capture?.reports.count,1)
    }
}
