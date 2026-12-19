import SwiftUI
import UIKit

// MARK: - App Visual Theme & Appearance Store

/// User-selectable control/bar surface material for iOS (preserves the full Obsidian/Paper + Doodle visual identity in both modes):
/// - `doodle`: Signature Obsidian / Warm Paper frosted controls with hand-drawn sketch rims.
/// - `liquidGlass`: Native iOS 26+ transparent Liquid Glass (`.glassEffect`) on floating docks, pills, nav buttons & sheets, keeping all Doodle icons, titles, sparkles & Acid Lime/Olive palette intact.
enum AppVisualTheme: String, CaseIterable, Identifiable, Hashable {
    case doodle = "doodle"
    case liquidGlass = "liquid_glass"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .doodle: return "曜石手绘"
        case .liquidGlass: return "液态玻璃"
        }
    }

    var subtitle: String {
        switch self {
        case .doodle: return "磨砂手账 · 虚线描边"
        case .liquidGlass:
            if #available(iOS 26.0, *) {
                return "原生大液态玻璃 · 自动收缩底栏"
            }
            return "高透毛玻璃拟态 · 保留涂鸦"
        }
    }

    static var platformDefault: AppVisualTheme {
        if #available(iOS 26.0, *) { return .liquidGlass }
        return .doodle
    }
}

enum AppAppearanceMode: String, CaseIterable, Identifiable, Hashable {
    case system = "system"
    case light = "light"
    case dark = "dark"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .system: return "跟随系统"
        case .light: return "浅色"
        case .dark: return "深色"
        }
    }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }
}

@MainActor
final class AppThemeStore: ObservableObject {
    static let shared = AppThemeStore()
    static let visualKey = "stv.theme.visual"
    static let appearanceKey = "stv.theme.appearance"

    nonisolated(unsafe) static var currentVisualTheme: AppVisualTheme = AppVisualTheme.platformDefault

    @Published var visualTheme: AppVisualTheme {
        didSet {
            Self.currentVisualTheme = visualTheme
            UserDefaults.standard.set(visualTheme.rawValue, forKey: Self.visualKey)
        }
    }

    @Published var appearance: AppAppearanceMode {
        didSet {
            UserDefaults.standard.set(appearance.rawValue, forKey: Self.appearanceKey)
            StatusBarGate.shared.refreshAppearance(animated: false, reason: "appearanceChanged")
        }
    }

    private init() {
        let d = UserDefaults.standard
        let savedVisual = d.string(forKey: Self.visualKey).flatMap(AppVisualTheme.init(rawValue:)) ?? AppVisualTheme.platformDefault
        let savedAppearance = d.string(forKey: Self.appearanceKey).flatMap(AppAppearanceMode.init(rawValue:)) ?? .system
        self.visualTheme = savedVisual
        self.appearance = savedAppearance
        Self.currentVisualTheme = savedVisual
    }

    func reloadFromDefaults() {
        let d = UserDefaults.standard
        let v = d.string(forKey: Self.visualKey).flatMap(AppVisualTheme.init(rawValue:)) ?? AppVisualTheme.platformDefault
        let a = d.string(forKey: Self.appearanceKey).flatMap(AppAppearanceMode.init(rawValue:)) ?? .system
        if visualTheme != v { visualTheme = v }
        if appearance != a { appearance = a }
    }
}

private struct AppVisualThemeKey: EnvironmentKey { static let defaultValue: AppVisualTheme = AppVisualTheme.platformDefault }
extension EnvironmentValues {
    var appVisualTheme: AppVisualTheme {
        get { self[AppVisualThemeKey.self] }
        set { self[AppVisualThemeKey.self] = newValue }
    }
}

/// Unified app palette — Slate Marquee × Acid Lime (DESIGN.md), shared across both
/// flat Obsidian/Slate and Liquid Glass surface modes.
/// Screens that must stay dark (player, image viewer, manga reader) scope `.stvLocalColorScheme(.dark)` to their
/// own subtree + leaf hosting controller, so underlying NavigationStack pages stay in the user's light/dark theme.
enum STVTheme {
    static var isLiquidGlass: Bool { AppThemeStore.currentVisualTheme == .liquidGlass }

    static let chrome = rgba(light: (246, 248, 250, 1), dark: (11, 14, 17, 1))
    static let bg = rgba(light: (255, 255, 255, 1), dark: (20, 24, 28, 1))
    static let surface = rgba(light: (238, 241, 244, 1), dark: (28, 34, 40, 1))
    static let elevated = rgba(light: (228, 233, 238, 1), dark: (36, 44, 53, 1))
    static let pill = rgba(light: (201, 211, 221, 1), dark: (68, 85, 102, 1))
    static let ink = rgba(light: (20, 24, 28, 1), dark: (255, 255, 255, 1))
    static let text = rgba(light: (44, 52, 64, 1), dark: (216, 224, 232, 1))
    static let secondary = rgba(light: (85, 102, 119, 1), dark: (153, 170, 187, 1))
    static let accent = adaptive(light: (0.310, 0.420, 0.000), dark: (0.784, 0.961, 0.259))
    static let accentWarm = adaptive(light: (0.835, 0.522, 0.078), dark: (0.949, 0.710, 0.361))

