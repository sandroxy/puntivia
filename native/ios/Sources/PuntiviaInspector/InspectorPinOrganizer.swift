import SwiftUI

/// One sheet owns the edit and its short-lived undo. It never opens an archive or edits its contents.
@MainActor struct InspectorPinOrganizer: View {
    typealias Archive = InspectorRecordingArchive
    typealias Item = Archive.Item
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let start: Int
    let promoted: () -> Void
    let close: () -> Void
    private var t: InspectorText { screen.t }
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var page: Archive.PinnedPage?
    @State private var previews = [UUID:InspectorRecordingPreview]()
    @State private var selection: UUID?
    @State private var busy = false
    @State private var writing = false
    @State private var failure: String?
    @State private var reloadNeeded = false
    @State private var undo: Item?
    @State private var undoIndex = 0
    @State private var undoTask: Task<Void,Never>?
    @State private var token = UUID()
    @State private var lifted: UUID?
    @State private var limit = 24
    @State private var firstVisible = true

    var body: some View {
        ScrollViewReader { reader in
            InspectorSheet(t:t,title:t("archive_organizer"),close:{ if !writing { close() } },
                           tallReading:true,doneTitle:t("archive_pins_done")) {
                if let failure {
                    Button {
                        read(reader)
                    } label: {
                        Text(failure+" · "+t("retry"))
                            .font(UI.font(14)).foregroundColor(UI.color(.pvBad))
                            .multilineTextAlignment(.leading).frame(minHeight:48)
                    }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.pinsFailure").id("pinError")
                }
                if let page {
                    InspectorPinList(t:t,page:page,previews:previews,selection:selection,lifted:lifted,
                        undoIndex:undo == nil ? nil:undoIndex,
                        select:{ id in
                            guard !busy else { return }
                            withAnimation(reduceMotion ? nil:.easeOut(duration:0.2)) {
                                selection = selection == id ? nil:id
                                failure = nil
                            }
                            if selection == id {
                                DispatchQueue.main.asyncAfter(deadline:.now() + (reduceMotion ? 0:0.21)) {
                                    guard selection == id, !busy else { return }
                                    withAnimation(reduceMotion ? nil:.easeOut(duration:0.16)) {
                                        reader.scrollTo("pinActions")
                                    }
                                }
                            }
                        },change:{ item,change in update(item,change,reader) },
                        restore:{ if let undo { update(undo,.restore,reader) } },
                        previous:{ extend(reader,backward:true) },
                        more:{ extend(reader,backward:false) })
                    .allowsHitTesting(!writing && !reloadNeeded)
                    .onPreferenceChange(PinVisibility.self) { visible in
                        firstVisible = visible.first
                        if visible.end && !busy && failure == nil { extend(reader,backward:false) }
                    }
                } else if busy {
                    ProgressView().frame(maxWidth:.infinity,minHeight:88)
                }
            }
            .interactiveDismissDisabled(writing)
            .onAppear { if page == nil { read(reader) } }
            .onDisappear { token = UUID(); undoTask?.cancel() }
        }
    }

    private func extend(_ reader: ScrollViewProxy, backward: Bool) {
        guard let page, !busy else { return }
        let offset = backward ? max(0,page.index-12):page.index
        if !backward && page.index*2+page.items.count >= page.total { return }
        let count = limit + (backward ? 2*(page.index-offset):24)
        read(reader,index:offset,length:count,anchor:backward ? page.items.dropFirst().first?.id:nil)
    }

