import SwiftUI

/// The directory describes tasks. Measurements and live state belong to the map and log.
@MainActor struct InspectorTaskMenu: View {
    typealias Page = InspectorToolsScreen.Page
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let open: (Page) -> Void
    @ObservedObject var recording: InspectorRecording
    let background: InspectorBackgroundTask?
    let tasks: () -> Void
    let record: () -> Void
    var showsNavigation = false
    @Environment(\.sizeCategory) private var sizeCategory
    private var compact: Bool { sizeCategory > .large || UIScreen.main.bounds.width < 360 }
    private func title(_ value: String, _ size: CGFloat) -> some View {
        Text(value).font(Font(InspectorStyle.display(size, chinese: t.usesChineseLabels))).tracking(0.35)
            .fixedSize(horizontal: false, vertical: true)
    }
    private func code(_ value: String) -> some View {
        Text(value).font(Font(InspectorStyle.monospaced(10, .medium))).tracking(1).foregroundColor(UI.color(.pvSub))
    }
    private func index(_ number: String, _ key: String) -> some View {
        HStack(spacing: 0) {
            Text(number).font(UI.serif(14, italic: true)).foregroundColor(UI.color(.pvEtch)).frame(width: 23, alignment: .leading)
            if key == "LNG / LAT" { code(key) }
            else { Text(t(key)).font(UI.font(11, .medium)).foregroundColor(UI.color(.pvSub)) }
        }.accessibilityAddTraits(.isHeader)
    }
    private var rule: some View { UI.separator(inset: 0) }
    private var group: some View { rule.padding(.top, 19).padding(.bottom, 16) }
    private var arrow: some View {
        Image(systemName: "arrow.up.right").font(.system(size: 10)).foregroundColor(UI.color(.pvMuted)).accessibilityHidden(true)
    }
    private func link<Content: View>(_ page: Page, id: String? = nil, @ViewBuilder content: () -> Content) -> some View {
        Button { open(page) } label: {
            content().frame(maxWidth: .infinity, minHeight: 48, alignment: .leading).contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityIdentifier("puntivia." + (id ?? page.rawValue))
    }
    private func item(_ page: Page, _ hint: String, _ size: CGFloat = 14, key: String? = nil,
                      mark: InspectorEngraving.Kind? = nil, symbol: String? = nil) -> some View {
        link(page) {
            HStack(spacing: 8) {
                if let symbol { Image(systemName: symbol).font(.system(size: 15)).foregroundColor(UI.color(.pvSub)).accessibilityHidden(true) }
                VStack(alignment: .leading, spacing: 5) {
                    HStack(spacing: 4) {
                        if size > 15 { title(t(key ?? page.rawValue), size) }
                        else { Text(t(key ?? page.rawValue)).font(UI.font(size, .semibold)) }
                        Spacer(minLength: 0)
                        arrow
                    }
                    Text(t("fieldwork_" + hint)).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                        .fixedSize(horizontal: false, vertical: true)
                    if let mark { InspectorEngraving(kind: mark).frame(height: mark == .shapes ? 32 : 24) }
                }
            }.frame(minHeight: 44).padding(.vertical, 8)
        }
    }
    private var heading: some View {
        VStack(alignment: .leading, spacing: 8) {
            code("PUNTIVIA / FIELDWORK")
            HStack(alignment: .center, spacing: 8) {
                title(t("fieldwork"),compact ? 34 : 42).minimumScaleFactor(0.8)
                    .accessibilityIdentifier(showsNavigation ? "puntivia.fieldwork" : "puntivia.pageTitle")
                    .accessibilityLabel(t("tools")).accessibilityAddTraits(.isHeader)
                Spacer(minLength: 0)
                if recording.hasTask || background != nil {
                    InspectorRecordingShortcut(recording:recording,t:t,place:.tools,background:background,open:tasks)
                        .id(background != nil).frame(width:compact ? 137 : 149,height:48)
                } else {
                    Text(t("fieldwork_summary")).font(UI.font(11)).lineSpacing(5).foregroundColor(UI.color(.pvSub))
                        .multilineTextAlignment(.trailing).fixedSize()
                }
            }
        }.padding(.top, 6).padding(.bottom, 22)
    }
    private var setup: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack { index("I","parameter_configuration"); Spacer(); code("SETUP") }
            link(.settings, id: "settings") {
                HStack(spacing: 8) {
                    VStack(alignment: .leading, spacing: 6) {
                        title(t("location_parameters"),compact ? 24 : 28)
                        Text(t("fieldwork_location")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                    }
                    Spacer(minLength: 0)
                    InspectorEngraving(kind: .gauge).frame(width: compact ? 60 : 78,height: 57)
                }.padding(.vertical, 8).frame(minHeight: 86)
            }
            rule
            link(.mapSettings, id: "mapSettings") {
                HStack(spacing: 8) {
                    UI.icon("layer",16).foregroundColor(UI.color(.pvSub))
                    if !t.usesChineseLabels && compact {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(t("map_settings")).font(UI.font(14, .semibold))
                            Text(t("fieldwork_map")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                        }.padding(.vertical, 9)
                        Spacer(minLength: 0)
                    } else {
                        Text(t("map_settings")).font(UI.font(14,.semibold))
                        Spacer(minLength: 0)
                        Text(t("fieldwork_map")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                    }
                    arrow
                }
            }
        }.padding(.horizontal,17).padding(.top,12)
            .background(InspectorMaterial(kind: .face,radius: 18).shadow(color: .black.opacity(0.12),radius: 10,y: 7))
    }
    private var coordinates: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                VStack(alignment: .leading, spacing: 5) {
                    index("II","LNG / LAT")
                    title(t("address_coordinates"),24)
                }
                Spacer(minLength: 4)
                InspectorEngraving(kind: .grid).frame(width: 68,height: 42)
            }.padding(.top,23).padding(.bottom,12)
            rule
            HStack(spacing: compact ? 12 : 22) {
                item(.geocoding,"address")
                item(.reverseGeocoding,"reverse")
            }
            rule
            HStack(spacing: compact ? 12 : 22) {
                item(.coordinateConversion,"convert")
                item(.twoPointDistance,"distance")
            }
        }
    }
    private var objects: some View {
        HStack(spacing: 18) {
            item(.mapLab,"objects",23,mark: .shapes)
            Button { open(.stars) } label: {
                VStack(alignment: .leading, spacing: 6) {
                    UI.icon("star",18).foregroundColor(UI.color(.pvEtch))
                    HStack { title(t("stars"),18); Spacer(minLength: 0); arrow }
                    Text(t("fieldwork_stars")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                }.padding(10).frame(width: compact ? 91 : 102).frame(minHeight: 100)
                    .background(InspectorMaterial(kind: .bookmark,radius: 8)).contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityIdentifier("puntivia.stars")
        }
    }
    @ViewBuilder private var monitoring: some View {
        if compact && !t.usesChineseLabels {
            item(.fences,"fence",13,symbol: "pentagon")
            rule
            item(.services,"background",13,symbol: "scope")
        } else {
            HStack(spacing: compact ? 12 : 22) {
                item(.fences,"fence",13,symbol: "pentagon")
                item(.services,"background",13,symbol: "scope")
            }
        }
    }
    var body: some View {
        VStack(alignment: .leading,spacing: 0) {
            heading
            setup.fixedSize(horizontal: false, vertical: true)
            coordinates
            group
            index("III","places_routes")
            HStack(spacing: compact ? 12 : 22) {
                item(.mapSearch,"places",21,mark: .pin)
                item(.routes,"route",21,key: "routes_planning",mark: .path)
            }
            group
            index("IV","map_markup")
            objects
            group
            index("V","location_monitoring")
            Button(action: record) {
                HStack(spacing: 8) {
                    VStack(alignment: .leading, spacing: 4) {
                        title(t("recording_title"),21)
                        Text(t(recording.state == .ready ? "recording_hint" : InspectorRecordingScreen.status(recording)))
                            .font(UI.font(12)).foregroundColor(UI.color(recording.running ? .pvSuccess : .pvSub))
                    }
                    Spacer(minLength: 0)
                    InspectorEngraving(kind: .track).frame(width: compact ? 72 : 88,height: 35)
                    arrow
                }.padding(.vertical,12).contentShape(Rectangle())
            }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.recordTrack")
            rule
            monitoring
            group
            HStack(spacing: 12) {
                VStack(alignment: .leading,spacing: 5) {
                    Text("VI").font(UI.serif(14,italic: true)).foregroundColor(UI.color(.pvEtch))
                    Text(t("map_resources")).font(UI.font(11)).foregroundColor(UI.color(.pvSub))
                }.frame(width: 64,alignment: .leading)
                item(.offline,"offline",symbol: "arrow.down.to.line")
            }
        }.foregroundColor(UI.color(.pvInk)).multilineTextAlignment(.leading)
            .fixedSize(horizontal: false, vertical: true)
    }
}
