package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Ravno canonical tonal-flat color tokens (U1/U2+)
object RavnoColors {
    val Bg = Color(0xFF070B09)
    val Surface = Color(0xFF0D1511)
    val Surface2 = Color(0xFF142019)
    val Selected = Color(0xFF16352A)
    val Accent = Color(0xFF27D884)
    val OnAccent = Color(0xFF04140C)
    val Info = Color(0xFF3FD8EE)
    val Warning = Color(0xFFE3B341)
    val Danger = Color(0xFFF0706B)
    val Line = Color(0xFF1C2C24)
    val Text = Color(0xFFF4F9F6)
    val Muted = Color(0xFFA5B8AE)

    // Flat tonal status containers & borders
    val OkBorder = Color(0xFF1F5A41)
    val InfoSurface = Color(0xFF0E2329)
    val InfoBorder = Color(0xFF1E505C)
    val WarningSurface = Color(0xFF231D10)
    val WarningBorder = Color(0xFF5A461C)
    val DangerSurface = Color(0xFF261314)
    val DangerBorder = Color(0xFF5C2628)
}

// Legacy aliases preserved for modules outside U1/U2a scope (TV1, popups, gamepad, etc.)
val XboxGreen = Color(0xFF107C10)
val XboxNeonGreen = RavnoColors.Accent
val XboxGreenLight = Color(0xFF3CCF91)
val XboxDark = RavnoColors.Bg
val XboxSurface = RavnoColors.Surface
val XboxSurfaceVariant = RavnoColors.Surface2
val XboxSurfaceElevated = RavnoColors.Selected
val XboxCardBorder = RavnoColors.Line
val XboxCardBorderHighlight = RavnoColors.Accent

val JapanRed = Color(0xFFF0706B)
val DirectCyan = Color(0xFF3FD8EE)
val CyberCyan = Color(0xFF3FD8EE)
val WarningAmber = Color(0xFFE3B341)
val CyberPurple = Color(0xFF4C8DFF)
val CyberPink = Color(0xFFF0706B)
val EpicBlue = Color(0xFF4C8DFF)
val GoldStar = Color(0xFFE3B341)

val TextPrimary = Color(0xFFF4F9F6)
val TextSecondary = Color(0xFFA5B8AE)
val TextTertiary = Color(0xFF6B8177)

// High-end glassmorphism & glow tokens (UI 3.0 Cyber-Console)
val XboxGlassSurface = Color(0xE60B130F)
val XboxGlassSurfaceLight = Color(0xCC14241C)
val XboxGlassSurfaceElevated = Color(0xF2101D16)
val XboxGlassBorder = Color(0x4000F57A)
val XboxGlassBorderCyan = Color(0x4000E5FF)
val XboxNeonGlow = Color(0x4D00F57A)
val CyanGlow = Color(0x4D00E5FF)
val ObsidianScrim = Color(0xE6050807)

// Console UI 3.0 Telemetry & Deck Accents
val ConsoleDeckTop = Color(0xFF102118)
val ConsoleDeckBottom = Color(0xFF08110C)
val ConsoleRibbonBg = Color(0xD907100B)
val ConsolePillBg = Color(0xCC0D1B14)
val ConsoleBadgeGold = Color(0xFFFFD166)
val ConsoleSignalOptimal = Color(0xFF00F57A)
val ConsoleSignalGood = Color(0xFF00E5FF)
val ConsoleSignalFair = Color(0xFFFFBE0B)
val ConsoleSignalPoor = Color(0xFFFF3B5C)
val FortniteElectricBlue = Color(0xFF0A84FF)
val FortniteDeepIndigo = Color(0xFF004085)


