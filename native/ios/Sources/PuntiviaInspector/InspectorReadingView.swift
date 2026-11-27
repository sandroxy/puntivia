import SwiftUI

/// Keep the scroll surface behind the floating controls; only its last row needs clearance.
@MainActor struct InspectorReadingView<Content: View, Action: View>: View {
    let screen: InspectorToolsScreen
    @ViewBuilder let content: () -> Content
    @ViewBuilder let action: () -> Action
    @State private var actionHeight: CGFloat = 0
    private struct ActionHeight: PreferenceKey {
        static var defaultValue: CGFloat { 0 }
        static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = max(value, nextValue()) }
    }
    var body: some View {
        GeometryReader { geometry in
            let cover = screen.owner.bottomCover(at: geometry.frame(in: .global).maxY)
            let gap: CGFloat = actionHeight > 0 ? 9 : 0
            ZStack(alignment: .bottom) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) { content() }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 21).padding(.top, 12)
                        .padding(.bottom, cover + gap + actionHeight + 12)
                }.accessibilityIdentifier("puntivia.reading")
                action()
                    .background(
                        GeometryReader { size in Color.clear.preference(key: ActionHeight.self, value: size.size.height)
                        }
                    )
                    .padding(.horizontal, 21).padding(.bottom, cover + gap)
            }
            .onPreferenceChange(ActionHeight.self) { actionHeight = $0 }
        }
    }
}