    private func read(_ reader: ScrollViewProxy,index:Int? = nil,length:Int? = nil,anchor:UUID? = nil) {
        guard screen.owner.runtime.hasConsent, !busy else { return }
        let key = UUID(), active = screen.owner.recording.protectedID
        let offset = index ?? page?.index ?? max(0,start-5), size = length ?? limit
        let initial = page == nil
        token = key
        busy = true
        screen.owner.recording.access({ db in
            let fresh = try db.pins(page:offset,excluding:active,neighbours:size)
            return (fresh,try db.pinPreviews(fresh))
        }) { [weak screen] result in
            guard let screen, token == key, screen.owner.runtime.hasConsent else { return }
            busy = false
            switch result {
            case .failure(let error):
                failure = t("archive_pins_load")+" · "+error.localizedDescription
                reloadNeeded = true
                locate("pinError",reader,animated:true)
            case .success(let (fresh,marks)):
                failure = nil
                reloadNeeded = false
                if let page, undo != nil && undoIndex > 0 {
                    undoIndex = min(fresh.items.count,max(1,undoIndex+2*(page.index-fresh.index)))
                }
                page = fresh
                if let selection, !fresh.items.contains(where:{ $0.id == selection }) { self.selection = nil }
                previews = marks
                limit = size
                if let anchor { locate(anchor,reader,animated:false) }
                else if initial && start>0 && fresh.items.count>1 {
                    locate(fresh.items[min(fresh.items.count-1,1+max(0,start-fresh.index)*2)].id,reader,animated:false)
                }
            }
        }
    }

    private func locate<ID: Hashable>(_ id: ID,_ reader: ScrollViewProxy,animated:Bool) {
        let key = token
        DispatchQueue.main.async {
            guard token == key else { return }
            withAnimation(!animated || reduceMotion ? nil:.easeOut(duration:0.24)) {
                reader.scrollTo(id,anchor:.top)
            }
        }
    }

    private func update(_ item: Item,_ change: Archive.PinChange,_ reader: ScrollViewProxy) {
        guard let page, !busy, !reloadNeeded, screen.owner.runtime.hasConsent else { return }
        guard change == .restore ? undo?.id == item.id : selection == item.id else { return }
        let key = UUID(), active = screen.owner.recording.protectedID
        token = key
        busy = true
        writing = true
        failure = nil
        let original = page.items.firstIndex { $0.id == item.id } ?? undoIndex
        let shortMove = firstVisible && original < 8 && page.index == 0
        let offset = change == .promote ? 0 : page.index
        let size = change == .promote && !shortMove ? 24:limit
        let archive = screen.owner.recording
        archive.access({ db in
            try db.changePin(item,change,protecting:active)
            // A read failure after COMMIT must never resubmit the write.
            return Result { () -> (Archive.PinnedPage,[UUID:InspectorRecordingPreview]) in
                let fresh = try db.pins(page:offset,excluding:active,neighbours:size)
                return (fresh,try db.pinPreviews(fresh))
            }
        }) { [weak screen] result in
            guard let screen, screen.owner.runtime.hasConsent else { return }
            if case .success = result {
                if change == .promote { promoted() }
                archive.libraryChanged()
            }
            guard token == key else { return }
            busy = false
            writing = false
            switch result {
            case .failure(let error):
                failure = t("archive_pin_change")+" · "+error.localizedDescription
                locate("pinError",reader,animated:true)
            case .success(let readback):
                undoTask?.cancel()
                guard case .success(let (fresh,marks)) = readback else {
                    if case .failure(let error) = readback { failure = t("archive_pins_load")+" · "+error.localizedDescription }
                    selection = nil
                    self.page = nil
                    undo = nil
                    reloadNeeded = true
                    return
                }
                let move = change == .promote
                lifted = move ? item.id:nil
                withAnimation(reduceMotion || (move && !shortMove) ? nil:.easeInOut(duration:move ? 0.39:0.23)) {
                    self.page = fresh
                    previews = marks
                    selection = nil
                    limit = size
                    undo = change == .unpin ? item:nil
                    undoIndex = min(original,fresh.items.count)
                }
                if move {
                    if !shortMove { locate("pinFirst",reader,animated:false) }
                    UIAccessibility.post(notification:.announcement,argument:t("archive_moved"))
                    DispatchQueue.main.asyncAfter(deadline:.now()+0.43) {
                        if lifted == item.id { withAnimation(reduceMotion ? nil:.easeOut(duration:0.14)) { lifted = nil } }
                    }
                } else if change == .unpin {
                    UIAccessibility.post(notification:.announcement,argument:t("archive_unlinked"))
                    undoTask = Task { @MainActor in
                        try? await Task.sleep(nanoseconds:UIAccessibility.isVoiceOverRunning ? 18_000_000_000:9_000_000_000)
                        guard !Task.isCancelled else { return }
                        withAnimation(reduceMotion ? nil:.easeOut(duration:0.18)) { undo = nil }
                    }
                }
            }
        }
    }
}

