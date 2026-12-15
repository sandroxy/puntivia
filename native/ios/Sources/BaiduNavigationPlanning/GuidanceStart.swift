/// Access checks may suspend long enough for the host to disappear, cancel or close the session.
/// Keep the final validation and native start on the same actor turn.
@MainActor package enum GuidanceStart {
    package static func run(validate: () throws -> Void, checkAccess: () async -> Bool,
                            denied: () -> Error, start: () -> Bool) async throws -> Bool {
        try Task.checkCancellation()
        try validate()
        let granted = await checkAccess()
        try Task.checkCancellation()
        try validate()
        guard granted else { throw denied() }
        return start()
    }
}
