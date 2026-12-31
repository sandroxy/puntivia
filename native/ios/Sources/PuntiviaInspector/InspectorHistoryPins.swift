import SwiftUI

@MainActor struct InspectorPinSymbol: View {
    let t: InspectorText
    var body: some View {
        Image(systemName:"pin.fill").font(.system(size:14,weight:.medium))
            .rotationEffect(.degrees(30)).foregroundColor(Color(uiColor:.pvEtch))
            .accessibilityLabel(t("archive_pinned"))
    }
}

/// Completed recordings and saved copies share a single action. Never pin the source request ID.
@MainActor struct InspectorArchivePin: View {
    typealias UI = InspectorToolComponents
    unowned let owner: PuntiviaInspectorController
    let t: InspectorText
    let id: UUID
    let recording: Bool
    @State private var value: Bool?
    @State private var busy = false
    @State private var failure: String?
    private var label: String { t(value == true ? "archive_unpin":"archive_pin") }

    var body: some View {
        VStack(spacing:4) {
            Button { update(value.map { !$0 }) } label: {
                HStack(spacing:8) {
                    if busy { ProgressView() }
                    else {
                        Image(systemName:failure != nil && value == nil ? "arrow.clockwise" :
                                value == true ? "pin.fill":"pin").font(.system(size:17,weight:.medium))
                            .rotationEffect(.degrees(value == nil ? 0 : 30))
                    }
                    if recording { Text(label).font(UI.font(15,.semibold)) }
                }.frame(minWidth:44,maxWidth:recording ? .infinity:44,minHeight:recording ? 48:44)
                    .modifier(InspectorButtonSurface(primary:!recording && value == true,elevation:.navigation))
            }.buttonStyle(InspectorPressStyle()).disabled(busy)
                .accessibilityLabel(label).accessibilityAddTraits(value == true ? .isSelected : [])
                .accessibilityIdentifier("puntivia.archivePin")
            if let failure {
                Text(failure).font(UI.font(12)).foregroundColor(UI.color(.pvBad))
                    .fixedSize(horizontal:false,vertical:true)
            }
        }.onAppear { update(nil) }
    }

    private func update(_ target: Bool?) {
        guard !busy, owner.runtime.hasConsent else { return }
        let archive = owner.recording, active = archive.protectedID
        let key = id, track = recording
        busy = true
        archive.access({ db in
            if let target {
                try db.setPin(key,recording:track,pinned:target,protecting:active)
                return target
            }
            return try db.pinned(key,recording:track)
        }) { [weak owner] result in
            guard let owner, owner.runtime.hasConsent else { return }
            busy = false
            switch result {
            case .success(let pinned):
                failure = nil
                value = pinned
                if target != nil {
                    archive.libraryChanged()
                    UIAccessibility.post(notification:.announcement,argument:t(pinned ? "archive_pinned":"archive_unlinked"))
                }
            case .failure(let error): failure = error.localizedDescription
            }
        }
    }
}

@MainActor struct InspectorHistoryPins: View {
    typealias Archive = InspectorRecordingArchive
    unowned let screen: InspectorToolsScreen
    @ObservedObject var recording: InspectorRecording
    @State private var page: Archive.PinnedPage?
    @State private var previews = [UUID:InspectorRecordingPreview]()
    @State private var token = UUID()
    @State private var expanded = false
    @State private var opening: UUID?
    @State private var failure: String?
    @State private var loading = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(spacing:0) {
            if let page, !page.items.isEmpty {
                InspectorPinnedStrip(t:screen.t,page:page,previews:previews,expanded:expanded,
                    opening:opening,loading:loading,open:open,toggle:toggle,jump:{ load($0) })
                    .padding(.bottom,12)
            }
            if let failure {
                Button { load(page?.index ?? 0) } label: {
                    Label(failure,systemImage:"arrow.clockwise")
                        .font(InspectorToolComponents.font(13)).foregroundColor(Color(uiColor:.pvBad))
                        .frame(minHeight:44)
                }.buttonStyle(InspectorPressStyle())
            }
        }
        .onAppear { load(page?.index ?? 0) }
        .onChange(of:recording.revision) { _ in load(page?.index ?? 0) }
        .onDisappear { token = UUID(); opening = nil; loading = false }
    }

    private func toggle() {
        guard !loading, opening == nil else { return }
        withAnimation(reduceMotion ? nil:.easeInOut(duration:expanded ? 0.20:0.32)) { expanded.toggle() }
        if !expanded, page?.index != 0 { load(0) }
    }

    private func load(_ index: Int) {
        guard screen.owner.runtime.hasConsent, opening == nil else { return }
        let key = UUID(), active = recording.protectedID
        token = key
        loading = true
        recording.access({ db -> (Archive.PinnedPage,[UUID:InspectorRecordingPreview]) in
            let result = try db.pins(page:index,excluding:active)
            var marks = [UUID:InspectorRecordingPreview]()
            for item in result.items where item.saved == nil {
                marks[item.id] = try db.cachedPreview(item)
            }
            return (result,marks)
        }) { [weak screen] result in
            guard let screen, key == token, screen.owner.runtime.hasConsent else { return }
            loading = false
            switch result {
            case .success(let (fresh,marks)):
                page = fresh
                previews = marks
                if fresh.total < 2 { expanded = false }
                failure = nil
            case .failure(let error): failure = error.localizedDescription
            }
        }
    }

    private func open(_ item: Archive.Item) {
        guard opening == nil, !loading, screen.owner.runtime.hasConsent else { return }
        let key = UUID()
        token = key
        opening = item.id
        screen.openArchive(item,valid:{ token == key }) { error in
            opening = nil
            failure = error?.localizedDescription
        }
    }
}

