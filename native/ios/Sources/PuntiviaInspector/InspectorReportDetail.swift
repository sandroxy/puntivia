import SwiftUI

/// A single saved observation can expire independently of the lightweight playback snapshot.
@MainActor struct InspectorReportDetail: View {
    private typealias UI = InspectorToolComponents
    let number: Int
    let reports: InspectorTrackReports
    let journal: InspectorReportSource
    let t: InspectorText
    let reveal: ((Int) -> Void)?

    @State private var loadID: UUID?
    @State private var result: Result<InspectorHistoryRecord?,Error>?
    @State private var expanded = false
    private var entry: InspectorTrackReports.Entry { reports[number] }
    private var history: InspectorHistoryText { .init(t:t) }

    var body: some View {
        VStack(alignment:.leading,spacing:12) {
            Text(reports.label(number,t:t)).font(UI.font(16,.semibold))
                .foregroundColor(UI.color(entry.category == "error" ? .pvDestructive : .pvEtch))
            Text(entry.summary(t)).font(UI.font(14,.medium))
            UI.rule
            clock("track_report_sample",entry.sampled)
            clock("track_report_clock",entry.received)
            if let sampled = entry.sampled {
                clockValue(t("history_delta"),InspectorReportSheet.interval(entry.received-sampled))
                note(t("history_delta_hint"))
            }
            if let index = reports.stop(number), let reveal {
                Button { reveal(index) } label: {
                    Text(String(format:t("track_report_locate"),index+1)).font(UI.font(14,.semibold))
                        .padding(.horizontal,12).frame(maxWidth:.infinity,minHeight:48)
                        .modifier(InspectorButtonSurface(primary:true,elevation:.navigation))
                }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.trackReportLocate")
            } else if reports.stop(number) == nil && entry.category == "accepted" { note(t("track_report_alone_hint")) }
            savedRecord
        }.frame(maxWidth:.infinity,alignment:.leading)
            .onAppear(perform:load).onDisappear { loadID = nil }
    }

    private func load() {
        guard result == nil else { return }
        let id = UUID()
        loadID = id
        journal.observation(number,entry.id) { value in
            guard id == loadID else { return }
            result = value
        }
    }

    @ViewBuilder private var savedRecord: some View {
        switch result {
        case .none: note(t("history_loading"))
        case .failure(let error):
            note(t("history_storage_failed")+" · "+error.localizedDescription)
            Button(t("retry")) { result = nil; load() }.frame(minHeight:48)
        case .success(nil): note(t("track_report_expired"))
        case .success(let record?):
            UI.rule
            if let address = record.fields["address"], !address.isEmpty {
                Text(address).font(UI.font(15,.medium)).textSelection(.enabled)
            }
            if let lon = record.fields["longitude"], let lat = record.fields["latitude"],
               let system = record.fields["coordinateSystem"] {
                clockValue(InspectorCoordinateText.systemName(system),lon+", "+lat)
            } else { note(t("history_no_coordinate")) }
            Button { expanded.toggle() } label: {
                HStack {
                    Text(t("history_raw_snapshot")).font(UI.font(14,.semibold))
                    Spacer()
                    Image(systemName:expanded ? "chevron.up" : "chevron.down").font(.system(size:13))
                }.padding(.horizontal,14).frame(minHeight:48)
                    .modifier(InspectorButtonSurface(elevation:.navigation))
            }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.trackReportRaw")
            if expanded {
                fields("history_raw_snapshot",record.fields.merging(["recordID":record.id,"outcome":record.outcome]) { _,new in new })
                fields("history_arguments",record.arguments)
                fields("history_actual",record.actual)
            }
        }
    }

    @ViewBuilder private func fields(_ key: String,_ values: [String:String]) -> some View {
        if !values.isEmpty {
            Text(t(key)).font(UI.font(15,.semibold)).foregroundColor(UI.color(.pvEtch))
                .accessibilityIdentifier("puntivia.trackReportFields."+key)
            ForEach(values.keys.sorted(),id:\.self) { name in
                clockValue(name,values[name] ?? "")
            }
        }
    }

    private func note(_ text: String) -> some View {
        Text(text).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).fixedSize(horizontal:false,vertical:true)
    }

    private func clock(_ key: String,_ value: Int64?) -> some View {
        clockValue(t(key),value.map { history.date($0,precise:true) } ?? t("track_report_missing"))
            .accessibilityElement(children:.combine).accessibilityIdentifier("puntivia."+key)
    }

    private func clockValue(_ key: String,_ value: String) -> some View {
        VStack(alignment:.leading,spacing:4) {
            Text(key).font(UI.font(12,.medium)).foregroundColor(UI.color(.pvSub))
            Text(value).font(Font(InspectorStyle.monospaced(15,.medium)))
        }.textSelection(.enabled).fixedSize(horizontal:false,vertical:true)
    }
}
