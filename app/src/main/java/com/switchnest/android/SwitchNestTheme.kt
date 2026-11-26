package com.switchnest.android

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class NestThemeMode { SYSTEM, DARK, LIGHT }

private val Night = darkColorScheme(
    primary = Color(0xFF54E6A6), onPrimary = Color(0xFF003824),
    primaryContainer = Color(0xFF174C38), onPrimaryContainer = Color(0xFFB5F9D7),
    secondary = Color(0xFFA8C4D7), onSecondary = Color(0xFF153344),
    secondaryContainer = Color(0xFF253B4C), onSecondaryContainer = Color(0xFFD3E8F5),
    tertiary = Color(0xFFF5C66D), onTertiary = Color(0xFF412D00),
    background = Color(0xFF0C111B), onBackground = Color(0xFFE8EEF5),
    surface = Color(0xFF121B28), onSurface = Color(0xFFE8EEF5),
    surfaceVariant = Color(0xFF253344), onSurfaceVariant = Color(0xFFB7C5D4),
    surfaceContainer = Color(0xFF182230), surfaceContainerHigh = Color(0xFF1C2938),
    outline = Color(0xFF8193A5), outlineVariant = Color(0xFF3B4B5D),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)
private val Day = lightColorScheme(
    primary = Color(0xFF006B48), onPrimary = Color.White,
    primaryContainer = Color(0xFFC0F5DA), onPrimaryContainer = Color(0xFF003824),
    secondary = Color(0xFF395C70), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD8EAF5), onSecondaryContainer = Color(0xFF153344),
    tertiary = Color(0xFF805600), onTertiary = Color.White,
    background = Color(0xFFF4F7FA), onBackground = Color(0xFF172331),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF172331),
    surfaceVariant = Color(0xFFE0E8EF), onSurfaceVariant = Color(0xFF435365),
    surfaceContainer = Color(0xFFEDF2F6), surfaceContainerHigh = Color(0xFFE5EBF1),
    outline = Color(0xFF647587), outlineVariant = Color(0xFFCBD5DF),
    error = Color(0xFFBA1A1A), onError = Color.White
)
private val NestShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)
private val NestTypography = Typography(
    headlineLarge = TextStyle(fontSize=32.sp,lineHeight=40.sp,fontWeight=FontWeight.Bold),
    headlineMedium = TextStyle(fontSize=26.sp,lineHeight=34.sp,fontWeight=FontWeight.SemiBold),
    titleLarge = TextStyle(fontFamily=FontFamily.SansSerif,fontSize=22.sp,lineHeight=28.sp,fontWeight=FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize=16.sp,lineHeight=24.sp,fontWeight=FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize=16.sp,lineHeight=24.sp),
    bodyMedium = TextStyle(fontSize=14.sp,lineHeight=21.sp),
    labelLarge = TextStyle(fontSize=14.sp,lineHeight=20.sp,fontWeight=FontWeight.Medium)
)
@Composable
fun SwitchNestTheme(mode: NestThemeMode, content: @Composable () -> Unit) {
    val dark = when(mode) {
        NestThemeMode.SYSTEM -> isSystemInDarkTheme()
        NestThemeMode.DARK -> true
        NestThemeMode.LIGHT -> false
    }
    MaterialTheme(colorScheme=if(dark) Night else Day, typography=NestTypography, shapes=NestShapes, content=content)
}

@Composable
fun NestPageTitle(title:String,modifier:Modifier=Modifier) {
    Text(title,modifier=modifier,style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.primary,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}
