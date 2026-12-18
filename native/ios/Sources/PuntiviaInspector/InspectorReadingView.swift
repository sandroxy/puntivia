import SwiftUI

enum InspectorReadingAnchor { case top }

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
            } else {
                // Keep the title gutter outside the scroll view to keep moving text
                // below the system status bar on the full-bleed tool directory.
                Color.clear.frame(height: 12).accessibilityHidden(true)
            }
            GeometryReader { geometry in
                let cover = screen.owner.bottomCover(at: geometry.frame(in: .global).maxY)
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) { content() }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 21).padding(.top, screen.showsToolNavigation ? 12 : 0)
                        .padding(.bottom, cover + 12)
                        // Scroll to the padded container so the first control clears the divider.
                        .id(InspectorReadingAnchor.top)
                }.accessibilityIdentifier("puntivia.reading")
            }.clipped().overlay(alignment: .top) { InspectorNotificationView(notification: screen.notification) }
        }
        .onDisappear { screen.notification.clear() }
    }
}
