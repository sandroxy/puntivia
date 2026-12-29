import Foundation

/// A task and the observation identities visible at the same read boundary.
/// Times are receipt times in milliseconds, never sample times or playback progress.
struct InspectorBackgroundSnapshot {
    enum Phase { case foreground, background, unknown }
    struct Receipt {
        let id: String
        let time: Int64
        let category: String
    }

    struct Period {
        let start, end: Int64
        let phase: Phase
        let range: Range<Int>
        let accepted, discarded, failed: Int
        let longest, firstWait, lastWait: Int64?
        var count: Int { range.count }
        var duration: Int64 { end - start }

        init(
            start: Int64, end: Int64, phase: Phase, rows: [Receipt], range: Range<Int>,
            complete: Bool, interrupted: Bool
        ) {
            self.start = start
            self.end = end
            self.phase = phase
            self.range = range
            var used = 0
            var skipped = 0
            var gap: Int64 = 0
            for i in range {
                if rows[i].category == "accepted" { used += 1 }
                if rows[i].category == "discarded" { skipped += 1 }
                if i > range.lowerBound { gap = max(gap, rows[i].time - rows[i - 1].time) }
            }
            accepted = used
            discarded = skipped
            failed = range.count - used - skipped
            longest = complete && range.count > 1 ? gap : nil
            firstWait = complete && !range.isEmpty ? rows[range.lowerBound].time - start : nil
            lastWait = complete && !range.isEmpty && !interrupted ? end - rows[range.upperBound - 1].time : nil
        }
    }

    /// Bin for rendering only. Intervals and counts always use ungrouped receipt identities.
    func columns(in period: Period, count: Int) -> [InspectorBackgroundTimeline.Column] {
        var columns = Array(repeating: InspectorBackgroundTimeline.Column(), count: max(2, count))
        for i in period.range {
            let item = rows[i]
            let position = Double(item.time - period.start) / Double(max(1, period.duration))
            let index = Int((max(0, min(1, position)) * Double(columns.count - 1)).rounded())
            columns[index].add(.init(time: item.time, category: item.category))
        }
        return columns
    }

    let id, state: String
    let problem: String?
    let total, background: Int
    let captured: Int64
    let interrupted, complete, ordered: Bool
    let backgroundDuration: Int64?
    let rows: [Receipt]
    let entire: Period
    let periods: [Period]

    init(_ run: InspectorBackgroundTask.Run, captured: Int64, rows: [Receipt]) {
        self.captured = captured
        self.rows = rows
        state = run.state
        problem = run.problem
        id = run.id
        total = run.total
        background = run.background
        interrupted = run.ended == nil && state != "background_running" && state != "background_preparing"
        let start = Int64(run.started)
        var end = run.ended.map { Int64($0) } ?? (interrupted ? start : captured)
        var previous = start
        var valid = end >= start
        var used = 0
        var skipped = 0
        for row in rows {
            if row.time < previous { valid = false }
            previous = row.time
            if row.category == "accepted" { used += 1 }
            if row.category == "discarded" { skipped += 1 }
        }
        if interrupted { end = max(end, previous, Int64(run.lastReceived ?? run.started)) }
        if let visibility = run.visibility {
            previous = visibility.knownFrom
            if previous < start { valid = false }
            for change in visibility.edges {
                if change < previous { valid = false }
                previous = change
            }
            if interrupted { end = max(end, previous) }
            if previous > end { valid = false }
        }
        ordered = valid && (rows.last?.time ?? start) <= end
        complete = rows.count == total && used == run.accepted && skipped == run.discarded
        entire = Period(
            start: start, end: max(start, end), phase: .unknown, rows: rows, range: rows.indices,
            complete: complete && ordered, interrupted: interrupted)
        var result = [Period]()
        var duration: Int64 = 0
        if ordered, let visibility = run.visibility {
            // Boundaries are left-inclusive. Include a final receipt even if it shares the stop millisecond.
            var first = 0
            var left = start
            for i in -1...visibility.edges.count {
                let last = i == visibility.edges.count
                let right = i < 0 ? visibility.knownFrom : last ? end : visibility.edges[i]
                var limit = first
                while limit < rows.count && (last || rows[limit].time < right) { limit += 1 }
                let phase: Phase = i < 0 ? .unknown : i.isMultiple(of: 2) ? .foreground : .background
                if right > left || limit > first {
                    let part = Period(
                        start: left, end: right, phase: phase, rows: rows, range: first..<limit,
                        complete: complete && phase != .unknown, interrupted: last && interrupted)
                    result.append(part)
                    if phase == .background { duration += part.duration }
                }
                first = limit
                left = right
            }
        }
        backgroundDuration = ordered && !interrupted && run.visibility?.knownFrom == start ? duration : nil
        periods = result
    }
}
