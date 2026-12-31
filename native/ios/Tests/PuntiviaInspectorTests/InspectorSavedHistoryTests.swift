import XCTest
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
            XCTAssertTrue(try store.save(source.collect(draft,now:104),name:"test").created)
        }
        try source.append(row("p",102,"sampleOutOfOrder",["session":"s","requestIDs":"s:w"]),now:104)
        let next = try source.evidence(watch,link:.init(.init()),now:104)[0]
        let draft = InspectorSavedHistory.Draft(watch,evidence:next,interrupted:false)
        XCTAssertTrue(try store.save(source.collect(draft,now:104),name:"test").created)
        try source.clear()
        let files = try store.page(excluding:nil,search:"",from:0,until:200,page:0).items
        XCTAssertEqual(files.count,3)
        guard files.count == 3 else { return }
        XCTAssertEqual(files[0].saved?.code,"506")
        XCTAssertNil(try store.saved(files[0]).track)
        XCTAssertEqual(files[1].saved?.skipped,1)
        XCTAssertEqual(files[2].saved?.count,0)
        XCTAssertEqual(files[2].saved?.incomplete,true)
    }

    func testFullFrozenRequestAndOneReceiptSurviveOrdinaryEvictionIndependently() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString,isDirectory:true)
        defer { try? FileManager.default.removeItem(at:url) }
        let source = try InspectorHistoryDatabase(url:nil)
        let r = row("s:a",100,"active",["recordKind":"request","session":"s","attemptKeys":"s:1","callbackCount":"3"])
        let peer = row("s:b",101,"active",r.fields)
        let event = row("e",101,"providerStarted",["attemptKey":"s:1"])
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
        let batch = try source.collect(all,now:104)
        XCTAssertEqual(batch.shared,["s:1"])
        XCTAssertEqual(batch.events.map(\.id),[event.id])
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
