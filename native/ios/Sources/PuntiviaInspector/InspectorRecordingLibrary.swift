import SwiftUI

/// The directory owns only a page of headers. Opening a summary reads a separate, immutable journal prefix.
@MainActor struct InspectorRecordingLibrary: View {
    typealias UI = InspectorToolComponents
    typealias Archive = InspectorRecordingArchive

    unowned let screen: InspectorToolsScreen
    @ObservedObject var recording: InspectorRecording
    @State private var page: Archive.Page?
    @State private var section: InspectorSavedHistory.Section = .all
    @State private var query = ""
    @State private var dates: ClosedRange<Date>?
    @State private var showingDates = false
    @State private var showingStorage = false
    @State private var failure: String?
    @State private var opening: UUID?
    @State private var loading = false
    @State private var token = UUID()
    @State private var position = 0
    private var t: InspectorText { screen.t }
    private var filtered: Bool { section != .all || dates != nil || !query.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty }
    private var text: InspectorHistoryText { .init(t:t) }

    var body: some View {
        ScrollViewReader { reader in
            InspectorReadingView(screen:screen) {
                if screen.owner.runtime.hasConsent {
                    if recording.hasTask {
                        InspectorRecordingShortcut(recording:recording,t:t,place:.library) { [weak screen] in
                            guard let screen, opening == nil, recording.hasTask else { return }
                            screen.view.endEditing(true)
                            InspectorRecordingScreen.open(screen)
                        }.frame(maxWidth:.infinity).frame(height:60)
                    }
                    filters
                    if let page, page.used >= page.capacity*9/10 {
                        Text(t("library_storage_full")).font(UI.font(13,.medium)).foregroundColor(UI.color(.pvBad))
                            .padding(.bottom,12)
                    }
                    if let page, page.savedBytes >= Archive.savedCapacity*9/10 {
                        Text(t("archive_near_capacity")).font(UI.font(13,.medium)).foregroundColor(UI.color(.pvBad))
                            .padding(.bottom,12)
                    }
                    if !recording.persistent {
                        Text(t("recording_held"))
                            .font(UI.font(13)).foregroundColor(UI.color(.pvSub)).padding(.bottom,12)
                    }
                    directory
                } else { UI.row(t("history_consent")).toolPanel() }
            } action: {
                InspectorNavigationActions(t:t,secondary:[
                    .init(id:"libraryStorage",title:t("library_storage"),icon:"info.circle.fill",enabled:page != nil,
                          perform:{ showingStorage = true })
                ])
            }.onChange(of:position) { _ in reader.scrollTo(InspectorReadingAnchor.top,anchor:.top) }
        }
        .onAppear { load(page?.index ?? 0) }
        .onChange(of:recording.revision) { _ in load(page?.index ?? 0) }
        .onChange(of:recording.protectedID) { _ in load(page?.index ?? 0) }
        .onChange(of:query) { _ in load(0,reset:true,delay:0.18) }
        .onChange(of:section) { _ in load(0,reset:true) }
        .onChange(of:dates) { _ in load(0,reset:true) }
        .onDisappear { token = UUID(); opening = nil }
        .sheet(isPresented:$showingDates) {
            RecordingDates(t:t,dates:$dates,close:{ showingDates = false })
        }
        .sheet(isPresented:$showingStorage) {
            InspectorSheet(t:t,title:t("library_storage"),close:{ showingStorage = false }) {
                if let page {
                    VStack(alignment:.leading,spacing:14) {
                        Text(t("library_storage_hint")).font(UI.font(13,.medium)).foregroundColor(UI.color(.pvSub))
                        Text(String(format:"%.2f / %d MiB",locale:t.locale,Double(page.used)/1048576,page.capacity/1048576))
                            .font(UI.numericSerif(23)).monospacedDigit()
                        ProgressView(value:Double(page.used),total:Double(page.capacity))
                        Text(t("archive_limits")).font(UI.font(13,.medium)).foregroundColor(UI.color(.pvSub))
                        Text(String(format:"%.2f / %d MiB",locale:t.locale,Double(page.savedBytes)/1048576,Archive.savedCapacity/1048576))
                            .font(UI.numericSerif(23)).monospacedDigit()
                        ProgressView(value:Double(page.savedBytes),total:Double(Archive.savedCapacity))
                        Text(t(recording.persistent ? "library_storage_note" : "library_storage_memory"))
                        Text(t("library_limits")).foregroundColor(UI.color(.pvSub))
                    }.font(UI.font(14)).padding(.vertical,12)
                }
            }
        }
    }

