import SwiftUI

/// The day rows and the expanded rail use elapsed local time, including short and long clock days.
@MainActor struct InspectorHistoryDates: View {
    typealias UI = InspectorToolComponents
    typealias Activity = InspectorHistoryActivity
    typealias Span = Activity.Span
    let t: InspectorText
    let activity: Activity
    @Binding var draft: InspectorHistoryFilter
    var journal = false
    @State private var extending = false
    @State private var editing: Bool?
    @State private var calendarBounds: Span?
    @State private var expanded: Activity.Strip?
    @Environment(\.accessibilityReduceMotion) private var reduced

    private var selected: Span? {
        guard let a = draft.from, let b = draft.until, a < b else { return nil }
        return Span(a,b)
    }
    private var filtered: Bool { draft.category != nil || draft.source != nil || draft.outcome != nil }

    var body: some View {
        VStack(alignment:.leading,spacing:0) {
            if let selected, let expanded {
                editor(selected,expanded)
            }
            HStack(spacing:0) {
                Text(t("history_dates_title")).font(UI.font(12,.semibold)).foregroundColor(UI.color(.pvSub))
                    .frame(width:108,alignment:.leading)
                axis(nil)
                Text(t(journal ? "journal_event_unit" : "history_day_reports")).font(UI.font(11,.medium)).foregroundColor(UI.color(.pvSub))
                    .lineLimit(1).minimumScaleFactor(0.75).frame(width:50,alignment:.trailing)
            }.padding(.top,12).padding(.bottom,3)
            ForEach(Array(activity.days.enumerated()), id:\.element.id) { index,day in
                dayRow(day,index)
            }
            Text(t(journal ? "journal_range_hint" : "history_dates_hint")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                .fixedSize(horizontal:false,vertical:true).padding(.vertical,10)
            if filtered {
                Text(t("history_dates_filtered")).font(UI.font(12,.medium)).foregroundColor(UI.color(.pvAccent))
                    .fixedSize(horizontal:false,vertical:true).padding(.bottom,10)
            }
            UI.rule
        }.onAppear {
            if let selected {
                let days = activity.days.filter { $0.bounds.until > selected.from && $0.bounds.from < selected.until }
                if let first = days.last, let last = days.first {
                    let range = Span(min(first.bounds.from,selected.from),max(last.bounds.until,selected.until))
                    calendarBounds = range
                    expanded = activity.strip(range.context(selected))
                }
            }
        }
    }

    private func counts(_ requests: Int,_ reports: Int) -> String {
        String(format:t(journal ? "journal_span" : "history_span_total"),requests,reports)
    }
    private func dayRow(_ day: Activity.Strip,_ index: Int) -> some View {
        let lo = day.bounds.from
        let active = selected.map { $0.until > lo && $0.from < day.bounds.until } ?? false
        let empty = day.requests+day.reports == 0
        let number = Activity.date(lo,"MM/dd")
        let weekday: String = {
            if index == 0 { return t("history_day_today") }
            if index == 1 { return t("history_day_yesterday") }
            let f = DateFormatter()
            f.locale = t.locale
            f.dateFormat = "EEE"
            return f.string(from: Date(timeIntervalSince1970:Double(lo)/1000))
        }()
        return Button { choose(day) } label: {
            HStack(spacing:0) {
                HStack(spacing:6) {
                    Text(number).font(UI.numericSerif(16)).monospacedDigit()
                    Text(weekday).font(UI.font(12,.medium))
                }.lineLimit(1).minimumScaleFactor(0.72).foregroundColor(UI.color(active ? .pvAccent : empty ? .pvSub : .pvInk))
                    .padding(.leading,6).padding(.trailing,4).frame(width:108,alignment:.leading)
                HistoryDaySignal(strip:day,selection:active ? selected : nil).frame(height:34).opacity(empty ? 0.48 : 1)
                Text(empty ? "—" : observationCountLabel(day.reports))
                    .font(UI.numericSerif(empty ? 12 : 16)).monospacedDigit().foregroundColor(UI.color(empty ? .pvSub : .pvInk))
                    .minimumScaleFactor(0.72).lineLimit(1).padding(.trailing,4).frame(width:50,alignment:.trailing)
            }.frame(minHeight:44)
                .background(UI.color(.pvAccent).opacity(active ? 0.09 : 0))
                .contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle())
            // Separate the selected and pressed surfaces without moving the rows or shrinking their hit areas.
            .mask(RoundedRectangle(cornerRadius:11).padding(.vertical,2))
            .accessibilityIdentifier("puntivia.historyDay.\(index)")
            .accessibilityLabel(number + " " + weekday).accessibilityValue(counts(day.requests,day.reports))
            .accessibilityAddTraits(active ? .isSelected : [])
    }

    private func apply(_ span: Span) {
        draft.range = nil
        draft.focus = nil
        draft.from = span.from
        draft.until = span.until
    }
    private func choose(_ day: Activity.Strip) {
        let bounds = day.bounds
        var next = bounds
        if let old = calendarBounds, let selected {
            next = bounds.selectingDay(previous:old,selection:selected,extend:extending)
        }
        withAnimation(reduced ? nil : .easeOut(duration:0.22)) {
            let days = extending ? next : bounds
            extending = false
            editing = nil
            calendarBounds = days
            expanded = activity.strip(days.context(next))
            apply(next)
        }
    }
    private func axis(_ span: Span?) -> some View {
        HStack(spacing:0) {
            let precise = span.map { $0.unit < Activity.minute } ?? false
            ForEach(precise ? [0,2,4] : [0,1,2,3,4],id:\.self) { index in
                if index > 0 { Spacer(minLength:0) }
                let label = span.map { range in
                    let mark = range.from + (range.until-range.from)*Int64(index)/4
                    if index > 0 && Activity.midnight(mark) == mark {
                        return index == 4 ? "24" : Activity.date(mark,"MM/dd")
                    }
                    if precise { return Activity.date(mark,"HH:mm:ss") }
                    return Activity.date(mark,"HH:mm").replacingOccurrences(of:":00",with:"")
                }
                Text(label ?? String(format:"%02d",index*6))
            }
        }.font(UI.font(11,.medium)).monospacedDigit().foregroundColor(UI.color(.pvSub))
            .lineLimit(1).minimumScaleFactor(0.7).padding(.horizontal,6)
    }

    private func editor(_ span: Span,_ strip: Activity.Strip) -> some View {
        let result = activity.count(span)
        let bounds = strip.bounds
        let unit = t(bounds.unit < Activity.minute ? "history_span_second" : "history_span_minute")
        let first = Activity.date(span.from,"MM/dd"), last = Activity.date(span.until-1,"MM/dd")
        return VStack(spacing:0) {
            HStack(spacing:4) {
                Text(first == last ? first : first + " – " + last).font(UI.numericSerif(18))
                    .monospacedDigit().lineLimit(1).minimumScaleFactor(0.72)
                Spacer(minLength:0)
                action("history_span_whole","historyFullDay") {
                    extending = false
                    editing = nil
                    if let calendarBounds {
                        expanded = activity.strip(calendarBounds)
                        apply(calendarBounds)
                    }
                }
                action("history_span_days","historyAcross",active:extending) {
                    editing = nil
                    extending.toggle()
                }
            }
            HStack(spacing:8) {
                endpoint(true,span)
                Image(systemName:"arrow.right").font(.system(size:13,weight:.medium)).foregroundColor(UI.color(.pvSub))
                endpoint(false,span)
            }
            if let editing {
                HStack(spacing:4) {
                    ForEach([-60,-1,1,60],id:\.self) { minutes in
                        let time = (editing ? span.from : span.until)+Int64(minutes)*bounds.unit
                        let label = (minutes > 0 ? "+" : "−") + String(abs(minutes))
                        Button { apply(span.adjust(left:editing,time:time,unit:bounds.unit)) } label: {
                            Text(label).font(UI.font(15,.semibold)).frame(maxWidth:.infinity,minHeight:44)
                                .contentShape(Rectangle())
                        }.buttonStyle(InspectorRowStyle()).foregroundColor(UI.color(.pvAccent))
                            .accessibilityLabel(label+" "+unit)
                            .accessibilityIdentifier("puntivia.historyShift.\(minutes)")
                            .disabled(time < bounds.from || time > bounds.until || (editing ? time >= span.until : time <= span.from))
                    }
                    Text(unit).font(UI.font(12))
                }
            }
            HistoryDaySignal(strip:strip,selection:span,change:apply)
                .frame(height:64).accessibilityIdentifier("puntivia.historyBrush")
            axis(bounds)
            Text(result.reports+result.requests > 0 ? counts(result.requests,result.reports)
                 : t(filtered ? "history_span_nomatch" : "history_span_empty"))
                .font(UI.font(14,.semibold)).foregroundColor(UI.color(.pvInk))
                .padding(.top,12).padding(.bottom,6).accessibilityIdentifier("puntivia.historySpanCount")
            if extending || span.from < activity.earliest {
                Text(t(extending ? "history_span_other" : "history_span_cut")).font(UI.font(12,.medium))
                    .foregroundColor(UI.color(.pvAccent)).fixedSize(horizontal:false,vertical:true)
            }
        }.padding(.horizontal,12).padding(.bottom,9)
            .background(RoundedRectangle(cornerRadius:17).fill(LinearGradient(colors:[
                HistoryDaySignal.ink.opacity(0.10), HistoryDaySignal.ink.opacity(0.035)
            ],startPoint:.topLeading,endPoint:.bottomTrailing)))
            .transition(.opacity.combined(with:.scale(scale:0.97,anchor:.top)))
    }
    private func action(_ key: String,_ id: String,active: Bool = false,perform: @escaping () -> Void) -> some View {
        Button(action:perform) {
            Text(t(key)).font(UI.font(13,.semibold)).foregroundColor(UI.color(.pvAccent))
                .padding(.horizontal,7).frame(minHeight:44)
                .background(RoundedRectangle(cornerRadius:10).fill(UI.color(.pvAccent).opacity(active ? 0.14 : 0)))
                .contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia."+id)
    }
    private func endpoint(_ left: Bool,_ span: Span) -> some View {
        let clock = span.clock(start:left)
        return Button {
            extending = false
            editing = editing == left ? nil : left
        } label: {
            HStack(spacing:6) {
                Text(t(left ? "history_span_from" : "history_span_until")).font(UI.font(12,.medium))
                Text(clock).font(UI.numericSerif(21)).monospacedDigit()
            }.lineLimit(1).minimumScaleFactor(0.72).padding(.horizontal,4)
                .frame(maxWidth:.infinity,minHeight:44)
                .foregroundColor(UI.color(editing == left ? .pvAccent : .pvInk))
                .background(RoundedRectangle(cornerRadius:10).fill(UI.color(.pvSurface).opacity(0.8)))
        }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier(left ? "puntivia.historyStart" : "puntivia.historyEnd")
    }
}

private struct HistoryDaySignal: View {
    typealias Span = InspectorHistoryActivity.Span
    let strip: InspectorHistoryActivity.Strip
    let selection: Span?
    var change: ((Span) -> Void)?
    @State private var left: Bool?
    static let ink = Color(uiColor:.themed(0x126b59,0x89dfc1))
    private let blue = Color(uiColor:.themed(0x2c6684,0x92caee))

    var body: some View {
        GeometryReader { g in
            let width = max(1,g.size.width-16)
            let bounds = strip.bounds
            let a = selection.map { CGFloat(bounds.fraction($0.from)) } ?? 0
            let b = selection.map { CGFloat(bounds.fraction($0.until)) } ?? 1
            Canvas { c,size in
                let y = size.height/2, w = width/CGFloat(strip.counts.count)
                func bar(_ x: CGFloat,_ top: CGFloat,_ width: CGFloat,_ height: CGFloat,_ color: Color,_ radius: CGFloat = 0) {
                    c.fill(Path(roundedRect:CGRect(x:8+x,y:y+top,width:width,height:height),cornerRadius:radius),with:.color(color))
                }
                if selection != nil {
                    let band = CGRect(x:8+a*width,y:3,width:max(1,(b-a)*width),height:size.height-6)
                    c.fill(Path(roundedRect:band,cornerRadius:5),with:.linearGradient(
                        .init(colors:[blue.opacity(0.03),blue.opacity(0.21),blue.opacity(0.03)]),
                        startPoint:CGPoint(x:0,y:3),endPoint:CGPoint(x:0,y:size.height-3)))
                }
                for i in 0...24 {
                    let h: CGFloat = i%6 == 0 ? 6 : 2
                    bar(CGFloat(i)*width/24-0.4,-h,0.8,2*h,Color(uiColor:.pvSub).opacity(0.30))
                }
                bar(0,-0.4,width,0.8,Color(uiColor:.pvLine))
                for i in strip.counts.indices {
                    let x = CGFloat(i)*w
                    let strength: Double = x+w < a*width || x > b*width ? 0.35 : 1
                    let center = x+w/2
                    if strip.active[i] {
                        bar(x,-1.7,w+0.4,3.4,blue.opacity(strength*0.65))
                        if (i == 0 || !strip.active[i-1]) && (i+1 == strip.active.count || !strip.active[i+1]) {
                            bar(center-2.4,-2.4,4.8,4.8,blue.opacity(strength*0.83),2.4)
                        }
                    }
                    let count = strip.counts[i]
                    if count > 0 {
                        let h = min(1,log2(CGFloat(count)+1)/8)
                        let high = (change == nil ? 9 : 21)*h+3
                        bar(x-w*0.35,-high-2,w*1.7,2*high+4,Self.ink.opacity(0.10*strength),2)
                        let thickness = max(1.5,w*0.8)
                        bar(center-thickness/2,-high,thickness,2*high,Self.ink.opacity(0.88*strength),1)
                        if (i == 0 || strip.counts[i-1] == 0) && (i+1 == strip.counts.count || strip.counts[i+1] == 0) {
                            bar(center-5.5,-5.5,11,11,Self.ink.opacity(strength*0.14),5.5)
                            bar(center-2.5,-2.5,5,5,Self.ink.opacity(strength),2.5)
                            bar(center-1,-1,2,2,Color(uiColor:.pvSurface).opacity(0.93),1)
                        }
                    }
                }
                if change != nil {
                    let gap = max(0,(12-(b-a)*width)/2)
                    for (x,offset) in [(a*width,-gap),(b*width,gap)] {
                        bar(x-5,-y+7,10,size.height-14,blue.opacity(0.14),5)
                        bar(x-1,-y+7,2,size.height-14,blue,1)
                        bar(x+offset-5,-6,10,12,blue,5)
                        bar(x+offset-1,-3,2,6,Color(uiColor:.pvSurface),1)
                    }
                }
            }.contentShape(Rectangle())
                .simultaneousGesture(DragGesture(minimumDistance:0).onChanged { value in
                    guard change != nil, abs(value.translation.height) <= abs(value.translation.width) else { return }
                    let start = value.startLocation.x-8
                    if left == nil { left = start < width*(a+b)/2 }
                    guard abs(value.translation.width)>3 else { return }
                    move(value.location.x,width)
                }.onEnded { value in
                    if abs(value.translation.height) <= max(3,abs(value.translation.width)) { move(value.location.x,width) }
                    left = nil
                },including:change == nil ? .none : .all)
        }
    }

    private func move(_ x: CGFloat,_ width: CGFloat) {
        guard let change, let selection, let left else { return }
        let bounds = strip.bounds
        let unit = bounds.snap
        let progress = max(0,min(1,(x-8)/width))
        let steps = (progress*CGFloat(bounds.until-bounds.from)/CGFloat(unit)).rounded()
        let next = selection.adjust(left:left,time:min(bounds.until,bounds.from+Int64(steps)*unit),unit:bounds.unit)
        if next != selection { change(next) }
    }
}
