import SwiftUI

/// A page's filter and pagination never alter another reader of the same history.
@MainActor final class InspectorHistoryQuery: ObservableObject {
    private unowned let source: InspectorHistory
    let task: String?, taskTitle: String?
    var persistent: Bool { source.persistent }
    @Published private(set) var page = InspectorHistoryDatabase.Page(records: [], counts: [:], bytes: 0)
    @Published private(set) var error: String?
    @Published private(set) var loading = true
    @Published private(set) var category: String?
    @Published private(set) var offset = 0
    private var revision = 0
    var filteredCount: Int { category.map { page.counts[$0] ?? 0 } ?? page.total }
    init(source: InspectorHistory, task: String?, title: String?) {
        self.source = source; self.task = task; taskTitle = title
    }
    func filter(_ value: String?) { category = value; offset = 0; reload() }
    func movePage(_ step: Int) { offset = max(0, offset + step * 50); reload() }
    func resetPage() { offset = 0 }
    func clear() { guard task == nil else { return }; source.clear() }
    func reload() {
        revision += 1
        let token = revision
        source.read(category: category, offset: offset, task: task) { [weak self] result in
            guard let self, self.revision == token else { return }
            self.loading = false
            switch result {
            case .success(let page):
                self.page = page; self.error = self.source.writeError
                if self.offset > 0 && self.offset >= self.filteredCount {
                    self.offset = max(0, (self.filteredCount - 1) / 50 * 50); self.reload()
                }
            case .failure(let error): self.error = InspectorHistory.describe(error)
            }
        }
    }
}
