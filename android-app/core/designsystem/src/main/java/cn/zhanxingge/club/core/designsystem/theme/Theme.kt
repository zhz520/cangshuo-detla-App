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

/**
 * 动态双主题色板（支持「墨滴破屏暗黑模式切换」Ink Drop Circular Theme Flip）：
 * 默认亮色曜石极简大厂白灰分层，切换暗黑后自动切换为曜石黑金暗色材质，所有现有页面无需改动引用即可丝滑切换。
 */
object AppColors {
    var darkMode by mutableStateOf(false)

    val BgSurface: Color get() = if (darkMode) Color(0xFF171A21) else Color(0xFFFFFFFF)
    val BgCanvas: Color get() = if (darkMode) Color(0xFF0D0F14) else Color(0xFFFFFFFF)
    val BgInput: Color get() = if (darkMode) Color(0xFF20242E) else Color(0xFFF6F8FB)
    val BgSoftField: Color get() = if (darkMode) Color(0xFF1D212B) else Color(0xFFF6F8FB)
    val CardRimTop: Color get() = if (darkMode) Color(0x28FFFFFF) else Color(0xFFFFFFFF)
    val CardRimBottom: Color get() = if (darkMode) Color(0x0AFFFFFF) else Color(0x1418223A)
    val CardShadow: Color get() = if (darkMode) Color(0x66000000) else Color(0x1C1C274C)
    val BgDarkHero = Color(0xFF141720)
    val BgDarkDeep = Color(0xFF0E1016)

    val InkPrimary: Color get() = if (darkMode) Color(0xFFF4F6FA) else Color(0xFF14161A)
    val InkSecondary: Color get() = if (darkMode) Color(0xFFB3BBC9) else Color(0xFF555C69)
    val InkMuted: Color get() = if (darkMode) Color(0xFF7D8596) else Color(0xFF697487)

    val Obsidian: Color get() = if (darkMode) Color(0xFFE5C07B) else Color(0xFF15171C)
    val ObsidianOnDark = Color(0xFF15171C)
    val ObsidianHover: Color get() = if (darkMode) Color(0xFFF0D08E) else Color(0xFF232730)
    val Gold = Color(0xFFE5C07B)
    val GoldSoft = Color(0xFFF3D79B)
    val GoldText: Color get() = if (darkMode) Color(0xFFF3D79B) else Color(0xFF9A6E1F)

    val Crimson = Color(0xFFD02E40)
    val Emerald = Color(0xFF16A34A)
    val EmeraldText: Color get() = if (darkMode) Color(0xFF4ADE80) else Color(0xFF15803D)
    val FocusBlue = Color(0xFF2861DB)
    val VoiceBlue: Color get() = if (darkMode) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val Amber = Color(0xFFD97706)
    val AmberText: Color get() = if (darkMode) Color(0xFFFBBF24) else Color(0xFFB45309)

    val TintRed: Color get() = if (darkMode) Color(0x2AE53935) else Color(0xFFFFF1F0)
    val TintBlue: Color get() = if (darkMode) Color(0x2A3B82F6) else Color(0xFFEFF5FF)
    val TintGreen: Color get() = if (darkMode) Color(0x2A22C55E) else Color(0xFFECFDF3)
    val TintAmber: Color get() = if (darkMode) Color(0x2AF59E0B) else Color(0xFFFFF7E6)
    val TintGold = Color(0x30E5C07B)

    val BorderHairline: Color get() = if (darkMode) Color(0x1FFFFFFF) else Color(0xFFE4E8EF)
    val DividerSubtle: Color get() = if (darkMode) Color(0x16FFFFFF) else Color(0xFFEBEEF3)
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF15171C),
    onPrimary = Color.White,
    secondary = Color(0xFF2861DB),
    onSecondary = Color.White,
    background = Color.White,
    onBackground = Color(0xFF14161A),
    surface = Color.White,
    onSurface = Color(0xFF14161A),
    surfaceVariant = Color(0xFFF6F8FB),
    onSurfaceVariant = Color(0xFF555C69),
    error = Color(0xFFD02E40),
    onError = Color.White,
    outline = Color(0xFFEBECEF)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFE5C07B),
    onPrimary = Color(0xFF15171C),
    secondary = Color(0xFF60A5FA),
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
        titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary, letterSpacing = (-0.4).sp),
        titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, color = AppColors.InkPrimary),
        titleSmall = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, color = AppColors.InkPrimary),
        bodyMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, color = AppColors.InkPrimary, lineHeight = 22.sp),
        bodySmall = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, color = AppColors.InkSecondary, lineHeight = 19.sp),
        labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = AppColors.InkSecondary),
        labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, color = AppColors.InkMuted)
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
