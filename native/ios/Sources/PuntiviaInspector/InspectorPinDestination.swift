import SwiftUI

/// Resolve one explicit link against the original archive before presenting any UI.
struct InspectorPinDestination {
    typealias Archive = InspectorRecordingArchive
    enum Source {
        case request(InspectorSavedHistory)
        case recording(InspectorRecording.Capture)
    }

    let item: Archive.Item
    let mark: InspectorReviewMark
    let source: Source
    let intervals: InspectorMarkedPeriods?
    let track: InspectorTrack?
    let start: InspectorReviewMark.Position?

    init?(_ db: Archive, item: Archive.Item) throws {
        let target = InspectorReviewMark.Target(id:item.id,recording:item.saved == nil)
        guard let current = try db.selection(target).focus, current.mark.id == item.shortcut?.mark.id else { return nil }
        let mark = current.mark
        self.item = item
        self.mark = mark
        if target.recording {
            let capture = try db.read(item.id)
            source = .recording(capture)
            if mark.period != nil {
                let periods = try InspectorMarkedPeriods(db,capture,marks:[mark])
                guard periods.index(mark) != nil else { return nil }
                intervals = periods
                track = periods.track(mark)
            } else {
                intervals = nil
                track = try capture.review(db)
            }
        } else {
            let saved = try db.saved(item)
            source = .request(saved)
            intervals = nil
            track = saved.track
        }
        start = track.flatMap { mark.resolve(in:$0) }
        if mark.reading != .period && (start == nil || track?.playback == nil || track?.distanceMeters == nil) { return nil }
    }

    @MainActor func open(_ screen: InspectorToolsScreen) {
        guard mark.trial != nil, let track else { enter(screen,start); return }
        let target = InspectorReviewMark.Target(id:item.id,recording:item.saved == nil)
        let sheet = InspectorSheet(t:screen.t,title:screen.t("review_marks"),close:{ [weak screen] in
            screen?.dismiss(animated:true)
        },tallReading:true) {
            InspectorMarkRow(context:.init(screen.owner,target),track:track,item:mark,intervals:intervals,
                             expanded:true,toggle:{},changed:{},open:{ [weak screen] position in
                guard let screen else { return }
                screen.dismiss(animated:true) { enter(screen,position) }
            },openPeriod:nil,pin:.constant(nil),singleTrial:true)
        }
        screen.presentTrackSheet(sheet,reading:true)
    }

    @MainActor private func enter(_ screen: InspectorToolsScreen, _ position: InspectorReviewMark.Position?) {
        guard screen.owner.runtime.hasConsent, screen.viewIfLoaded?.window != nil, screen.presentedViewController == nil,
              screen.navigationController?.topViewController === screen, item.id != screen.owner.recording.protectedID else { return }
        switch source {
        case .request(let saved):
            if let track, let playback = track.playback, let distance = track.distanceMeters {
                InspectorTrackPlayer.open(screen,track:track,scope:.init(saved:saved,t:screen.t),
                                          playback:playback,distance:distance,start:position)
            }
        case .recording(let capture):
            let archive = screen.owner.recording.snapshot(item,data:capture)
            InspectorRecordingScreen.open(from:screen,owner:screen.owner,archive:archive,shortcut:(self,position))
        }
    }
}
