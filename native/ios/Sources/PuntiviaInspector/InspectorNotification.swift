import SwiftUI
import UIKit

/// A single, nonblocking result notice. Repeated actions replace its content and renew its lifetime.
@MainActor final class InspectorNotification: ObservableObject {
    enum Kind: String {
        case success, info, error
        var symbol: String {
            switch self { case .success: return "checkmark.circle.fill"; case .info: return "info.circle.fill"; case .error: return "xmark.circle.fill" }
        }
        var ink: UIColor {
            switch self { case .success: return .pvSuccess; case .info: return .themed(0x496B8A, 0xA9CAE5); case .error: return .pvBad }
        }
        var background: UIColor {
            switch self { case .success: return .themed(0xEEF7F2, 0x263C31); case .info: return .themed(0xEFF4F9, 0x263540); case .error: return .themed(0xFBEEF0, 0x442E31) }
        }
        var border: UIColor {
            switch self { case .success: return .themed(0xCFE1D9, 0x456351); case .info: return .themed(0xD1DFEB, 0x465E72); case .error: return .themed(0xE7D1D8, 0x725055) }
        }
    }
    struct Item { let message: String; let kind: Kind }
    @Published private(set) var item: Item?
    private var expiry: Task<Void, Never>?

    func show(_ message: String, kind: Kind) {
        expiry?.cancel()
        let animation: Animation = UIAccessibility.isReduceMotionEnabled ? .easeOut(duration: 0.15) : .spring(response: 0.42, dampingFraction: 0.8)
        withAnimation(animation) { item = Item(message: message, kind: kind) }
        UIAccessibility.post(notification: .announcement, argument: message)
        let duration: UInt64 = UIAccessibility.isVoiceOverRunning ? 5 : message.count > 40 ? 3 : 2
        expiry = Task { [weak self] in
            do { try await Task.sleep(nanoseconds: duration * 1_000_000_000) } catch { return }
            guard !Task.isCancelled else { return }
            withAnimation(.easeIn(duration: 0.18)) { self?.item = nil }
        }
    }
    func clear() { expiry?.cancel(); expiry = nil; item = nil }
    deinit { expiry?.cancel() }
}

@MainActor struct InspectorNotificationView: View {
    @ObservedObject var notification: InspectorNotification
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var body: some View {
        Group {
            if let item = notification.item {
                HStack(spacing: 10) {
                    Image(systemName: item.kind.symbol).font(.system(size: 24))
                        .foregroundColor(Color(uiColor: item.kind.ink))
                    Text(item.message).font(InspectorToolComponents.font(13))
                        .foregroundColor(Color(uiColor: .pvInk)).fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(12).frame(maxWidth: 320)
                .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Color(uiColor: item.kind.background)))
                .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).strokeBorder(Color(uiColor: item.kind.border), lineWidth: 0.75))
                .shadow(color: .black.opacity(0.16), radius: 18, x: 0, y: 10)
                .padding(.horizontal, 16).padding(.top, 8)
                .accessibilityElement(children: .ignore).accessibilityLabel(item.message)
                .accessibilityIdentifier("puntivia.notification")
                .transition(reduceMotion ? .opacity : .asymmetric(
                    insertion: .offset(y: -22).combined(with: .scale(scale: 0.955)).combined(with: .opacity),
                    removal: .offset(y: -14).combined(with: .scale(scale: 0.975)).combined(with: .opacity)))
            }
        }.allowsHitTesting(false)
    }
}
