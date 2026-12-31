import Foundation

/// Retained evidence for the date picker. No coordinates, event payloads or per-drag database reads.
struct InspectorHistoryActivity {
    static let minute: Int64 = 60_000
    static let bins = 144
    struct Span: Equatable {
        let from, until: Int64
        init(_ from: Int64, _ until: Int64) {
            precondition(from < until)
            self.from = from
            self.until = until
        }
        func fraction(_ time: Int64) -> Double { max(0,min(1,Double(time-from)/Double(until-from))) }
        // A one-second chart bin should still have two independently reachable edges.
        func context(_ selection: Self) -> Self {
            let duration = selection.until-selection.from
            let seconds: [Int64] = [2,5,10,15,30,60,120,300,600,900,1800,3600,7200,10800]
            guard let tick = seconds.first(where:{ $0*1000 >= duration }).map({ $0*1000 }) else { return self }
            let width = tick*4
            if duration > tick || width >= until-from { return self }
            let middle = selection.from+duration/2
            let start = max(from,min(until-width,Int64((Double(middle)/Double(tick)).rounded())*tick-width/2))
            return Self(start,start+width)
        }
        var unit: Int64 { until-from < 15*minute ? 1_000 : minute }
        var snap: Int64 { until-from > 6*3_600_000 ? 5*minute : unit }
        func adjust(left: Bool, time: Int64, unit: Int64) -> Self {
            let step = min(unit, until-from)
            return left ? Self(min(until-step,time),until) : Self(from,max(from+step,time))
        }
        func selectingDay(previous: Self, selection: Self, extend: Bool) -> Self {
            if extend { return Self(min(previous.from,from),max(previous.until,until)) }
            // Only transfer clock times between days with the same unambiguous clock.
            if from != previous.from, previous.until-previous.from == 86_400_000, until-from == 86_400_000 {
                return Self(from+(selection.from-previous.from),until-(previous.until-selection.until))
            }
            return self
        }
        func clock(start: Bool) -> String {
            let seconds = from % minute != 0 || until % minute != 0
            if !start && midnight(until) == until { return seconds ? "24:00:00" : "24:00" }
            return date(start ? from : until, seconds ? "HH:mm:ss" : "HH:mm")
        }
        var label: String {
            let start = date(from, "MM/dd"), end = date(until-1, "MM/dd")
            let whole = midnight(from) == from && midnight(until) == until
            if whole { return start == end ? start : start + " – " + end }
            return start + " " + clock(start:true) + " – " + (start == end ? "" : end + " ") + clock(start:false)
        }
    }

    static func date(_ instant: Int64, _ pattern: String) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier:"en_US_POSIX")
        formatter.dateFormat = pattern
        return formatter.string(from:Date(timeIntervalSince1970:Double(instant)/1000))
    }
    static func midnight(_ instant: Int64, calendar: Calendar = .current) -> Int64 {
        Int64(calendar.startOfDay(for:Date(timeIntervalSince1970:Double(instant)/1000)).timeIntervalSince1970 * 1000)
    }
    struct Strip: Identifiable {
        let bounds: Span
        var id: Int64 { bounds.from }
        var active = [Bool](repeating:false,count:bins)
        var counts = [Int](repeating:0,count:bins)
        var reports = 0, requests = 0
        func bin(_ time: Int64) -> Int { min(bins-1,Int(bounds.fraction(time)*Double(bins))) }
    }
    private var runs = [(start:Int64,last:Int64)?]()
    private var indices = [String:Int]()
    private var times = [Int64]()
    private var links = [[Int]]()
    private(set) var days = [Strip]()
    let captured, earliest: Int64
    private let byReport: Bool

    init(captured: Int64, age: Int64, byReport: Bool) {
        self.captured = captured
        earliest = captured-age
        self.byReport = byReport
    }
    mutating func request(_ r: InspectorHistoryRecord) {
        let start = r.receivedAtMs
        let last = r.fields["endedAtMs"].flatMap(Int64.init)
            ?? (r.fields["session"] == InspectorHistory.session ? captured : start)
        indices[r.id] = runs.count
        runs.append((start,max(start,last)))
    }
    mutating func service(_ run: InspectorServiceRun) {
        indices[run.id] = runs.count
        if let a = run.start, let b = run.stop, b > a { runs.append((a,b)) }
        else { runs.append(nil) }
    }
    mutating func receipt(_ time: Int64, requests: String?) {
        times.append(time)
        links.append(requests?.split(separator:"\n").compactMap { indices[String($0)] } ?? [])
    }
    mutating func finish(calendar: Calendar = .current) {
        let start = calendar.startOfDay(for:Date(timeIntervalSince1970:Double(captured)/1000))
        var day = calendar.date(byAdding:.day,value:1,to:start)!
        while Int64(day.timeIntervalSince1970*1000) > earliest {
            let until = day
            day = calendar.date(byAdding:.day,value:-1,to:day)!
            days.append(strip(Span(Int64(day.timeIntervalSince1970*1000),Int64(until.timeIntervalSince1970*1000))))
        }
        indices.removeAll()
    }
    private func lower(_ value: Int64) -> Int {
        var lo = 0, hi = times.count
        while lo < hi {
            let m = (lo+hi)/2
            if times[m] < value { lo = m+1 } else { hi = m }
        }
        return lo
    }
    func count(_ span: Span) -> (requests: Int, reports: Int) {
        var none: Strip?
        return inspect(span,out:&none)
    }
    func strip(_ bounds: Span) -> Strip {
        var out: Strip? = Strip(bounds:bounds)
        let count = inspect(bounds,out:&out)
        out?.requests = count.requests
        out?.reports = count.reports
        return out!
    }
    private func inspect(_ span: Span, out: inout Strip?) -> (requests: Int, reports: Int) {
        var hits = [Bool](repeating:false,count:runs.count)
        let start = lower(span.from), end = lower(span.until)
        for i in start..<end {
            if let bin = out?.bin(times[i]) { out?.counts[bin] += 1 }
            for row in links[i] { hits[row] = true }
        }
        var requests = 0
        for (i,r) in runs.enumerated() {
            guard let r else {
                if hits[i] { requests += 1 }
                continue
            }
            let intersects = r.start < span.until && r.last >= span.from
            if hits[i] || (!byReport && intersects) {
                requests += 1
                if intersects, let lo = out?.bin(r.start), let hi = out?.bin(r.last) {
                    for bin in lo...hi { out?.active[bin] = true }
                }
            }
        }
        return (requests,end-start)
    }
}
