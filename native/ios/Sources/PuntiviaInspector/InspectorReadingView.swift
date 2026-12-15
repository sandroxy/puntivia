import SwiftUI

/// Page actions belong to the header. Reading content clears the persistent tab bar.
@MainActor struct InspectorReadingView<Content: View, Action: View>: View {
    let screen: InspectorToolsScreen
    @ViewBuilder let content: () -> Content
    @ViewBuilder let action: () -> Action
    var body: some View {
        VStack(spacing: 0) {
            if screen.showsToolNavigation {
                InspectorNavigationBar(screen: screen, actions: action)
                InspectorToolComponents.separator(inset: 0)
            }
            GeometryReader { geometry in
                let cover = screen.owner.bottomCover(at: geometry.frame(in: .global).maxY)
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) { content() }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 21).padding(.top, 12)
                        .padding(.bottom, cover + 12)
                }.accessibilityIdentifier("puntivia.reading")
            }.overlay(alignment: .top) { InspectorNotificationView(notification: screen.notification) }
        }
        .onDisappear { screen.notification.clear() }
    }
}