private struct PinVisibility: PreferenceKey, Equatable {
    var first = false
    var end = false
    static var defaultValue: Self { .init() }
    static func reduce(value: inout Self,nextValue: () -> Self) {
        let more = nextValue()
        value.first = value.first || more.first
        value.end = value.end || more.end
    }
}

/// A single identity-preserving stack lets the promoted row travel across the section boundary.
@MainActor struct InspectorPinList: View {
    typealias Archive = InspectorRecordingArchive
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let page: Archive.PinnedPage
    let previews: [UUID:InspectorRecordingPreview]
    let selection: UUID?
    let lifted: UUID?
    let undoIndex: Int?
    let select: (UUID) -> Void
    let change: (Archive.Item,Archive.PinChange) -> Void
    let restore: () -> Void
    let previous: () -> Void
    let more: () -> Void
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    // The section divider stays in place when two entries cross it.
    private enum Row: Hashable {
        case divider, entry(UUID)
    }
    private struct Line: Identifiable {
        let id: Row
        let index: Int?
    }

    private var rows: [Line] {
        var lines = page.items.enumerated().map { Line(id:.entry($0.element.id),index:$0.offset) }
        if lines.count > 1 { lines.insert(Line(id:.divider,index:nil),at:1) }
        return lines
    }

    var body: some View {
        VStack(alignment:.leading,spacing:0) {
            if page.items.isEmpty {
                Text(t("archive_no_pins")).font(UI.font(15)).foregroundColor(UI.color(.pvSub))
                    .frame(minHeight:56).fixedSize(horizontal:false,vertical:true)
            } else {
                heading(t("archive_first")).id("pinFirst")
            }
            ForEach(rows) { row in
                if let index = row.index {
                    itemRow(page.items[index],index:index)
                } else {
                    heading(t("archive_other_pins"),count:page.total-1).padding(.top,10)
                    if page.index>0 { loadButton("archive_pins_before",previous) }
                }
            }
            if undoIndex == page.items.count { undo }
            if selection == nil && !page.items.isEmpty && page.items.count+page.index*2 == page.total {
                Text(t("archive_pin_hint")).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
                    .fixedSize(horizontal:false,vertical:true)
                    .padding(.horizontal,6).frame(maxWidth:.infinity,minHeight:66,alignment:.leading)
                    .transition(reduceMotion ? .identity:.asymmetric(
                        insertion:.opacity.animation(.easeOut(duration:0.14).delay(0.2)),removal:.identity))
            }
            if page.items.count+page.index*2 < page.total {
                loadButton("archive_pins_after",more)
                    .background(GeometryReader { geometry in
                        Color.clear.preference(key:PinVisibility.self,value:.init(
                            end:geometry.frame(in:.global).minY < UIScreen.main.bounds.height+128))
                    })
            }
        }
    }

    private func itemRow(_ item: Archive.Item,index: Int) -> some View {
        let first = index == 0
        let selected = selection == item.id
        return VStack(spacing:0) {
            if undoIndex == index { undo }
            if index>1 { UI.separator(inset:0).padding(.horizontal,10) }
            entry(item,index:index,first:first,selected:selected)
                .background {
                    if first {
                        GeometryReader { geometry in
                            Color.clear.preference(key:PinVisibility.self,value:.init(
                                first:geometry.frame(in:.named("inspectorSheetViewport")).minY >= -2))
                        }
                    }
                }
            if selected {
                actions(item,first:first).id("pinActions")
                    .transition(reduceMotion ? .identity:.opacity.animation(.easeOut(duration:0.12)))
            }
        }
        .id(item.id).zIndex(lifted == item.id ? 2:0)
    }

