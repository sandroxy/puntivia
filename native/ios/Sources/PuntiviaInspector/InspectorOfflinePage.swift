import PuntiviaMap
import SwiftUI

@MainActor struct InspectorOfflinePage: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorOfflineMaps
    @State private var region: InspectorOfflineMaps.City?
    @State private var selected: InspectorOfflineMaps.City?
    @State private var removal: InspectorOfflineMaps.City?
    @State private var confirmsRemoval = false
    @StateObject private var regionNotification = InspectorNotification()
    private var t: InspectorText { screen.t }
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if !screen.owner.runtime.hasConsent {
                InspectorMapAccess(screen: screen, id: "offlineGrant")
            } else {
                Text(t("offline_scope")).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
                if let error = state.error {
                    Text(error).font(UI.font(13)).foregroundColor(UI.color(.pvBad)).padding(.top, 12)
                    Button { state.open() } label: { UI.action(t("offline_refresh"), icon: "retry") }.padding(.top, 8)
                }
                UI.section(t("offline_local"))
                if state.packages.isEmpty { UI.row(t("offline_empty"), hint: t("offline_empty_hint")).toolPanel() }
                else {
                    LazyVStack(spacing: 0) {
                        ForEach(state.packages) { package in
                            packageRow(package)
                            if package.id != state.packages.last?.id { UI.rule }
                        }
                    }.toolPanel()
                }
                UI.section(t("offline_cities"))
                InspectorInputField(t: t, title: t("offline_search"), placeholder: t("offline_search"), id: "offlineSearch", text: $state.query, kind: .search)
                    .onChange(of: state.query) { _ in state.search() }
                if !state.query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    if state.results.isEmpty { UI.row(t("offline_no_cities")) }
                    else { cities(state.results).toolPanel().padding(.top, 12) }
                } else {
                    if !state.popular.isEmpty { UI.section(t("offline_popular")); cities(state.popular).toolPanel() }
                    UI.section(t("offline_catalog"))
                    if state.catalog.isEmpty {
                        UI.row(t("offline_catalog_empty"))
                        Button { state.open() } label: { UI.action(t("offline_refresh"), icon: "retry") }
                    } else { cities(state.catalog).toolPanel() }
                }
            }
        }.onAppear { state.open() }
        .sheet(item: $region) { value in
            InspectorSheet(t: t, title: state.name(value), close: { region = nil }, notification: regionNotification) {
                cities(value.children, notification: regionNotification)
            }
        }
        .sheet(item: $selected, onDismiss: { confirmsRemoval = removal != nil }) { city in
            InspectorSheet(t: t, title: state.name(city), close: { selected = nil }) {
                VStack(spacing: 12) {
                    if let package = state.packages.first(where: { $0.id == city.id }), let action = package.primary {
                        Button { selected = nil; apply(action, city) } label: { UI.action(t(package.actionKey)) }
                            .accessibilityIdentifier("puntivia.offlinePrimary")
                    }
                    Button { removal = city; selected = nil } label: {
                        Text(t("remove_package")).font(UI.font(15, .semibold)).frame(maxWidth: .infinity, minHeight: 48)
                            .modifier(InspectorButtonSurface(destructive: true, elevation: .navigation))
                    }.accessibilityIdentifier("puntivia.remove_package")
                }
            }
        }
        .alert(t("remove_package"), isPresented: $confirmsRemoval, presenting: removal) { city in
            Button(t("remove_package"), role: .destructive) { apply(.remove, city); removal = nil }
                .accessibilityIdentifier("puntivia.confirmRemovePackage")
            Button(t("cancel"), role: .cancel) { removal = nil }
        } message: { city in Text(state.name(city) + "\n\n" + t("remove_package_confirm")) }
    }
    private func cities(_ values: [InspectorOfflineMaps.City], notification: InspectorNotification? = nil) -> some View {
        InspectorOfflineCities(state: state, t: t, values: values, openRegion: { region = $0 }, download: { city in
            guard !state.packages.contains(where: { $0.id == city.id }) else { return }
            apply(.download, city, notification: notification)
        })
    }
    private func packageRow(_ package: InspectorOfflineMaps.Package) -> some View {
        HStack(spacing: 0) {
            if package.primary != nil {
                Button { selected = package.city } label: { packageLabel(package, menu: true) }
                    .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.offlinePackage.\(package.id)")
            } else {
                packageLabel(package, menu: false).accessibilityIdentifier("puntivia.offlinePackage.\(package.id)")
            }
            if let action = package.primary {
                Button { apply(action, package.city) } label: {
                    Image(systemName: action == .pause ? "pause.circle" : action == .update ? "arrow.clockwise.circle" : "arrow.down.circle")
                        .font(UI.font(23)).foregroundColor(.accentColor).frame(width: 48).frame(maxHeight: .infinity).contentShape(Rectangle())
                }.buttonStyle(InspectorRowStyle()).accessibilityLabel(t(package.actionKey))
                    .accessibilityIdentifier("puntivia.offlineAction.\(package.id)")
            } else {
                Button { removal = package.city; confirmsRemoval = true } label: {
                    UI.icon("trash", 20).foregroundColor(UI.color(.pvDestructive)).frame(width: 48).frame(maxHeight: .infinity).contentShape(Rectangle())
                }.buttonStyle(InspectorRowStyle()).accessibilityLabel(t("remove_package"))
                    .accessibilityIdentifier("puntivia.offlineRemove.\(package.id)")
            }
        }.fixedSize(horizontal: false, vertical: true)
    }
    private func packageLabel(_ package: InspectorOfflineMaps.Package, menu: Bool) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            UI.row(state.name(package.city), value: t(package.statusKey), hint: packageDetail(package), icon: menu ? "down" : nil)
            if [1, 2, 3, 10].contains(package.status) {
                ProgressView(value: Double(package.progress), total: 100).tint(Color(uiColor: .pvEtch)).padding(.horizontal, UI.rowHorizontalInset).padding(.bottom, 12)
            }
        }
    }
    private func packageDetail(_ value: InspectorOfflineMaps.Package) -> String {
        let downloaded = size(value.bytes)
        if value.status == 4 { return downloaded + (value.updateBytes.map { " · " + t("offline_update_size") + " " + size($0) } ?? "") }
        return "\(value.progress)% · " + downloaded + (value.city.bytes > 0 ? " / " + size(value.city.bytes) : "")
    }
    private func size(_ bytes: Int64) -> String { bytes == 0 ? "0 B" : bytes > 0 ? ByteCountFormatter.string(fromByteCount: bytes, countStyle: .file) : t("offline_size_unknown") }
    private func apply(_ action: OfflineMaps.Action, _ city: InspectorOfflineMaps.City, notification: InspectorNotification? = nil) {
        let target = notification ?? screen.notification
        let resuming = state.packages.first { $0.id == city.id }?.status == 3
        if state.apply(action, city: city) {
            target.show(t(feedback(action, package: state.packages.first { $0.id == city.id }, resuming: resuming)), kind: .success)
        } else if let error = state.error { target.show(error, kind: .error) }
    }
    private func feedback(_ action: OfflineMaps.Action, package: InspectorOfflineMaps.Package?, resuming: Bool) -> String {
        switch action {
        case .download:
            switch package?.status {
            case 1: return resuming ? "offline_download_resumed" : "offline_download_started"
            case 2: return "offline_download_queued"
            case 4: return "offline_package_ready"
            default: return resuming ? "offline_download_resuming" : "offline_download_preparing"
            }
        case .update:
            if package?.status == 1 { return "offline_update_downloading" }
            if package?.status == 2 { return "offline_download_queued" }
            if package?.status == 4 && package?.update == false { return "offline_package_updated" }
            return "offline_update_preparing"
        case .pause: return package?.status == 3 ? "offline_download_paused" : "offline_download_pausing"
        case .remove: return package == nil ? "offline_removed" : "offline_removing"
        }
    }
}

