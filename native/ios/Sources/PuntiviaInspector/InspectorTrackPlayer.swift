import SwiftUI
import PuntiviaLocation

@MainActor struct InspectorTrackReview: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let request: String
    @State private var expanded = false
    @State private var result: Result<InspectorTrack,Error>?
    @State private var revision = 0
    private var t: InspectorText { screen.t }

    var body: some View {
        DisclosureGroup(t("track_review"), isExpanded: $expanded) {
            if expanded && screen.owner.runtime.hasConsent {
                switch result {
                case .success(let track):
                    if let playback = track.playback, let distance = track.distanceMeters {
                        InspectorTrackPlayer(t: t, track: track, player: playback, distance: distance)
                    } else { Text(t("track_unavailable")) }
                case .failure(let error):
                    Text(t("history_storage_failed") + " · " + ((error as? LocationProblem).map(t.problem) ?? String(describing: error)))
                        .foregroundColor(UI.color(.pvBad))
                case nil: Text(t("history_loading"))
                }
            }
        }
        .font(UI.font(15, .medium)).padding(16).toolPanel().padding(.top, 12)
        .accessibilityIdentifier("puntivia.trackReview")
        .onChange(of: expanded) { open in
            revision += 1
            result = nil
            guard open else { return }
            let token = revision
            screen.owner.history.track(request: request) { value in
                if token == revision { result = value }
            }
        }
    }
}

/// Playback owns only the expanded view's clock. It never starts a watch or writes a location.
@MainActor struct InspectorTrackPlayer: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let track: InspectorTrack
    let player: TrackPlayback
    let distance: Double
    @Environment(\.scenePhase) private var scene
    @State private var progress: Int64 = 0
    @State private var speed = 1
    @State private var playing = false
    @State private var error: String?
    @State private var frame: TrackPlayback.Frame?

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(String(format: t("track_stats"), track.measured, track.retained, track.sections))
                .font(UI.font(13)).foregroundColor(UI.color(.pvSub))
            Text(t.distance(distance)).font(UI.font(25, .semibold))
            Text(String(format: "%.2f / %.2f s", Double(progress)/1000, Double(player.durationMs)/1000))
                .font(UI.font(15, .medium))
            if let frame {
                Text(t.point(frame.coordinate) + "\n" + InspectorHistoryText(t: t).date(frame.sampledAtMs, precise: true)
                     + " · " + t(frame.interpolated ? "track_interpolated" : "track_observed"))
                    .font(UI.font(13)).foregroundColor(UI.color(.pvSub)).fixedSize(horizontal: false, vertical: true)
            }
            if let error { Text(error).foregroundColor(UI.color(.pvBad)) }
            Slider(value: Binding(get: { Double(progress) / Double(player.durationMs) }, set: { fraction in
                playing = false
                let ms = Int64(exactly: (fraction * Double(player.durationMs)).rounded()) ?? player.durationMs
                show { try player.frame(at: min(player.durationMs, ms)) }
            })).accessibilityLabel(t("track_seek")).accessibilityIdentifier("puntivia.trackSeek")
            HStack {
                Button(t(playing ? "track_pause" : "track_play")) {
                    if progress == player.durationMs { progress = 0 }
                    playing.toggle()
                }.frame(maxWidth: .infinity, minHeight: 44).accessibilityIdentifier("puntivia.trackPlay")
                Button("\(speed)×") { speed = speed == 4 ? 1 : speed * 2 }
                    .frame(maxWidth: .infinity, minHeight: 44).accessibilityIdentifier("puntivia.trackRate")
            }
            Text(t("track_note")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
        }
        .monospacedDigit().padding(.top, 12).accessibilityIdentifier("puntivia.trackPlayer")
        .onAppear { show { try player.frame(at: progress) } }
        .onDisappear { playing = false }
        .onChange(of: scene) { if $0 != .active { playing = false } }
        .task(id: playing ? speed : 0) {
            let start = ProcessInfo.processInfo.systemUptime, origin = progress, rate = Double(speed)
            while playing && !Task.isCancelled {
                let elapsed = Int64((ProcessInfo.processInfo.systemUptime - start) * 1000)
                show { try player.advance(fromMs: origin, elapsedMs: elapsed, rate: rate) }
                if progress == player.durationMs { playing = false; return }
                do { try await Task.sleep(nanoseconds: 50_000_000) } catch { return }
            }
        }
    }
    private func show(_ value: () throws -> TrackPlayback.Frame) {
        do {
            let next = try value()
            frame = next
            progress = next.progressMs
            error = nil
        } catch {
            playing = false
            self.error = (error as? LocationProblem).map(t.problem) ?? error.localizedDescription
        }
    }
}