/// Each touch-up can reverse an in-flight disclosure. A native button delivers both rapid taps
/// even when its parent scroll view is changing height.
@MainActor private struct InspectorPinDisclosure: UIViewRepresentable {
    let t: InspectorText
    let total: Int
    let expanded: Bool
    let toggle: () -> Void

    final class Control: UIButton {
        let count = UILabel()
        let arrow = UIImageView(image:UIImage(systemName:"chevron.down",
            withConfiguration:UIImage.SymbolConfiguration(pointSize:10,weight:.bold)))
        var action: (() -> Void)?
        var unfolded = false

        override init(frame: CGRect) {
            super.init(frame:frame)
            let pin = UIImageView(image:UIImage(systemName:"pin.fill",
                withConfiguration:UIImage.SymbolConfiguration(pointSize:14,weight:.medium)))
            pin.transform = CGAffineTransform(rotationAngle:.pi/6)
            count.font = InspectorStyle.text(14,.semibold)
            count.textColor = .pvEtch
            tintColor = .pvEtch
            backgroundColor = UIColor.pvEtch.withAlphaComponent(0.11)
            let symbols = UIStackView(arrangedSubviews:[pin,count,arrow])
            symbols.isUserInteractionEnabled = false
            symbols.axis = .horizontal
            symbols.alignment = .center
            symbols.spacing = 5
            symbols.translatesAutoresizingMaskIntoConstraints = false
            addSubview(symbols)
            NSLayoutConstraint.activate([
                symbols.centerXAnchor.constraint(equalTo:centerXAnchor),
                symbols.centerYAnchor.constraint(equalTo:centerYAnchor)
            ])
            isAccessibilityElement = true
            accessibilityIdentifier = "puntivia.historyPinExpand"
            addTarget(self,action:#selector(activate),for:.touchUpInside)
        }
        @available(*,unavailable) required init?(coder: NSCoder) { fatalError() }

        @objc private func activate() { action?() }

        override var intrinsicContentSize: CGSize {
            CGSize(width:ceil(count.intrinsicContentSize.width)+56,height:44)
        }
        override var isHighlighted: Bool {
            didSet { backgroundColor = UIColor.pvEtch.withAlphaComponent(isHighlighted ? 0.23 : 0.11) }
        }
        override func layoutSubviews() {
            super.layoutSubviews()
            layer.cornerRadius = bounds.height/2
        }
    }

    func makeUIView(context: Context) -> Control { Control(frame:.zero) }

    func updateUIView(_ button: Control,context: Context) {
        button.action = toggle
        if button.count.text != String(total) {
            button.count.text = String(total)
            button.invalidateIntrinsicContentSize()
        }
        button.accessibilityLabel = t(expanded ? "archive_pins_hide":"archive_pins_show")
        button.accessibilityValue = String(format:t("archive_pin_count"),total)
        guard button.unfolded != expanded else { return }
        button.unfolded = expanded
        let angle: CGFloat = expanded ? .pi : 0
        UIView.animate(withDuration:context.transaction.animation == nil ? 0:0.2,delay:0,
                       options:[.beginFromCurrentState,.allowUserInteraction]) {
            button.arrow.transform = CGAffineTransform(rotationAngle:angle)
        }
    }
}

/// The first archive stays under the finger. The remaining leaves unfold above the live summary.
@MainActor struct InspectorPinnedStrip: View {
    typealias UI = InspectorToolComponents
    typealias Item = InspectorRecordingArchive.Item
    let t: InspectorText
    let page: InspectorRecordingArchive.PinnedPage
    let previews: [UUID:InspectorRecordingPreview]
    let expanded: Bool
    var opening: UUID?
    var loading = false
    let open: (Item) -> Void
    let toggle: () -> Void
    let jump: (Int) -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let shape = RoundedRectangle(cornerRadius:16,style:.continuous)
        VStack(spacing:0) {
            if let first = page.items.first {
                HStack(spacing:0) {
                    row(first,index:0)
                    if page.total > 1 {
                        InspectorPinDisclosure(t:t,total:page.total,expanded:expanded,toggle:toggle).fixedSize()
                    }
                }.padding(.trailing,page.total > 1 ? 9:0).zIndex(1)
            }
            if expanded {
                ForEach(Array(page.items.dropFirst().enumerated()),id:\.element.id) { i,item in
                    VStack(spacing:0) {
                        UI.separator(inset:0).padding(.horizontal,14)
                        row(item,index:i+1)
                    }.transition(reduceMotion ? .identity :
                        .asymmetric(insertion:.offset(y:-12).combined(with:.opacity)
                            .animation(.easeOut(duration:0.22).delay(Double(i)*0.06+0.04)),removal:.opacity))
                }
                if page.pages > 1 {
                    InspectorPagination(t:t,page:page.index,pages:page.pages,loading:loading,id:"pins",jump:jump)
                        .padding(.horizontal,10)
                }
            }
        }.background(shape.fill(LinearGradient(colors:[Color(uiColor:.themed(0xF6F1E4,0x39382F)),
            Color(uiColor:.themed(0xEFF3EA,0x213234))],startPoint:.trailing,endPoint:.leading)))
            .overlay(shape.strokeBorder(UI.color(.pvEtch).opacity(0.22),lineWidth:0.8).allowsHitTesting(false))
            .clipShape(shape).accessibilityElement(children:.contain)
            .accessibilityIdentifier("puntivia.historyPins")
    }

