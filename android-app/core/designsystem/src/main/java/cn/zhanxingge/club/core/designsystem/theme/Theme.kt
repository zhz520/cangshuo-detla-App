package cn.zhanxingge.club.core.designsystem.theme

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val LocalIsDarkTheme = compositionLocalOf { false }

// 大面积留白，星黄只用于选中、高亮和主操作，浅底文字保持深色。
object AppColors {
    var darkMode by mutableStateOf(false)

    val BgSurface: Color get() = if (darkMode) Color(0xFF171A21) else Color(0xFFFFFFFF)
    val BgCanvas: Color get() = if (darkMode) Color(0xFF0D0F14) else Color(0xFFF6F7F9)
    val BgCreamTop: Color get() = if (darkMode) Color(0xFF1C1A12) else Color(0xFFFFF4CC)
    val BgCreamMid: Color get() = if (darkMode) Color(0xFF13141A) else Color(0xFFFFF9E6)
    val BgInput: Color get() = if (darkMode) Color(0xFF20242E) else Color(0xFFF1F2F5)
    val BgSoftField: Color get() = if (darkMode) Color(0xFF1D212B) else Color(0xFFF1F2F5)
    val CardRimTop: Color get() = if (darkMode) Color(0x28FFFFFF) else Color(0xFFFFFFFF)
    val CardRimBottom: Color get() = if (darkMode) Color(0x0AFFFFFF) else Color(0x1418223A)
    val CardShadow: Color get() = if (darkMode) Color(0x66000000) else Color(0x1C1C274C)
    val BgDarkHero = Color(0xFF141720)
    val BgDarkDeep = Color(0xFF0E1016)

    val InkPrimary: Color get() = if (darkMode) Color(0xFFF4F6FA) else Color(0xFF171821)
    val InkSecondary: Color get() = if (darkMode) Color(0xFFB3BBC9) else Color(0xFF555C69)
    val InkMuted: Color get() = if (darkMode) Color(0xFF7D8596) else Color(0xFF8A909E)

    val Obsidian: Color get() = if (darkMode) Color(0xFFFFDA38) else Color(0xFF171821)
    val ObsidianOnDark = Color(0xFF171821)
    val ObsidianHover: Color get() = if (darkMode) Color(0xFFF0D08E) else Color(0xFF232730)
    val Gold = Color(0xFFFFDA38)
    val GoldSoft = Color(0xFFFFF3C4)
    val GoldText: Color get() = if (darkMode) Color(0xFFFFE68A) else Color(0xFF7A5600)

    val Crimson = Color(0xFFD02E40)
    val Emerald = Color(0xFF16A34A)
    val EmeraldText: Color get() = if (darkMode) Color(0xFF4ADE80) else Color(0xFF15803D)
    val FocusBlue = Color(0xFF775100)
    val VoiceBlue: Color get() = if (darkMode) Color(0xFFFFD548) else Color(0xFF775100)
    val Amber = Color(0xFFD97706)
    val AmberText: Color get() = if (darkMode) Color(0xFFFBBF24) else Color(0xFFB45309)

    val TintRed: Color get() = if (darkMode) Color(0x2AE53935) else Color(0xFFFFF1F0)
    val TintBlue: Color get() = if (darkMode) Color(0x2AFFD548) else Color(0xFFFFF7D9)
    val TintGreen: Color get() = if (darkMode) Color(0x2A22C55E) else Color(0xFFECFDF3)
    val TintAmber: Color get() = if (darkMode) Color(0x2AF59E0B) else Color(0xFFFFF7E6)
    val TintGold = Color(0x30FFD548)

    val BorderHairline: Color get() = if (darkMode) Color(0x1FFFFFFF) else Color(0xFFE4E8EF)
    val DividerSubtle: Color get() = if (darkMode) Color(0x16FFFFFF) else Color(0xFFEBEEF3)
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF171821),
    onPrimary = AppColors.Gold,
    secondary = AppColors.Gold,
    onSecondary = AppColors.ObsidianOnDark,
    background = Color(0xFFF6F7F9),
    onBackground = Color(0xFF171821),
    surface = Color.White,
    onSurface = Color(0xFF171821),
    surfaceVariant = Color(0xFFF1F2F5),
    onSurfaceVariant = Color(0xFF555C69),
    error = Color(0xFFD02E40),
    onError = Color.White,
    outline = Color(0xFFEBEEF3)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFDA38),
    onPrimary = Color(0xFF171821),
    secondary = Color(0xFFFFDA38),
    onSecondary = Color(0xFF0D0F14),
    background = Color(0xFF0D0F14),
    onBackground = Color(0xFFF4F6FA),
    surface = Color(0xFF171A21),
    onSurface = Color(0xFFF4F6FA),
    surfaceVariant = Color(0xFF1F232C),
    onSurfaceVariant = Color(0xFFB3BBC9),
    error = Color(0xFFFF5A57),
    onError = Color.White,
    outline = Color(0x1FFFFFFF)
)

@Composable
fun XingGeTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    AppColors.darkMode = darkTheme
    val typography = Typography(
        titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, letterSpacing = (-0.3).sp),
        titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary),
        titleSmall = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary),
        bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, color = AppColors.InkPrimary, lineHeight = 20.sp),
        bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, color = AppColors.InkSecondary, lineHeight = 17.sp),
        labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = AppColors.InkSecondary),
        labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = AppColors.InkMuted)
    )
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = typography
    ) {
        // Disable Android 12+ rubber-band stretch overscroll so pages & modules never warp/shift unnaturally
        CompositionLocalProvider(
            LocalOverscrollFactory provides null,
            LocalIsDarkTheme provides darkTheme,
            content = content
        )
    }
}
