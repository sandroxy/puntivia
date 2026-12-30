import SwiftUI

/// Independent filters and a frozen row boundary keep incoming fixes from replacing the page being read.
@MainActor final class InspectorHistoryQuery: ObservableObject {
    private unowned let source: InspectorHistory
    let task: String?, taskTitle: String?, request: String?
    let requests: Bool
    var persistent: Bool { source.persistent }
    @Published private(set) var page = InspectorHistoryDatabase.Page(records: [], counts: [:], bytes: 0)
    @Published private(set) var error: String?
    @Published private(set) var loading = true
    @Published private(set) var scope: InspectorHistoryFilter
    @Published private(set) var offset = 0
    @Published private(set) var readingRevision = 0
    @Published private(set) var newer = 0
    @Published private(set) var changed = false
    @Published private(set) var snapshotExpired = false
    private var revision = 0
    // A successful metadata poll cannot establish that the records themselves can be read.
    private var pageReadError: String?
    private var polling = false
    var visible = false
    func resume() {
        visible = true
        poll()
    }
    func suspend() { visible = false }
    var category: String? { scope.category }
    var filteredCount: Int { category.map { page.counts[$0] ?? 0 } ?? page.total }
    var pageCount: Int { max(1, (filteredCount + 49) / 50) }
    init(source: InspectorHistory, task: String?, title: String?, request: String? = nil, requests: Bool = false) {
        self.source = source
        self.task = task
        taskTitle = title
        self.request = request
        self.requests = requests
        scope = InspectorHistoryFilter(task: task, request: request, requests: requests)
    }
    func filter(_ value: String?) {
        var f = scope
        f.category = value
        apply(f)
    }
    func apply(_ filter: InspectorHistoryFilter) {
        load(filter.refreshed(at: Int64(Date().timeIntervalSince1970 * 1000)), offset: 0)
    }
    func focus(_ category: String?, reason: String?, selection: ObservationFocus?) {
        guard !loading, scope.ceiling != nil else { return }
        var next = scope
        next.category = category
        next.outcome = reason
        next.focus = selection
        load(next,offset: 0)
    }
    func movePage(_ step: Int) { jump(offset / 50 + step) }
    func jump(_ page: Int) {
        guard !loading else { return }
        load(scope, offset: max(0, min(pageCount - 1, page)) * 50)
    }
    func resetPage() {
        offset = 0
        scope.ceiling = nil
    }
    func clear() {
        guard task == nil && request == nil else { return }
        source.clear()
    }
    func reload() { if scope.ceiling == nil || page.total == 0 { refresh() } else { load(scope, offset: offset) } }
    func refresh() { apply(scope) }
    func poll() {
        guard visible, !loading, scope.ceiling != nil else { return }
        load(scope, offset: offset, metadataOnly: true)
    }
    private func load(_ filter: InspectorHistoryFilter, offset: Int, metadataOnly: Bool = false) {
        if metadataOnly && polling { return }
        polling = metadataOnly
        revision += 1
        let token = revision
        if !metadataOnly { loading = true }
        source.read(filter: filter, offset: offset, metadataOnly: metadataOnly) { [weak self] result in
            guard let self, self.revision == token else { return }
            self.polling = false
            switch result {
            case .success(let page):
                if !metadataOnly { self.pageReadError = nil }
                let issue = self.pageReadError ?? self.source.writeError
                if self.error != issue { self.error = issue }
                if metadataOnly {
                    let expired = !self.requests && page.retentionRevision != self.page.retentionRevision
                    let changed = (self.requests && page.journalRevision != self.page.journalRevision) || page.newer > 0
                    if self.snapshotExpired != expired { self.snapshotExpired = expired }
                    if self.newer != page.newer { self.newer = page.newer }
                    if self.changed != changed { self.changed = changed }
                } else {
                    self.scope = filter
                    self.scope.ceiling = page.ceiling
                    self.page = page
                    self.offset = offset
                    self.newer = page.newer
                    self.snapshotExpired = false
                    self.changed = false
                    self.loading = false
                    self.readingRevision += 1
                    if offset > 0 && offset >= self.filteredCount { self.jump(max(0, (self.filteredCount - 1) / 50)) }
                }
            case .failure(let error):
                self.loading = false
                let message = InspectorHistory.describe(error)
                if !metadataOnly { self.pageReadError = message }
                self.error = self.pageReadError ?? message
            }
        }
    }
}