    private func heading(_ title: String,count: Int? = nil) -> some View {
        HStack(spacing:10) {
            Text(title).font(UI.font(13,.semibold))
            Rectangle().fill(UI.color(.pvSub).opacity(0.18)).frame(height:1)
            if let count { Text(String(count)).font(UI.font(13,.semibold)).monospacedDigit() }
        }.foregroundColor(count == nil ? UI.color(.pvEtch):UI.color(.pvSub))
            .frame(minHeight:34).accessibilityAddTraits(.isHeader)
    }

    private func entry(_ item: Archive.Item,index:Int,first:Bool,selected:Bool) -> some View {
        let raised = lifted == item.id
        let accent = UI.color(.pvEtch)
        let shape = RoundedRectangle(cornerRadius:16,style:.continuous)
        return Button { select(item.id) } label: {
            HStack(spacing:6) {
                InspectorPinSummary(t:t,item:item,preview:previews[item.id])
                if first {
                    InspectorPinSymbol(t:t).transition(reduceMotion ? .identity:.asymmetric(
                        insertion:.opacity.animation(.easeOut(duration:0.12).delay(0.23)),removal:.identity))
                }
                Image(systemName:selected ? "chevron.up":"ellipsis")
                    .font(.system(size:selected ? 13:16,weight:.semibold)).frame(width:26,height:30)
                    .foregroundColor(selected ? accent:UI.color(.pvSub))
            }.padding(.horizontal,10).padding(.vertical,9).frame(minHeight:66)
                .contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle(fillsSheet:false)).clipShape(shape)
            .background {
                shape.fill(UI.color(.pvSurface))
                    .overlay(shape.fill(LinearGradient(colors:[accent.opacity(first ? 0.14:0),
                         UI.color(.themed(0x557D77,0x6ECBB8)).opacity(first ? 0.08:0)],
                         startPoint:.trailing,endPoint:.leading)))
                    .overlay(shape.fill(accent.opacity(selected ? 0.09:0)))
                    .overlay(shape.strokeBorder(accent.opacity(first || selected ? 0.23:0),lineWidth:0.8))
                    .shadow(color:.black.opacity(raised ? (scheme == .dark ? 0.28:0.12):0),radius:8,y:3)
            }
            .accessibilityIdentifier("puntivia.pinOptions."+String(index))
            .accessibilityAddTraits(selected ? .isSelected:[])
    }

    private func actions(_ item: Archive.Item,first: Bool) -> some View {
        HStack(spacing:8) {
            if !first { action("archive_move_first","pinPromote",primary:true) { change(item,.promote) } }
            action("archive_unpin","pinRemove") { change(item,.unpin) }
        }.padding(.top,8).padding(.bottom,10)
    }

    private func action(_ key:String,_ id:String,primary:Bool=false,_ run:@escaping () -> Void) -> some View {
        Button(action:run) {
            Text(t(key)).font(UI.font(15,.semibold))
                .fixedSize(horizontal:false,vertical:true).padding(.horizontal,8).padding(.vertical,7)
                .frame(maxWidth:.infinity,minHeight:48)
                .modifier(InspectorButtonSurface(primary:primary,elevation:.navigation))
        }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia."+id)
    }

    private var undo: some View {
        HStack(spacing:8) {
            Text(t("archive_unlinked")).font(UI.font(14)).foregroundColor(UI.color(.pvInk))
                .frame(maxWidth:.infinity,alignment:.leading).fixedSize(horizontal:false,vertical:true)
            Button(action:restore) {
                Text(t("archive_undo")).font(UI.font(14,.semibold)).padding(.horizontal,14)
                    .frame(minHeight:44).modifier(InspectorButtonSurface(elevation:.onFace))
            }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.pinUndo")
        }.padding(10).background(UI.color(.pvEtch).opacity(0.08),in:RoundedRectangle(cornerRadius:14))
            .padding(.vertical,4)
    }

    private func loadButton(_ key:String,_ run:@escaping () -> Void) -> some View {
        Button(action:run) {
            Text(t(key)).font(UI.font(14,.medium)).frame(maxWidth:.infinity,minHeight:48)
        }.buttonStyle(InspectorPressStyle())
    }
}
