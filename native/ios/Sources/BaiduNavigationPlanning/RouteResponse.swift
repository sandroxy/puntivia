/// WalkNavi sends route lists and engine readiness on different delegates. The simulator has
/// no WalkNavi binary, so keep this decision independent of the device SDK and its UI classes.
package enum RouteResponse {
    package enum Pending { case single, alternatives, selection }
    package enum Decision: Equatable {
        case ignore, readAlternatives, ready
        case planFailed(Int), calculationFailed(Int)
    }
    case plan(Int), calculation(Int)

    package func decision(while pending: Pending?) -> Decision {
        switch (pending, self) {
        case (nil, _), (.selection, .plan): return .ignore
        case (.alternatives, .plan(0)): return .readAlternatives
        case (.single, .plan(0)), (.alternatives, .calculation(0)): return .ignore
        case (_, .plan(let code)): return .planFailed(code)
        case (_, .calculation(0)): return .ready
        case (_, .calculation(let code)): return .calculationFailed(code)
        }
    }
}