    private var filters: some View {
        VStack(alignment:.leading,spacing:10) {
            HStack(spacing:10) {
                InspectorInputField(t:t,title:t("library_search"),placeholder:t("library_search"),id:"librarySearch",
                                    text:$query,kind:.search)
                Button {
                    screen.view.endEditing(true)
                    showingDates = true
                } label: {
                    HStack(spacing:6) {
                        Image(systemName:"calendar").font(.system(size:16,weight:.medium))
                        Text(t("library_dates")).font(UI.font(14,.semibold))
                    }.padding(.horizontal,12).frame(minHeight:48)
                        .modifier(InspectorButtonSurface(primary:dates != nil,elevation:.navigation))
                }.fixedSize().accessibilityIdentifier("puntivia.libraryDates")
            }
            if let dates {
                let first = text.date(Int64(dates.lowerBound.timeIntervalSince1970*1000))
                let last = text.date(Int64(dates.upperBound.timeIntervalSince1970*1000))
                Text(first == last ? first : first+" – "+last).font(UI.font(13,.medium)).monospacedDigit()
                    .accessibilityIdentifier("puntivia.libraryRange")
            }
            HStack(alignment:.bottom,spacing:6) {
                ForEach(InspectorSavedHistory.Section.allCases,id:\.self) { value in
                    let selected = value == section
                    Button { screen.view.endEditing(true); section = value } label: {
                        VStack(spacing:0) {
                            Text(t(value.key)).font(UI.font(14,selected ? .semibold : .medium))
                                .foregroundColor(UI.color(selected ? .pvAccent : .pvSub))
                                .fixedSize(horizontal:false,vertical:true).frame(maxWidth:.infinity,minHeight:43)
                            Capsule().fill(UI.color(selected ? .pvAccent : .pvLine)).frame(height:selected ? 2 : 1)
                        }.contentShape(Rectangle())
                    }.buttonStyle(InspectorPressStyle()).accessibilityAddTraits(selected ? .isSelected : [])
                     .accessibilityIdentifier("puntivia.archiveSection."+String(value.rawValue))
                }
            }
        }.padding(.bottom,16)
    }

    @ViewBuilder private var directory: some View {
        if let failure {
            Text(failure).font(UI.font(13)).foregroundColor(UI.color(.pvBad)).textSelection(.enabled)
            Button { load(page?.index ?? 0) } label: { UI.action(t("retry")) }
        } else if let page, !page.items.isEmpty {
            LazyVStack(spacing:0) {
                ForEach(Array(page.items.enumerated()),id:\.element.id) { i,item in
                    let date = text.date(item.started)
                    if i == 0 || text.date(page.items[i-1].started) != date {
                        HStack(spacing:14) {
                            Text(date).font(UI.numericSerif(21)).monospacedDigit().fixedSize()
                            UI.separator(inset:0)
                        }.padding(.top,i == 0 ? 0 : 16).padding(.bottom,4)
                    } else { UI.separator(inset:0) }
                    Button { open(item) } label: {
                        if let summary = item.saved {
                            InspectorArchiveEntry(t:t,summary:summary,start:item.started,name:item.name,navigable:true,
                                                  busy:opening == item.id,pinned:item.pinned,match:item.match)
                        } else {
                            RecordingEntry(t:t,item:item,recording:recording,busy:opening == item.id)
                        }
                    }.buttonStyle(InspectorRowStyle())
                        .accessibilityIdentifier((item.saved == nil ? "puntivia.libraryEntry." : "puntivia.savedEntry.")+item.id.uuidString)
                }
            }
            if page.pages > 1 {
                InspectorPagination(t:t,page:page.index,pages:page.pages,loading:loading,id:"library") {
                    load($0,reset:true)
                }.padding(.top,14)
            }
        } else if loading { ProgressView().frame(maxWidth:.infinity).padding(.vertical,36) }
        else if page != nil {
            VStack(spacing:12) {
                Text(t(filtered ? "library_no_match":"library_empty")).font(UI.font(17,.semibold))
                if filtered {
                    Button { query = ""; dates = nil; section = .all } label: {
                        Text(t("library_clear")).font(UI.font(14,.medium)).padding(.horizontal,16).frame(minHeight:48)
                            .modifier(InspectorButtonSurface(elevation:.navigation))
                    }.accessibilityIdentifier("puntivia.libraryClear")
                } else {
                    Text(t("library_empty_note")).foregroundColor(UI.color(.pvSub)).font(UI.font(14))
                }
            }.multilineTextAlignment(.center).padding(.vertical,42).padding(.horizontal,16).frame(maxWidth:.infinity)
        }
    }