/// Observes package changes directly even while its parent page is covered by a sheet.
@MainActor private struct InspectorOfflineCities: View {
    typealias UI = InspectorToolComponents
    @ObservedObject var state: InspectorOfflineMaps
    let t: InspectorText
    let values: [InspectorOfflineMaps.City]
    let openRegion: (InspectorOfflineMaps.City) -> Void
    let download: (InspectorOfflineMaps.City) -> Void
    var body: some View {
        LazyVStack(spacing: 0) {
            ForEach(values) { city in
                HStack(spacing: 0) {
                    if !city.children.isEmpty {
                        Button { openRegion(city) } label: { UI.row(state.name(city), value: String(city.children.count), icon: "down") }
                            .buttonStyle(InspectorRowStyle())
                    } else {
                        let package = state.packages.first { $0.id == city.id }
                        UI.row(state.name(city), hint: package.map { t($0.statusKey) } ?? (city.bytes > 0 ? ByteCountFormatter.string(fromByteCount: city.bytes, countStyle: .file) : t("offline_size_unknown")))
                        if package == nil {
                            Button { download(city) } label: {
                                Image(systemName: "arrow.down.circle").font(UI.font(23)).foregroundColor(.accentColor)
                                    .frame(width: 48).frame(maxHeight: .infinity).contentShape(Rectangle())
                            }.buttonStyle(InspectorRowStyle()).accessibilityLabel(t("download_package") + " · " + state.name(city))
                                .accessibilityIdentifier("puntivia.offlineDownload.\(city.id)")
                        }
                    }
                }.fixedSize(horizontal: false, vertical: true).accessibilityIdentifier("puntivia.offlineCity.\(city.id)")
                if city.id != values.last?.id { UI.rule }
            }
        }
    }
}
