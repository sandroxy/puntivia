import SwiftUI

/// Independent filters and a frozen row boundary keep incoming fixes from replacing the page being read.
@MainActor final class InspectorHistoryQuery: ObservableObject {
    private unowned let source: InspectorHistory
    let task: String?, taskTitle: String?, request: String?
    let requests: Bool
    let home: Bool
    @Published var byRequest: Bool
    var openRequests: [String:InspectorHistoryRecord] = [:]
    func link(to record: InspectorHistoryRecord) -> InspectorHistoryLink {
        InspectorHistoryLink(scope,open:page.reading?.directory.open ?? openRequests,
                             anchor:record.isRequest ? nil : record.id)
    }
    func begin(_ filter: InspectorHistoryFilter) { load(filter,offset:0) }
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
    var listOffset: Int { byRequest ? page.reading?.offset ?? 0 : offset }
    var pageCount: Int {
        let count = byRequest ? page.reading?.total ?? 0 : filteredCount
        return max(1, (count + 49) / 50)
    }
    init(source: InspectorHistory, task: String?, title: String?, request: String? = nil, requests: Bool = false) {
        home = !requests && task == nil && request == nil
        byRequest = home
        self.source = source
        self.task = task
        taskTitle = title
        self.request = request
        self.requests = requests
        scope = InspectorHistoryFilter(task: task, request: request, requests: requests)
    }
    func activity(_ draft: InspectorHistoryFilter, completion: @escaping (Result<InspectorHistoryActivity,Error>) -> Void) {
        source.activity(draft,completion:completion)
    }
    func filter(_ value: String?) {
        var f = scope
        f.category = value
        apply(f)
    }
    func apply(_ filter: InspectorHistoryFilter) {
        var next = filter.refreshed(at:Int64(Date().timeIntervalSince1970 * 1000))
        if request != nil, let ceiling = scope.ceiling {
            // Editing a child list must not advance the parent request's reading boundary.
            next.ceiling = ceiling
            if next.range != nil && next.range == scope.range { next.from = scope.from }
        }
        load(next,offset:0)
    }
    func focus(_ category: String?, reason: String?, selection: ObservationFocus?) {
        guard !loading, scope.ceiling != nil else { return }
        var next = scope
        next.category = category
        next.outcome = reason
        next.focus = selection
        load(next,offset: 0)
    }
    func movePage(_ step: Int) { jump(listOffset / 50 + step) }
    func jump(_ page: Int) {
        guard !loading else { return }
        let start = max(0, min(pageCount - 1, page)) * 50
        load(scope, offset: byRequest ? offset : start, requestOffset: byRequest ? start : self.page.reading?.offset ?? 0)
    }
    func resetPage() {
        offset = 0
        scope.ceiling = nil
    }
    func clear() {
        guard task == nil && request == nil else { return }
        source.clear()
    }
    func reload() { if scope.ceiling == nil || page.total == 0 { refresh() } else { load(scope, offset: offset, requestOffset: page.reading?.offset ?? 0) } }
    func refresh() { load(scope.refreshed(at:Int64(Date().timeIntervalSince1970 * 1000)),offset:0) }
    func poll() {
        guard visible, !loading, scope.ceiling != nil else { return }
        load(scope, offset: offset, metadataOnly: true)
    }
    private func load(_ filter: InspectorHistoryFilter, offset: Int, metadataOnly: Bool = false, requestOffset: Int = 0) {
        if metadataOnly && polling { return }
        polling = metadataOnly
        revision += 1
        let token = revision
        if !metadataOnly { loading = true }
        source.read(filter: filter, offset: offset, metadataOnly: metadataOnly,
                    requestOffset: home ? requestOffset : nil, previous: page.reading) { [weak self] result in
            guard let self, self.revision == token else { return }
            self.polling = false
            switch result {
            case .success(let page):
                if !metadataOnly { self.pageReadError = nil }
                let issue = self.pageReadError ?? self.source.writeError
                if self.error != issue { self.error = issue }
                if metadataOnly {
                    let expired = !self.requests && page.retentionRevision != self.page.retentionRevision
                    let journal = self.page.reading?.directory.revision ?? self.page.journalRevision
                    let changed = ((self.requests || self.home) && page.journalRevision != journal) || page.newer > 0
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
                    if offset > 0 && offset >= self.filteredCount { self.load(self.scope,offset: max(0,self.filteredCount-1)/50*50,requestOffset: page.reading?.offset ?? 0) }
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
