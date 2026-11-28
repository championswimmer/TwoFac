package tech.arnav.twofac.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.Font
import twofac.composeapp.generated.resources.Res
import twofac.composeapp.generated.resources.epilogue_bold
import twofac.composeapp.generated.resources.epilogue_medium
import twofac.composeapp.generated.resources.epilogue_regular
import twofac.composeapp.generated.resources.epilogue_semibold
import twofac.composeapp.generated.resources.dm_mono_light
import twofac.composeapp.generated.resources.dm_mono_medium
import twofac.composeapp.generated.resources.dm_mono_regular

/**
 * Bundled, platform-independent fonts (both SIL OFL 1.1, see `licenses/fonts`):
 * - Epilogue: UI text (Regular / Medium / SemiBold / Bold)
 * - DM Mono: OTP codes and other digit-heavy text (Light / Regular / Medium)
 */
object TwoFacFonts {
    val uiFamily: FontFamily
        @Composable get() = FontFamily(
            Font(Res.font.epilogue_regular, FontWeight.Normal),
            Font(Res.font.epilogue_medium, FontWeight.Medium),
            Font(Res.font.epilogue_semibold, FontWeight.SemiBold),
            Font(Res.font.epilogue_bold, FontWeight.Bold),
        )

    val monoFamily: FontFamily
        @Composable get() = FontFamily(
            Font(Res.font.dm_mono_light, FontWeight.Light),
            Font(Res.font.dm_mono_regular, FontWeight.Normal),
            Font(Res.font.dm_mono_medium, FontWeight.Medium),
            Font(Res.font.dm_mono_medium, FontWeight.SemiBold),
            Font(Res.font.dm_mono_medium, FontWeight.Bold),
        )
}

/** Material 3 typography with Epilogue applied and weights tuned for a clear heading hierarchy. */
@Composable
fun twoFacTypography(): Typography {
    val ui = TwoFacFonts.uiFamily
    val base = Typography()
    fun TextStyle.withUiFont(weight: FontWeight? = null) =
        copy(fontFamily = ui, fontWeight = weight ?: fontWeight)

    return Typography(
        displayLarge = base.displayLarge.withUiFont(FontWeight.Bold),
        displayMedium = base.displayMedium.withUiFont(FontWeight.Bold),
        displaySmall = base.displaySmall.withUiFont(FontWeight.SemiBold),
        headlineLarge = base.headlineLarge.withUiFont(FontWeight.Bold),
        headlineMedium = base.headlineMedium.withUiFont(FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.withUiFont(FontWeight.SemiBold),
        titleLarge = base.titleLarge.withUiFont(FontWeight.SemiBold),
        titleMedium = base.titleMedium.withUiFont(FontWeight.SemiBold),
        titleSmall = base.titleSmall.withUiFont(FontWeight.Medium),
        bodyLarge = base.bodyLarge.withUiFont(FontWeight.Normal),
        bodyMedium = base.bodyMedium.withUiFont(FontWeight.Normal),
        bodySmall = base.bodySmall.withUiFont(FontWeight.Normal),
        labelLarge = base.labelLarge.withUiFont(FontWeight.Medium),
        labelMedium = base.labelMedium.withUiFont(FontWeight.Medium),
        labelSmall = base.labelSmall.withUiFont(FontWeight.Medium),
    )
}
