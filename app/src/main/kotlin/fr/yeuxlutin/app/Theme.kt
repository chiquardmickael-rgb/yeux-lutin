package fr.yeuxlutin.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.Font

/** Même palette que Cap Poids et Planimètre. Le corail est réservé aux alertes. */
@Immutable
data class Couleurs(
    val isDark: Boolean,
    val background: Color,
    val glow: Color,
    val card: Color,
    val cardEdge: Color,
    val text: Color,
    val muted: Color,
    val mint: Color,
    val cyan: Color,
    val violet: Color,
    val coral: Color
)

private val Night = Couleurs(
    isDark = true,
    background = Color(0xFF071122),
    glow = Color(0xFF12345A),
    card = Color(0xCC0F1F38),
    cardEdge = Color(0x335FE3FF),
    text = Color(0xFFEAF4FB),
    muted = Color(0xFFA3B7CC),
    mint = Color(0xFF3DF5C0),
    cyan = Color(0xFF38C8FF),
    violet = Color(0xFFA6B1FF),
    coral = Color(0xFFFF9E8A)
)

private val Day = Couleurs(
    isDark = false,
    background = Color(0xFFEFF5F9),
    glow = Color(0xFFCDEAF2),
    card = Color(0xF2FFFFFF),
    cardEdge = Color(0x33127A8C),
    text = Color(0xFF0B1E33),
    muted = Color(0xFF46596E),
    mint = Color(0xFF00745A),
    cyan = Color(0xFF006C94),
    violet = Color(0xFF4A55B8),
    coral = Color(0xFFB3341C)
)

val LocalCouleurs = staticCompositionLocalOf { Night }

private fun typography(): Typography {
    val grotesk = FontFamily(
        Font(R.font.grotesk_medium, FontWeight.Medium),
        Font(R.font.grotesk_semibold, FontWeight.SemiBold),
        Font(R.font.grotesk_bold, FontWeight.Bold)
    )
    val inter = FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold)
    )
    return Typography(
        headlineLarge = TextStyle(fontFamily = grotesk, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp),
        headlineSmall = TextStyle(fontFamily = grotesk, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
        titleMedium = TextStyle(fontFamily = grotesk, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
        bodyLarge = TextStyle(fontFamily = inter, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = TextStyle(fontFamily = inter, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
        bodySmall = TextStyle(fontFamily = inter, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp),
        // Style des boutons : centré quand le texte passe sur deux lignes.
        labelLarge = TextStyle(fontFamily = inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, textAlign = TextAlign.Center),
        labelMedium = TextStyle(fontFamily = inter, fontWeight = FontWeight.Medium, fontSize = 12.sp)
    )
}

@Composable
fun ThemeLutin(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (dark) Night else Day
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.mint, onPrimary = Color(0xFF00251B), secondary = c.cyan, background = c.background, onBackground = c.text,
            surface = Color(0xFF0C1A30), onSurface = c.text, surfaceVariant = Color(0xFF162942), onSurfaceVariant = c.muted,
            surfaceContainer = Color(0xFF0C1A30), surfaceContainerHigh = Color(0xFF12233D), secondaryContainer = Color(0xFF123F4B), onSecondaryContainer = c.mint, error = c.coral
        )
    } else {
        lightColorScheme(
            primary = c.mint, onPrimary = Color.White, secondary = c.cyan, background = c.background, onBackground = c.text,
            surface = Color.White, onSurface = c.text, surfaceVariant = Color(0xFFDCE8EF), onSurfaceVariant = c.muted,
            surfaceContainer = Color.White, surfaceContainerHigh = Color.White, secondaryContainer = Color(0xFFC9EEE4), onSecondaryContainer = Color(0xFF00513F), error = c.coral
        )
    }
    CompositionLocalProvider(LocalCouleurs provides c) {
        MaterialTheme(colorScheme = scheme, typography = typography(), content = content)
    }
}