    private func row(_ item: Item,index: Int) -> some View {
        let summary = item.saved
        let title = item.name ?? summary?.caption(t) ?? t("archive_recordings")
        let preview = previews[item.id]
        let solo = page.total == 1
        return Button { open(item) } label: {
            HStack(spacing:9) {
                Group {
                    if let summary {
                        if summary.marks != nil && summary.count > 0 {
                            ArchiveMark(summary:summary,t:t).frame(width:80,height:72).scaleEffect(0.60)
                        } else { ArchiveMark(summary:summary,t:t,compact:true) }
                    } else if let preview {
                        InspectorRecordingMarks(preview:preview)
                    } else { Image(systemName:"clock.arrow.circlepath").font(.system(size:19)).foregroundColor(UI.color(.pvSub)) }
                }.frame(width:48,height:44).accessibilityHidden(true)
                VStack(alignment:.leading,spacing:4) {
                    Text(title).font(UI.font(16,.semibold)).foregroundColor(UI.color(.pvInk))
                        .lineLimit(2).fixedSize(horizontal:false,vertical:true)
                    metadata(item,preview).font(UI.font(12,.medium)).monospacedDigit()
                        .foregroundColor(UI.color(.pvSub)).fixedSize(horizontal:false,vertical:true)
                }.frame(maxWidth:.infinity,alignment:.leading)
                if opening == item.id { ProgressView() }
                else if solo { InspectorPinSymbol(t:t).padding(.horizontal,9) }
                else if index > 0 { Image(systemName:"chevron.right").font(.system(size:12,weight:.medium))
                    .foregroundColor(UI.color(.pvSub)).padding(.trailing,8) }
            }.multilineTextAlignment(.leading).padding(.vertical,8).padding(.horizontal,10)
                .frame(minHeight:64).contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.historyPin."+String(index))
    }

    @ViewBuilder private func metadata(_ item: Item,_ preview: InspectorRecordingPreview?) -> some View {
        let date = InspectorHistoryActivity.date(item.started,"MM/dd HH:mm:ss")
        if let extra = detail(item,preview) { pair(date,extra) }
        else { Text(date) }
        if let stamp = snapshotStamp(item) {
            pair(t("archive_time"),stamp).foregroundColor(UI.color(.pvEtch))
        }
    }

    @ViewBuilder private func pair(_ title: String,_ value: String) -> some View {
        if #available(iOS 16,*) {
            ViewThatFits(in:.horizontal) {
                Text(title+" · "+value).fixedSize()
                VStack(alignment:.leading,spacing:2) { Text(title); Text(value) }
            }
        } else {
            Text(title+"  "+value)
        }
    }

    private func snapshotStamp(_ item: Item) -> String? {
        guard let s = item.saved, s.request else { return nil }
        let peers = page.items.filter {
            $0.id != item.id && $0.started == item.started && $0.saved?.request == true && $0.saved?.count == s.count
        }
        guard !peers.isEmpty else { return nil }
        let precise = peers.contains { $0.updated != item.updated && $0.updated/1000 == item.updated/1000 }
        let sameDay = InspectorHistoryActivity.midnight(item.started) == InspectorHistoryActivity.midnight(item.updated)
        return InspectorHistoryActivity.date(item.updated,(sameDay ? "":"MM/dd ")+(precise ? "HH:mm:ss.SSS":"HH:mm:ss"))
    }

    private func detail(_ item: Item,_ preview: InspectorRecordingPreview?) -> String? {
        if let s = item.saved {
            return s.request ? String(format:t(s.count == 1 ? "archive_one_count":"archive_count"),s.count)
                             : t("archive_receipt")
        }
        if let distance = preview?.distance { return t.distance(distance) }
        return item.name == nil ? nil:t("archive_recordings")
    }
}