    private func load(_ index: Int,reset: Bool = false,delay: TimeInterval = 0) {
        let key = UUID()
        token = key
        failure = nil
        opening = nil
        guard screen.owner.runtime.hasConsent else {
            page = nil
            query = ""
            dates = nil
            return
        }
        loading = true
        let active = recording.protectedID, search = query, selected = section, labels = t
        let from = dates.map { Int64($0.lowerBound.timeIntervalSince1970*1000) } ?? 0
        let until = dates.flatMap { Calendar.current.date(byAdding:.day,value:1,to:$0.upperBound) }
            .map { Int64($0.timeIntervalSince1970*1000) } ?? Int64.max
        DispatchQueue.main.asyncAfter(deadline:.now()+delay) { [weak screen] in
            guard let screen, token == key,screen.owner.runtime.hasConsent else { return }
            recording.access({ try $0.page(excluding:active,search:search,from:from,until:until,page:index,section:selected,t:labels) }) {
                [weak screen] result in
                guard let screen, token == key,screen.owner.runtime.hasConsent else { return }
                loading = false
                switch result {
                case .failure(let error): failure = error.localizedDescription
                case .success(let value):
                    page = value
                    if reset || index != value.index { position += 1 }
                }
            }
        }
    }

    private func open(_ item: Archive.Item) {
        guard !loading, opening == nil, recording.protectedID != item.id, screen.owner.runtime.hasConsent else { return }
        screen.view.endEditing(true)
        let key = UUID()
        token = key
        opening = item.id
        screen.openArchive(item,valid:{ token == key }) { error in
            opening = nil
            failure = error?.localizedDescription
        }
    }
}

extension InspectorToolsScreen {
    /// Both the directory and History open the same immutable archive directly.
    func openArchive(_ item: InspectorRecordingArchive.Item, valid: @escaping () -> Bool,
                     finished: @escaping (Error?) -> Void) {
        let recording = owner.recording
        func canOpen(_ screen: InspectorToolsScreen) -> Bool {
            valid() && screen.owner.runtime.hasConsent && screen.viewIfLoaded?.window != nil &&
                screen.navigationController?.topViewController === screen && screen.presentedViewController == nil
        }
        if item.saved != nil {
            recording.access({ try $0.saved(item) }) { [weak self] result in
                guard let self, valid() else { return }
                switch result {
                case .success(let data):
                    finished(nil)
                    if canOpen(self) { openSavedHistory(data) }
                case .failure(let error): finished(error)
                }
            }
        } else {
            recording.access({ try $0.read(item.id) }) { [weak self] result in
                guard let self, valid() else { return }
                switch result {
                case .success(let data):
                    finished(nil)
                    if canOpen(self), recording.protectedID != item.id {
                        InspectorRecordingScreen.open(self,archive:recording.snapshot(item,data:data))
                    }
                case .failure(let error): finished(error)
                }
            }
        }
    }
}