    // MARK: Unified Slate Marquee tokens (synced with Android Theme.kt & Desktop idj_theme.dart)
    /// Third-level text: dimension labels, hints, timestamps.
    static let tertiary = rgba(light: (115, 132, 150, 1), dark: (109, 131, 153, 1))
    /// Unselected control ground (chips, segmented track, round buttons).
    static let glass = rgba(light: (20, 24, 28, 0.055), dark: (255, 255, 255, 0.08))
    static let glassBorder = rgba(light: (20, 24, 28, 0.11), dark: (255, 255, 255, 0.12))
    /// 1 px separators between rows / around the segmented track.
    static let hairline = rgba(light: (221, 227, 233, 1), dark: (44, 52, 64, 1))
    static let accentSoft = rgba(light: (79, 107, 0, 0.11), dark: (200, 245, 66, 0.14))
    static let accentLine = rgba(light: (79, 107, 0, 0.36), dark: (200, 245, 66, 0.44))
    /// Text / icon on a solid accent fill.
    static let onAccent = rgba(light: (255, 255, 255, 1), dark: (11, 14, 17, 1))
    static let warmSoft = rgba(light: (213, 133, 20, 0.12), dark: (242, 181, 92, 0.14))
    static let ok = rgba(light: (30, 158, 87, 1), dark: (95, 208, 138, 1))
    static let okSoft = rgba(light: (30, 158, 87, 0.12), dark: (95, 208, 138, 0.14))
    /// Flat cards separated by hairlines (Slate Marquee).
    static let card = rgba(light: (255, 255, 255, 1), dark: (28, 34, 40, 1))
    static let cardBorder = rgba(light: (221, 227, 233, 1), dark: (44, 52, 64, 1))
    /// Selected thumb of the segmented control and neutral ("全部") chips.
    static let thumb = rgba(light: (201, 211, 221, 1), dark: (68, 85, 102, 1))
    /// Floating bars (tab bar, sticky filter, play bar).
    static let bar = rgba(light: (240, 243, 246, 0.94), dark: (16, 20, 24, 0.92))
    static let sheet = rgba(light: (255, 255, 255, 1), dark: (20, 24, 28, 1))
    static let rail = rgba(light: (246, 248, 250, 1), dark: (11, 14, 17, 1))
    static let gold = rgba(light: (219, 154, 0, 1), dark: (255, 199, 64, 1))
    static let silver = rgba(light: (135, 147, 173, 1), dark: (199, 209, 230, 1))
    static let bronze = rgba(light: (197, 115, 58, 1), dark: (219, 140, 82, 1))
    /// Pinned headers: chrome colour.
    static let pin = rgba(light: (246, 248, 250, 0.94), dark: (11, 14, 17, 0.92))
    static let dim = rgba(light: (20, 24, 28, 0.34), dark: (0, 0, 0, 0.56))
    /// Card / thumb shadows only exist in light mode (dark relies on hairlines & rims).
    static let shadowSoft = rgba(light: (20, 24, 28, 0.06), dark: (0, 0, 0, 0))
    static let shadowThumb = rgba(light: (20, 24, 28, 0.10), dark: (0, 0, 0, 0))
    static let barShadow = rgba(light: (20, 24, 28, 0.10), dark: (0, 0, 0, 0.34))
    /// Subtle top-of-page ambient tint.
    static let ambientWarm = [rgba(light: (79, 107, 0, 0.07), dark: (200, 245, 66, 0.10)),
                              rgba(light: (201, 211, 221, 0.04), dark: (68, 85, 102, 0.04))]
    static let ambientCool = [rgba(light: (201, 211, 221, 0.06), dark: (68, 85, 102, 0.08)),
                              rgba(light: (238, 241, 244, 0.03), dark: (28, 34, 40, 0.04))]
    /// Heart pink for favorites and destructive badges.
    static let favorite = rgba(light: (224, 62, 130, 1), dark: (255, 95, 168, 1))
    static let favoriteSoft = rgba(light: (224, 62, 130, 0.11), dark: (255, 95, 168, 0.17))
    static let favoriteLine = rgba(light: (224, 62, 130, 0.32), dark: (255, 95, 168, 0.42))
    static func rankColor(_ r: Int) -> Color { r == 1 ? gold : r == 2 ? silver : r == 3 ? bronze : tertiary }

    private static func adaptive(light: (Double, Double, Double), dark: (Double, Double, Double)) -> Color {
        Color(UIColor { t in
            let c = t.userInterfaceStyle == .dark ? dark : light
            return UIColor(red: c.0, green: c.1, blue: c.2, alpha: 1)
        })
    }
    private static func rgba(light: (Double, Double, Double, Double), dark: (Double, Double, Double, Double)) -> Color {
        Color(UIColor { t in
            let c = t.userInterfaceStyle == .dark ? dark : light
            return UIColor(red: c.0 / 255, green: c.1 / 255, blue: c.2 / 255, alpha: c.3)
        })
    }
}

