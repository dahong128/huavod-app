import SwiftUI

enum AppTheme {
    static let bgDark = Color(hex: 0x0E1016)
    static let bgSurface = Color(hex: 0x151822)
    static let bgCard = Color(hex: 0x1E222E)
    static let accentRed = Color(hex: 0xE50914)
    static let gold = Color(hex: 0xFFD166)
    static let textSecondary = Color(hex: 0xB8BDC9)
    static let textMuted = Color(hex: 0x8C93A4)
    static let textError = Color(hex: 0xFF8A80)
}

extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: alpha)
    }
}
