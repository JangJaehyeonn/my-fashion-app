package com.fashionapp.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// FR-41 pastel palette (docs/design/ui-spec.md '파스텔 색 테마'): near-white surfaces, gradients only as accents.
object WearonColors {
    val Ink = Color(0xFF2A1B33)          // body text, selected chip background
    val Ivory = Color(0xFFFDFBFE)        // app background
    val White = Color(0xFFFFFFFF)        // card surface
    val Beige = Color(0xFFF7F4F8)        // clothes photo / collage background (low saturation keeps clothes colors true)
    val BeigeDeep = Color(0xFFD9C7E6)    // indicators, unselected dots
    val Line = Color(0xFFEDE4F2)         // dividers, chip borders
    val SubText = Color(0xFF6B5A75)      // secondary text (never on HeroGradient)
    val Accent = Color(0xFF6B21A8)       // emphasis badges and borders, selected tab
    val Primary = Color(0xFF7E22CE)      // filled primary button (solid), BUY badge background
    val TintLavender = Color(0xFFF3E8FF) // tag chip background
    val TintPink = Color(0xFFFBE1F0)     // tag chip background, weather card gradient end
    val WeatherStart = Color(0xFFEBDDFB) // weather card gradient start
    val LogoOn = Color(0xFF5B1F8A)       // "on" of the login logo
    val Error = Color(0xFFC62828)        // error text and destructive actions
    val KakaoYellow = Color(0xFFFEE500)  // Kakao login brand color
    val GuideLavender = Color(0xFFC9A2F7) // FR-45 camera body silhouette guide (dashed)
    val CheckMint = Color(0xFFA6E8B8)    // FR-45 camera status chip when the check passes (연두)
    val CandidatePink = Color(0xFFBE185D) // FR-49 '살까 고민 중' badge, candidate slot border and chip dot
    val SkinLight = Color(0xFFF6DCC7)   // FR-46 avatar skin tone circles
    val SkinMedium = Color(0xFFD9A882)
    val SkinDeep = Color(0xFF8D5B3E)

    /** 135° gradient: login top area, +N combo block. Only Ink text goes on it. */
    val HeroGradient = listOf(Color(0xFFC9A2F7), Color(0xFFF3A9D6), Color(0xFFA6E8B8))

    /** 90° gradient: filled primary buttons. Only White text goes on it. */
    val ButtonGradient = listOf(Primary, Color(0xFFBE185D))

    /** Weather card gradient (#EBDDFB → #FBE1F0). */
    val WeatherGradient = listOf(WeatherStart, TintPink)
}

/** Brushes for the gradient tokens in [WearonColors]. */
object WearonBrushes {
    /** Top-left to bottom-right (135°). */
    val Hero: Brush get() = Brush.linearGradient(WearonColors.HeroGradient)

    /** Left to right (90°). */
    val Button: Brush get() = Brush.horizontalGradient(WearonColors.ButtonGradient)

    val Weather: Brush get() = Brush.linearGradient(WearonColors.WeatherGradient)
}

/** Swatch colors for the clothes color names shown in the closet (not theme colors, so kept here as data). */
object ClothesSwatches {
    private val byName: Map<String, Color> = mapOf(
        "블랙" to Color(0xFF1A1A1A),
        "화이트" to Color(0xFFFFFFFF),
        "아이보리" to Color(0xFFF6F0E3),
        "크림" to Color(0xFFF6F0E3),
        "그레이" to Color(0xFF9E9E9E),
        "차콜" to Color(0xFF4A4A4A),
        "네이비" to Color(0xFF1F2A44),
        "블루" to Color(0xFF3B6FD8),
        "스카이블루" to Color(0xFF8EC5EC),
        "하늘색" to Color(0xFF8EC5EC),
        "베이지" to Color(0xFFD9C7A7),
        "브라운" to Color(0xFF7A5230),
        "카키" to Color(0xFF7A7A4A),
        "그린" to Color(0xFF3F8F5A),
        "레드" to Color(0xFFD64545),
        "핑크" to Color(0xFFF2A7B8),
        "옐로우" to Color(0xFFF2D14B),
        "오렌지" to Color(0xFFF08A3C),
        "퍼플" to Color(0xFF8A5CC2),
    )

    /** null when the name is not in the list (the closet then shows text only). */
    fun of(name: String): Color? = byName[name]
}

// Cards 16dp, photos 12dp, filled buttons·chips·badges pill-shaped (FR-41).
object WearonShapes {
    val Image = RoundedCornerShape(12.dp)
    val Card = RoundedCornerShape(16.dp)
    val Pill = RoundedCornerShape(percent = 50)
    val Sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
}

private val ColorScheme = lightColorScheme(
    primary = WearonColors.Primary,
    onPrimary = WearonColors.White,
    secondary = WearonColors.BeigeDeep,
    background = WearonColors.Ivory,
    surface = WearonColors.White,
    onBackground = WearonColors.Ink,
    onSurface = WearonColors.Ink,
    outline = WearonColors.Line,
    error = WearonColors.Error,
)

// 기본 산세리프(한글은 시스템 Noto Sans CJK)에 자간을 살짝 좁혀 정돈된 인상으로
private val Sans = FontFamily.SansSerif
private val WearonTypography = Typography(
    headlineMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.6).sp),
    titleLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = (-0.4).sp),
    titleMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = 16.sp, letterSpacing = (-0.3).sp),
    bodyLarge = TextStyle(fontFamily = Sans, fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = (-0.2).sp),
    bodyMedium = TextStyle(fontFamily = Sans, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = (-0.2).sp),
    bodySmall = TextStyle(fontFamily = Sans, fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = (-0.1).sp),
    labelLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, letterSpacing = (-0.2).sp),
    labelMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = (-0.1).sp),
)

@Composable
fun FashionAppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ColorScheme,
        typography = WearonTypography,
        content = content
    )
}