@MainActor private struct RecordingEntry: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let item: InspectorRecordingArchive.Item
    let recording: InspectorRecording
    let busy: Bool
    @State private var preview: InspectorRecordingPreview?
    @State private var issue: String?
    @State private var requested = false
    @Environment(\.sizeCategory) private var sizeCategory
    private var interval: String {
        let f = DateFormatter()
        f.locale = Locale(identifier:"en_US_POSIX")
        let a = Date(timeIntervalSince1970:Double(item.started)/1000)
        let b = Date(timeIntervalSince1970:Double(item.updated)/1000)
        f.dateFormat = "HH:mm:ss"
        let from = f.string(from:a)
        if !Calendar.current.isDate(a,inSameDayAs:b) { f.dateFormat = "MM/dd HH:mm:ss" }
        return from+" – "+f.string(from:b)
    }
    private var duration: String {
        let s = item.active/1000
        return s < 3600 ? String(format:"%02lld:%02lld",s/60,s%60)
            : String(format:"%02lld:%02lld:%02lld",s/3600,s/60%60,s%60)
    }

    @ViewBuilder private var measures: some View {
        let length = Text(preview?.distance.map(t.distance) ?? "—")
            .font(UI.numericSerif(19)).monospacedDigit().lineLimit(1)
        let active = Text(t("library_active")+"  "+duration)
            .font(UI.font(12,.medium)).foregroundColor(UI.color(.pvSub)).monospacedDigit().lineLimit(1)
        let row = HStack(spacing:10) { length; active }
        let stack = VStack(alignment:.leading,spacing:3) { length; active }
        if #available(iOS 16,*) {
            ViewThatFits(in:.horizontal) { row.fixedSize(); stack }
        } else if UIScreen.main.bounds.width < 375 || sizeCategory > .large || item.active >= 3600000 {
            stack
        } else { row }
    }

    var body: some View {
        let compact = sizeCategory > .large || UIScreen.main.bounds.width < 365
        HStack(spacing:compact ? 10 : 15) {
            ZStack {
                if let preview { InspectorRecordingMarks(preview:preview) }
                else if issue != nil { Image(systemName:"exclamationmark.circle").foregroundColor(UI.color(.pvBad)) }
                else { ProgressView() }
            }.frame(width:compact ? 76 : 94,height:78)
            VStack(alignment:.leading,spacing:5) {
                HStack(spacing:6) {
                    Text(t("archive_recordings")).font(UI.font(12,.semibold)).tracking(0.6)
                        .foregroundColor(Color(uiColor:.themed(0x006878,0x9aeaf3)))

                    if item.pinned { InspectorPinSymbol(t:t) }
                    Spacer(minLength:0)
                    if busy { ProgressView() }
                    else { Image(systemName:"chevron.right").font(.system(size:12,weight:.medium)).foregroundColor(UI.color(.pvSub)) }
                }
                Text(item.name ?? interval).font(UI.font(item.name == nil ? 15 : 17,.semibold))
                    .monospacedDigit().lineLimit(2).fixedSize(horizontal:false,vertical:true)
                if item.name != nil {
                    Text(interval).font(UI.font(12)).monospacedDigit().foregroundColor(UI.color(.pvSub))
                }
                if item.kind != .end {
                    Text(t(item.kind == .full ? "library_limit":"library_interrupted"))
                        .font(UI.font(12,.semibold)).foregroundColor(UI.color(.pvEtch))
                }
                measures
                if let preview, preview.points == 0 {
                    Text(t("library_no_fix")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                } else if let issue {
                    Text(t("library_preview_failed")+" · "+issue).font(UI.font(12)).foregroundColor(UI.color(.pvBad))
                }
                ZStack {
                    if let preview { InspectorRecordingMarks(preview:preview,timeline:true) }
                }.frame(maxWidth:.infinity).frame(height:23)
            }.frame(maxWidth:.infinity,alignment:.leading)
        }.padding(.vertical,16).contentShape(Rectangle())
            .onAppear {
                guard !requested else { return }
                requested = true
                recording.access({ try $0.preview(item) }) { result in
                    switch result {
                    case .success(let value): preview = value
                    case .failure(let error): issue = error.localizedDescription
                    }
                }
            }
    }
}

@MainActor private struct RecordingDates: View {
    let t: InspectorText
    @Binding var dates: ClosedRange<Date>?
    let close: () -> Void
    @State private var first = Date()
    @State private var last = Date()

    var body: some View {
        InspectorSheet(t:t,title:t("library_dates"),close:close,confirm:{
            dates = Calendar.current.startOfDay(for:first)...Calendar.current.startOfDay(for:max(first,last))
            close()
        }) {
            VStack(alignment:.leading,spacing:14) {
                Text(t("library_dates_note")).foregroundColor(Color(uiColor:.pvSub)).font(InspectorToolComponents.font(13))
                DatePicker(t("library_start_date"),selection:Binding(get:{ first },set:{ value in
                    first = Calendar.current.startOfDay(for:value)
                    last = max(first,last)
                }),displayedComponents:.date)
                DatePicker(t("library_end_date"),selection:$last,in:Calendar.current.startOfDay(for:first)...,displayedComponents:.date)
                Button { dates = nil; close() } label: {
                    Text(t("library_reset")).font(InspectorToolComponents.font(14,.medium))
                        .frame(maxWidth:.infinity,minHeight:48).modifier(InspectorButtonSurface(elevation:.navigation))
                }.accessibilityIdentifier("puntivia.libraryResetDates")
            }.font(InspectorToolComponents.font(15)).padding(.vertical,12)
        }.onAppear {
            if let dates { first = dates.lowerBound; last = dates.upperBound }
        }
    }
}