struct GlassBackground: ViewModifier {
    var radius: CGFloat = 20
    func body(content: Content) -> some View {
        content.liquidGlass(corner: radius)
    }
}

extension View {
    func stvGlass(_ radius: CGFloat = 20) -> some View { modifier(GlassBackground(radius: radius)) }

    /// Scopes `scheme` strictly to this screen's SwiftUI subtree and its own leaf `UIViewController` (never
    /// `UINavigationController`, `UITabBarController`, or `UIWindow`), preventing pushed dark pages from turning
    /// underlying light-mode pages black during back-swipe / pop transitions.
    func stvLocalColorScheme(_ scheme: ColorScheme) -> some View {
        self.environment(\.colorScheme, scheme)
            .background(LocalInterfaceStyleHost(style: scheme == .dark ? .dark : .light))
    }

    /// Locks a presented sheet's SwiftUI environment AND UIKit sheet/presentation controller style to `scheme`,
    /// preventing reader paper overrides or full-height (`.large`) detent transitions from turning sheet text black in dark mode.
    func stvSheetColorScheme(_ scheme: ColorScheme) -> some View {
        self.environment(\.colorScheme, scheme)
            .background(SheetInterfaceStyleHost(style: scheme == .dark ? .dark : .light))
    }
}

private struct SheetInterfaceStyleHost: UIViewRepresentable {
    let style: UIUserInterfaceStyle
    func makeUIView(context: Context) -> ProbeView {
        let v = ProbeView()
        v.targetStyle = style
        v.isUserInteractionEnabled = false
        v.isHidden = true
        return v
    }
    func updateUIView(_ uiView: ProbeView, context: Context) {
        if uiView.targetStyle != style {
            uiView.targetStyle = style
            uiView.applyStyle()
        }
    }

    final class ProbeView: UIView {
        var targetStyle: UIUserInterfaceStyle = .dark
        override func didMoveToWindow() {
            super.didMoveToWindow()
            applyStyle()
        }
        override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
            super.traitCollectionDidChange(previousTraitCollection)
            applyStyle()
        }
        func applyStyle() {
            var responder: UIResponder? = self
            while let cur = responder {
                if let vc = cur as? UIViewController {
                    if vc.overrideUserInterfaceStyle != targetStyle {
                        vc.overrideUserInterfaceStyle = targetStyle
                    }
                    if let container = vc.presentationController?.containerView, container.overrideUserInterfaceStyle != targetStyle {
                        container.overrideUserInterfaceStyle = targetStyle
                    }
                    if vc.presentingViewController != nil { break }
                }
                responder = cur.next
            }
        }
    }
}

private struct LocalInterfaceStyleHost: UIViewRepresentable {
    let style: UIUserInterfaceStyle
    func makeUIView(context: Context) -> ProbeView {
        let v = ProbeView()
        v.targetStyle = style
        v.isUserInteractionEnabled = false
        v.isHidden = true
        return v
    }
    func updateUIView(_ uiView: ProbeView, context: Context) {
        if uiView.targetStyle != style {
            uiView.targetStyle = style
            uiView.applyStyle()
        }
    }

    final class ProbeView: UIView {
        var targetStyle: UIUserInterfaceStyle = .dark
        private weak var appliedVC: UIViewController?

        override func didMoveToWindow() {
            super.didMoveToWindow()
            applyStyle()
        }

        override func didMoveToSuperview() {
            super.didMoveToSuperview()
            applyStyle()
        }

        override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
            super.traitCollectionDidChange(previousTraitCollection)
            applyStyle()
        }

        func applyStyle() {
            guard let window else { return }
            let root = window.rootViewController
            var responder: UIResponder? = self
            var leafVC: UIViewController?
            while let cur = responder {
                if let vc = cur as? UIViewController {
                    if vc is UINavigationController || vc is UITabBarController || vc is UISplitViewController || vc === root {
                        break
                    }
                    leafVC = vc
                }
                responder = cur.next
            }
            guard let vc = leafVC else { return }
            appliedVC = vc
            if vc.overrideUserInterfaceStyle != targetStyle {
                vc.overrideUserInterfaceStyle = targetStyle
            }
        }
    }
}

struct GlassChip: View {
    let title: String
    let selected: Bool
    let action: () -> Void
    var body: some View {
        Button { DS.tick(); action() } label: { Text(title) }
            .buttonStyle(ToneChipStyle(on: selected))
            .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

struct GlassChipBar<T: Hashable>: View {
    let items: [T]
    @Binding var selection: T
    let label: (T) -> String
    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(items, id: \.self) { it in
                    GlassChip(title: label(it), selected: selection == it) { selection = it }
                }
            }
            .padding(.horizontal, 16)
        }
    }
}
