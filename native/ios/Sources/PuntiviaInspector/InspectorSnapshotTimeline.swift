import SwiftUI

/// Preserve actual receipt positions within each preview bin, including clock reversals.
struct InspectorSnapshotTimeline: Identifiable {
    let item: InspectorRecordingArchive.Item
    var id: UUID { item.id }
    let start, end: Int64
    let last: Int64?
    struct Tick {
        var time: Int64 = 0
        var bin = InspectorRequestEvidence.Bin()
    }
    let bins: [Tick]

    init(_ item: InspectorRecordingArchive.Item, _ reports: [InspectorRequestEvidence.Receipt], from: Int64, until: Int64) {
        self.item = item
        start = from
        end = until
        last = reports.last?.time
        var ticks = [Tick](repeating:Tick(),count:80)
        for report in reports {
            let i = min(ticks.count-1,Int(CGFloat(ticks.count)*Self.fraction(report.time,from,until)))
            ticks[i].time = report.time
            ticks[i].bin.add(report.kind)
        }
        bins = ticks
    }

    static func fraction(_ time: Int64, _ from: Int64, _ until: Int64) -> CGFloat {
        until > from ? (Double(time)-Double(from))/(Double(until)-Double(from)) : 0.5
    }
}

@MainActor struct InspectorSnapshotList: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let rows: [InspectorSnapshotTimeline]
    let current: UUID?
    let open: (InspectorRecordingArchive.Item) -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private var text: InspectorHistoryText { .init(t:t) }

    var body: some View {
        if let start = rows.map(\.start).min(), let end = rows.map(\.end).max() {
            VStack(alignment:.leading,spacing:0) {
                if end > start {
                    HStack {
                        Text(clock(start,base:end))
                        Spacer(minLength:8)
                        Text(clock(end,base:start))
                    }.font(UI.font(11,.medium)).monospacedDigit().foregroundColor(UI.color(.pvSub)).padding(.horizontal,6)
                }
                ForEach(Array(rows.enumerated()),id:\.element.id) { index,row in
                    Group {
                        if current == row.id {
                            content(row,here:true,from:start,until:end)
                                .accessibilityElement(children:.combine).accessibilityAddTraits(.isSelected)
                        } else {
                            Button { open(row.item) } label: {
                                content(row,here:false,from:start,until:end)
                            }.buttonStyle(InspectorRowStyle())
                                .accessibilityIdentifier("puntivia.snapshot."+row.id.uuidString)
                        }
                    }.transition(reduceMotion ? .identity : .opacity.combined(with:.offset(y:-12))
                        .animation(.easeOut(duration:0.23).delay(Double(index)*0.045)))
                    UI.separator(inset:0)
                }
            }.padding(.bottom,12)
        }
    }

    private func clock(_ value: Int64, base: Int64) -> String {
        let day = text.date(value)
        let other = text.date(base)
        let prefix = day == other ? "" : (day.prefix(4) == other.prefix(4) ? String(day.suffix(5)) : day)+" "
        let precise = value/1000 == base/1000 || rows.contains { row in
            [row.last,row.item.updated].compactMap { $0 }.contains { $0 != value && $0/1000 == value/1000 }
        }
        return prefix+text.readingTime(value,precise:precise)
    }

    @ViewBuilder private func content(_ row: InspectorSnapshotTimeline, here: Bool, from: Int64, until: Int64) -> some View {
        if let s = row.item.saved {
            VStack(alignment:.leading,spacing:4) {
                HStack(spacing:8) {
                    Text(row.item.name ?? s.caption(t)).font(UI.font(15,.semibold))
                        .foregroundColor(UI.color(.pvInk)).lineLimit(2).frame(maxWidth:.infinity,alignment:.leading)
                    if !here && row.item.pinned { InspectorPinSymbol(t:t) }
                    Text(String(format:t(s.count == 1 ? "archive_one_count":"archive_count"),s.count))
                        .font(UI.font(13,.semibold)).monospacedDigit().layoutPriority(1)
                        .foregroundColor(UI.color(.pvEtch))
                    if !here { Image(systemName:"chevron.right").font(.system(size:12)).foregroundColor(UI.color(.pvSub)) }
                }
                if row.last != nil {
                    plot(row,from:from,until:until).frame(height:32).accessibilityHidden(true)
                }
                let last = row.last.map { t("archive_last")+"  "+clock($0,base:from) }
                let available = last ?? t(s.total == 0 ? "archive_no_reports":"archive_no_details")
                let stored = t("archive_time")+"  "+clock(row.item.updated,base:from)
                if #available(iOS 16, *) {
                    ViewThatFits(in:.horizontal) {
                        HStack(spacing:10) {
                            Text(available).fixedSize()
                            Spacer(minLength:0)
                            Text(stored).fixedSize()
                        }
                        VStack(alignment:.leading,spacing:4) { Text(available); Text(stored) }
                    }
                } else { Text(available); Text(stored) }
                if s.incomplete, let total = s.total {
                    Text(String(format:t("archive_retained"),s.count,total)).foregroundColor(UI.color(.pvBad))
                }
                if here { Text(t("archive_current")).foregroundColor(UI.color(.pvEtch)) }
            }.font(UI.font(12)).foregroundColor(UI.color(.pvSub)).monospacedDigit()
                .multilineTextAlignment(.leading).padding(.vertical,12).contentShape(Rectangle())
        }
    }

    private func plot(_ row: InspectorSnapshotTimeline, from: Int64, until: Int64) -> some View {
        Canvas { ctx,size in
            guard let last = row.last else { return }
            let y = size.height/2, width = max(1,size.width-12)
            func x(_ ms: Int64) -> CGFloat { 6+width*InspectorSnapshotTimeline.fraction(ms,from,until) }
            let end = x(last)
            ctx.fill(Path(CGRect(x:6,y:y-0.5,width:width,height:1)),with:.color(UI.color(.pvLine)))
            for i in 0...8 {
                ctx.fill(Path(CGRect(x:5.5+width*CGFloat(i)/8,y:y-3,width:1,height:6)),with:.color(UI.color(.pvLine)))
            }
            for tick in row.bins where tick.bin.count > 0 {
                let ms = tick.time
                for (n,side,ink) in [(tick.bin.used,-1.0,RequestSignal.used),(tick.bin.skipped,1.0,RequestSignal.skipped)] where n > 0 {
                    let h = min(y-1,3+3*log2(CGFloat(n)+1))
                    let box = CGRect(x:x(ms)-1.45,y:side < 0 ? y-h : y,width:2.9,height:h)
                    ctx.fill(Path(roundedRect:box,cornerRadius:1.2),with:.linearGradient(
                        .init(colors:[ink.opacity(0.38),ink]),startPoint:.init(x:x(ms),y:y),
                        endPoint:.init(x:x(ms),y:y+side*h)))
                }
                if tick.bin.errors > 0 {
                    ctx.fill(Path(ellipseIn:.init(x:x(ms)-1.8,y:y-1.8,width:3.6,height:3.6)),with:.color(RequestSignal.error))
                }
            }
            let tip = CGPoint(x:end,y:y), ink = UI.color(.pvEtch)
            ctx.fill(Path(ellipseIn:CGRect(x:end-14,y:y-14,width:28,height:28)),with:
                .radialGradient(.init(colors:[ink.opacity(0.31),.clear]),center:tip,startRadius:1,endRadius:14))
            ctx.fill(Path(CGRect(x:end-0.65,y:2,width:1.3,height:size.height-4)),with:.color(ink))
            ctx.fill(Path(ellipseIn:CGRect(x:end-3.5,y:y-3.5,width:7,height:7)),with:.color(ink))
            ctx.fill(Path(ellipseIn:CGRect(x:end-1.6,y:y-1.6,width:3.2,height:3.2)),with:.color(.white))
        }
    }
}
