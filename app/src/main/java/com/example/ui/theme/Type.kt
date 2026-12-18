package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val PlusJakartaSansFamily: FontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans_regular, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans_medium, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans_bold, FontWeight.Bold),
    Font(R.font.plus_jakarta_sans_extrabold, FontWeight.ExtraBold)
)

/** Montserrat header typeface for all screen & section headers ("Good morning", Library, Create, etc.). */
val MontserratFamily: FontFamily = FontFamily(
    Font(R.font.montserrat_regular, FontWeight.Normal),
    Font(R.font.montserrat_medium, FontWeight.Medium),
    Font(R.font.montserrat_semibold, FontWeight.SemiBold),
    Font(R.font.montserrat_bold, FontWeight.Bold),
    Font(R.font.montserrat_extrabold, FontWeight.ExtraBold)
)

/** Material 3 Expressive variable Roboto Flex family across UI weights. */
@OptIn(ExperimentalTextApi::class)
val RobotoFlexFamily: FontFamily = FontFamily(
    Font(
        resId = R.font.roboto_flex,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400))
    ),
    Font(
        resId = R.font.roboto_flex,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500))
    ),
    Font(
        resId = R.font.roboto_flex,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600))
    ),
    Font(
        resId = R.font.roboto_flex,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700))
    ),
    Font(
        resId = R.font.roboto_flex,
        weight = FontWeight.ExtraBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(800))
    )
)

/** Old name, kept so any remaining reference still compiles. */
val SyneFontFamily: FontFamily = PlusJakartaSansFamily

private fun buildPulseTypography(headerFamily: FontFamily, bodyFamily: FontFamily): Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = headerFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 44.sp,
        lineHeight = 48.sp,
        letterSpacing = (-1.4).sp
    ),
    displayMedium = TextStyle(
        fontFamily = headerFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 40.sp,
        lineHeight = 44.sp,
        letterSpacing = (-1.3).sp
    ),
    displaySmall = TextStyle(
        fontFamily = headerFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 32.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.9).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = headerFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.7).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = headerFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = headerFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.4).sp
    ),
    titleLarge = TextStyle(
        fontFamily = headerFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 21.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.1).sp
    ),
    titleSmall = TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.1.sp
    ),
    bodySmall = TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.1.sp
    ),
    labelLarge = TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontFamily = bodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.3.sp
    )
)

private fun Typography.withBoldWeights(): Typography = copy(
    headlineMedium = headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
    headlineSmall = headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
    titleLarge = titleLarge.copy(fontWeight = FontWeight.ExtraBold),
    titleMedium = titleMedium.copy(fontWeight = FontWeight.Bold),
    titleSmall = titleSmall.copy(fontWeight = FontWeight.Bold),
    bodyLarge = bodyLarge.copy(fontWeight = FontWeight.Medium),
    bodyMedium = bodyMedium.copy(fontWeight = FontWeight.Medium),
    bodySmall = bodySmall.copy(fontWeight = FontWeight.Medium),
    labelLarge = labelLarge.copy(fontWeight = FontWeight.Bold),
    labelMedium = labelMedium.copy(fontWeight = FontWeight.Bold),
    labelSmall = labelSmall.copy(fontWeight = FontWeight.Bold)
)

val PulseTypography = buildPulseTypography(headerFamily = MontserratFamily, bodyFamily = PlusJakartaSansFamily)
val BoldPulseTypography = PulseTypography.withBoldWeights()

val ExpressiveTypography = buildPulseTypography(headerFamily = MontserratFamily, bodyFamily = RobotoFlexFamily)
val BoldExpressiveTypography = ExpressiveTypography.withBoldWeights()

fun getPulseTypography(useBoldFonts: Boolean, material3Ui: Boolean = false): Typography = when {
    material3Ui && useBoldFonts -> BoldExpressiveTypography
    material3Ui -> ExpressiveTypography
    useBoldFonts -> BoldPulseTypography
    else -> PulseTypography
}

// ---------------------------------------------------------------------------------------------
// Legacy scale (system font). The floating navbar dock is wrapped in this so its labels, and the mini player
// inside it, look exactly as they did before the redesign.
// ---------------------------------------------------------------------------------------------

private val LegacyFamily: FontFamily = FontFamily.Default

private val LegacyPulseTypography = Typography(
    displayLarge = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-0.8).sp),
    displaySmall = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp),
    headlineMedium = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = 0.sp),
    titleMedium = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
    titleSmall = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.1.sp),
    bodyMedium = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.15.sp),
    bodySmall = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp),
    labelLarge = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.3.sp),
    labelMedium = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.6.sp),
    labelSmall = TextStyle(fontFamily = LegacyFamily, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 0.8.sp)
)

private val LegacyBoldPulseTypography = Typography(
    displayLarge = LegacyPulseTypography.displayLarge.copy(fontWeight = FontWeight.Black),
    displaySmall = LegacyPulseTypography.displaySmall.copy(fontWeight = FontWeight.Black),
    headlineLarge = LegacyPulseTypography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
    headlineMedium = LegacyPulseTypography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
    titleLarge = LegacyPulseTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = LegacyPulseTypography.titleMedium.copy(fontWeight = FontWeight.Bold),
    titleSmall = LegacyPulseTypography.titleSmall.copy(fontWeight = FontWeight.Bold),
    bodyLarge = LegacyPulseTypography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
    bodyMedium = LegacyPulseTypography.bodyMedium.copy(fontWeight = FontWeight.Medium),
    bodySmall = LegacyPulseTypography.bodySmall.copy(fontWeight = FontWeight.Medium),
    labelLarge = LegacyPulseTypography.labelLarge.copy(fontWeight = FontWeight.Bold),
    labelMedium = LegacyPulseTypography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = LegacyPulseTypography.labelSmall.copy(fontWeight = FontWeight.Bold)
)

fun getLegacyTypography(useBoldFonts: Boolean): Typography =
    if (useBoldFonts) LegacyBoldPulseTypography else LegacyPulseTypography
