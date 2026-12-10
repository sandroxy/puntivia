import Foundation
import PuntiviaLocation

/// Capture public sample fields, never an opaque vendor dictionary or a later live location.
enum InspectorHistorySnapshot {
    static func sample(_ sample: ProviderObservation, session: String, fields: inout [String: String]) {
        fields["snapshotVersion"] = "1"
        fields["session"] = session
        fields["requestIDs"] = sample.requestIDs.map { session + ":request:\($0)" }.joined(separator: "\n")
        guard let d = sample.details else { return }
        fields["address"] = d.address
        fields["description"] = d.locationDescription
        fields["environment"] = d.environment.rawValue
        fields["altitudeMeters"] = d.altitudeMeters.map(String.init(describing:))
        fields["speedMetersPerSecond"] = d.speedMetersPerSecond.map(String.init(describing:))
        fields["courseDegrees"] = d.courseDegrees.map(String.init(describing:))
        fields["satellites"] = d.satellites.map(String.init)
        fields["satelliteSignal"] = d.satelliteSignal.rawValue
        fields["locationID"] = d.supplement.locationID
        for (key, value) in d.supplement.address { fields["address." + key] = value }
        for (key, value) in d.supplement.region { fields["region." + key] = value }
        for (key, value) in d.supplement.providerFields { fields["provider." + key] = value }
        for (index, place) in d.supplement.places.enumerated() {
            let prefix = "poi.\(index)."
            fields[prefix + "name"] = place.name
            fields[prefix + "id"] = place.id
            fields[prefix + "address"] = place.address
            fields[prefix + "tags"] = place.tags
            fields[prefix + "rank"] = place.reliability.map(String.init(describing:))
        }
    }
    static func request(_ request: LocationRequestSnapshot, session: String, first: Int64?, attempts: Set<Int>)
        -> InspectorHistoryRecord
    {
        var f = [
            "recordKind": "request", "session": session, "requestID": String(request.id),
            "attempt": String(request.attempt),
            "profile": request.single ? "single" : "watch", "origin": String(describing: request.origin),
            "startedAtMs": String(Int64(request.startedAt.timeIntervalSince1970 * 1000)),
            "firstFixTimeoutMs": String(request.firstFixTimeoutMs),
            "callbackCount": String(request.callbackCount), "deliveredCount": String(request.deliveredCount),
            "attemptKeys": attempts.sorted().map { session + ":\($0)" }.joined(separator: "\n"),
        ]
        f["endedAtMs"] = request.endedAt.map { String(Int64($0.timeIntervalSince1970 * 1000)) }
        f["firstAcceptedAtMs"] = first.map(String.init)
        f["errorCode"] = request.error?.code
        f["errorStage"] = request.error?.stage
        f["nativeCode"] = request.error?.nativeCode.map(String.init)
        f["nativeDomain"] = request.error?.nativeDomain
        if let c = request.configuration {
            f["configurationSystem"] = c.coordinateSystem.rawValue
            f["configuredAtMs"] = String(Int64(c.configuredAt.timeIntervalSince1970 * 1000))
            f["providerVersion"] = c.providerVersion
            f["processID"] = String(c.processID)
        }
        return InspectorHistoryRecord(
            id: session + ":request:\(request.id)", receivedAtMs: Int64(request.startedAt.timeIntervalSince1970 * 1000),
            outcome: String(describing: request.state), fields: f, arguments: request.configuration?.arguments ?? [:],
            actual: request.configuration?.values ?? [:])
    }
    static func event(_ event: DiagnosticEvent, session: String) -> InspectorHistoryRecord {
        let ms = Int64(event.recordedAt.timeIntervalSince1970 * 1000)
        var fields = [
            "attemptKey": session + ":\(event.attempt)", "attempt": String(event.attempt),
            "elapsedMs": String(event.elapsedMs), "failure": String(event.failure),
        ]
        fields["nativeCode"] = event.nativeCode.map(String.init)
        return InspectorHistoryRecord(
            id:
                "\(session):\(event.attempt):\(ms):\(event.elapsedMs):\(event.stage):\(event.nativeCode.map(String.init) ?? "")",
            receivedAtMs: ms, outcome: event.stage, fields: fields, arguments: [:], actual: [:])
    }
}
