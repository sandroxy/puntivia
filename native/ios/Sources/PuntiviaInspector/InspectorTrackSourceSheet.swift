import SwiftUI

/// Select a row to read its statistics. Only an explicit action changes the map selection.
@MainActor struct InspectorTrackSourceSheet: View {
    private typealias UI = InspectorToolComponents
    private typealias Group = InspectorTrackSources.Group
    private typealias Format = InspectorTrackAnalysis
    let track: InspectorTrack
    let point: Int
    let t: InspectorText
    var editor: InspectorMarkEditor?
    let isolate: (InspectorTrackSources.Group) -> Void
    let inspect: (Int) -> Void
    @State private var selection: Int?
    private var data: InspectorTrackSources { track.profile.sources }
    private var row: Int { selection ?? data.row(at:point) }
    private var multiple: Bool { data.groups.count > 1 }

    private func name(_ group: Group) -> String { InspectorTrackSourcePlot.name(group.label,t) }

    var body: some View {
        VStack(alignment:.leading,spacing:12) {
            Text(t("track_source_distribution")+"   ·   "+String(track.measured))
                .font(UI.font(14,.semibold)).foregroundColor(UI.color(.pvEtch))
            VStack(spacing:0) {
                ForEach(data.groups.indices,id:\.self) { index in
                    if multiple {
                        Button { selection = index } label: { distribution(index) }
                            .buttonStyle(InspectorPressStyle())
                            .accessibilityIdentifier("puntivia.trackSourceRow\(index)")
                            .accessibilityAddTraits(index == row ? .isSelected : [])
                    } else {
                        distribution(index).accessibilityElement(children:.combine)
                            .accessibilityIdentifier("puntivia.trackSourceRow\(index)")
                    }
                }
            }
            if row == data.row(at:point) { editor }
            details(data.groups[row])
            Divider()
            note("track_source_guide")
            note("track_source_adjacency")
        }.frame(maxWidth:.infinity,alignment:.leading).font(UI.font(14)).monospacedDigit().padding(.top,6)
    }

    private func distribution(_ index: Int) -> some View {
        let group = data.groups[index], count = group.points.count
        let ratio = Double(count)/Double(track.measured)
        let ink = UI.color(InspectorTrackSourcePlot.ink(group.label))
        return VStack(spacing:8) {
            HStack(spacing:8) {
                Circle().fill(group.label == .unknown ? Color.clear : ink)
                    .overlay(Circle().stroke(ink,lineWidth:1)).frame(width:7,height:7)
                Text(name(group)).font(UI.font(15,.semibold)).multilineTextAlignment(.leading)
                Spacer(minLength:0)
                Text("\(count)  ·  "+Format.percent(ratio)).font(UI.font(14,.medium))
                    .lineLimit(1).minimumScaleFactor(0.74).layoutPriority(1)
                if multiple {
                    Image(systemName:index == row ? "chevron.down" : "chevron.right")
                        .font(.system(size:11,weight:.semibold)).frame(width:12)
                }
            }.foregroundColor(index == row ? ink : UI.color(.pvSub))
            GeometryReader { proxy in
                ZStack(alignment:.leading) {
                    Capsule().fill(UI.color(.pvLine))
                    Capsule().fill(ink.opacity(index == row ? 1 : 0.56))
                        .frame(width:max(1,proxy.size.width*ratio))
                }
            }.frame(height:3)
        }.padding(.vertical,10).frame(minHeight:48).contentShape(Rectangle())
    }

    private func value(_ key: String,_ text: String) -> some View {
        HStack(alignment:.firstTextBaseline,spacing:8) {
            Text(t(key)).foregroundColor(UI.color(.pvSub))
            Spacer(minLength:0)
            Text(text).font(UI.font(14,.semibold)).multilineTextAlignment(.trailing).layoutPriority(1)
        }
    }

    private func note(_ key: String) -> some View {
        Text(t(key)).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).fixedSize(horizontal:false,vertical:true)
    }

    private func action(_ key: String, _ id: String, _ perform: @escaping () -> Void) -> some View {
        Button(action:perform) {
            Text(t(key)).font(UI.font(14,.semibold)).padding(.horizontal,12)
                .frame(maxWidth:.infinity,minHeight:48)
                .modifier(InspectorButtonSurface(elevation:.navigation))
        }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia."+id)
    }

    @ViewBuilder private func details(_ group: Group) -> some View {
        let pairs = group.sequence
        let accuracy = group.accuracy
        VStack(alignment:.leading,spacing:10) {
            if multiple {
                Text(name(group)).font(UI.font(18,.semibold))
                    .foregroundColor(UI.color(InspectorTrackSourcePlot.ink(group.label)))
            }
            value("track_source_accuracy",accuracy.median.map(Format.distance) ?? t("track_report_missing"))
            value("track_source_accuracy_count","\(accuracy.count) / \(group.points.count)")
            if group.label == .unknown {
                note("track_source_unknown")
            } else if pairs.pairs.isEmpty {
                note("track_source_no_pair")
            } else {
                value("track_source_same",String(pairs.pairs.count))
                value("track_source_length",Format.distance(pairs.meters))
                value("track_source_max",Format.distance(pairs.maximum))
            }
            if group.label == .system { note("track_source_system") }
            if group.label == .network { note("track_source_network") }
        }
        HStack(spacing:8) {
            if multiple { action("track_source_switch","trackIsolate") { isolate(group) } }
            if let peak = pairs.peak, pairs.maximum > 0 {
                action("track_source_find_max","trackSourcePeak") { inspect(pairs.pairs[peak].end) }
            }
        }
    }
}
