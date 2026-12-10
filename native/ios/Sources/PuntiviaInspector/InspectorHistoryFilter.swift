import Foundation

/// Immutable query scope and the upper row boundary of a reader's current snapshot.
struct InspectorHistoryFilter {
    var category: String?, source: String?, outcome: String?, task: String?, request: String?
    var from: Int64?, until: Int64?, ceiling: Int64?
    var requests = false
    var activeCount: Int {
        [category != nil, source != nil, outcome != nil, from != nil || until != nil].filter { $0 }.count
    }
}
