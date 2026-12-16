import SwiftUI

/// Page selection is confirmed as a whole; dismissing the sheet leaves the reader in place.
@MainActor struct InspectorPagination: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let page: Int, pages: Int
    var loading = false
    var id = "history"
    let jump: (Int) -> Void
    @State private var presented = false
    @State private var value = ""
    @State private var error: String?
    var body: some View {
        HStack(spacing: 12) {
            arrow("chevron.left", title: t("history_previous"), suffix: "Previous", enabled: page > 0) {
                jump(page - 1)
            }
            Spacer(minLength: 0)
            Button {
                value = String(page + 1)
                error = nil
                presented = true
            } label: {
                HStack(spacing: 6) {
                    Text("\(page+1) / \(max(1,pages))").monospacedDigit()
                    Image(systemName: "chevron.down").font(.system(size: 10, weight: .semibold))
                }.font(UI.font(13, .medium)).foregroundColor(UI.color(loading ? .pvDisabledInk : .pvInk))
                    .padding(.horizontal, 14).frame(minHeight: 48)
            }.accessibilityLabel(t("pagination_jump")).accessibilityValue("\(page+1) / \(max(1,pages))")
                .accessibilityIdentifier("puntivia." + id + "PageRange")
            Spacer(minLength: 0)
            arrow("chevron.right", title: t("history_next"), suffix: "Next", enabled: page + 1 < pages) {
                jump(page + 1)
            }
        }.disabled(loading).sheet(isPresented: $presented) {
            InspectorSheet(
                t: t, title: t("pagination_jump"), close: { presented = false },
                confirm: {
                    guard let n = Int(value), (1...max(1, pages)).contains(n) else {
                        error = t("pagination_invalid")
                        return
                    }
                    presented = false
                    jump(n - 1)
                }
            ) {
                InspectorInputField(
                    t: t, title: t("pagination_page"), placeholder: String(format: t("pagination_hint"), pages),
                    id: id + "JumpInput", text: $value, kind: .integer, error: error)
            }
        }
    }
    private func arrow(_ icon: String, title: String, suffix: String, enabled: Bool, action: @escaping () -> Void)
        -> some View
    {
        Button(action: action) {
            Image(systemName: icon).font(.system(size: 15, weight: .semibold)).frame(width: 48, height: 48)
                .modifier(InspectorButtonSurface(primary: false, radius: 24, elevation: .navigation))
        }.disabled(!enabled).accessibilityLabel(title).accessibilityIdentifier("puntivia." + id + suffix)
    }
}
