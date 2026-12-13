package com.taskpulse.app.presentation.ui.theme

import androidx.compose.ui.graphics.Color

// Dark
val DarkBackground       = Color(0xFF0D0D0F)
val DarkSurfaceCard      = Color(0xFF1A1A1F)
val DarkSurfaceElevated  = Color(0xFF222228)
val DarkBorderColor      = Color(0xFF2A2A35)
val PrimaryPurple    = Color(0xFF6C5CE7)
val PrimaryGlow      = Color(0xFF6554CB)
val AccentCyan       = Color(0xFF00CEC9)
val DarkTextPrimary      = Color(0xFFF0F0F5)
val DarkTextSecondary    = Color(0xFF9090A0)
val DarkTextMuted        = Color(0xFFAAAABA)
val Success          = Color(0xFF00B894)
val Warning          = Color(0xFFFDCB6E)
val Danger           = Color(0xFFE17055)
val Critical         = Color(0xFFD63031)

// Light
val LightBackground  = Color(0xFFF5F5FA)
val LightSurface     = Color(0xFFFFFFFF)
val LightCard        = Color(0xFFEEEDF8)
val LightBorder      = Color(0xFFE0DFF0)

// Priority colors
val PriorityLow      = Color(0xFF636E72)
val PriorityMedium   = Color(0xFFFDCB6E)
val PriorityHigh     = Color(0xFFE17055)
val PriorityCritical = Color(0xFFD63031)

val Background: Color @androidx.compose.runtime.Composable get() = if (LocalDark.current) DarkBackground else LightBackground

val SurfaceCard: Color @androidx.compose.runtime.Composable get() = if (LocalDark.current) DarkSurfaceCard else LightSurface

val SurfaceElevated: Color @androidx.compose.runtime.Composable get() = if (LocalDark.current) DarkSurfaceElevated else LightCard

val BorderColor: Color @androidx.compose.runtime.Composable get() = if (LocalDark.current) DarkBorderColor else LightBorder

val TextPrimary: Color @androidx.compose.runtime.Composable get() = if (LocalDark.current) DarkTextPrimary else Color(0xFF171723)

val TextSecondary: Color @androidx.compose.runtime.Composable get() = if (LocalDark.current) DarkTextSecondary else Color(0xFF48485B)

val TextMuted: Color @androidx.compose.runtime.Composable get() = if (LocalDark.current) DarkTextMuted else Color(0xFF555568)

internal val LocalDark = androidx.compose.runtime.staticCompositionLocalOf { true }
