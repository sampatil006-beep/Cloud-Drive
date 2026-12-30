package com.glarry.filemanager.feature.splash

import android.app.Activity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.glarry.filemanager.core.design.ThemeMode
import com.glarry.filemanager.core.design.ThemePreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SkyTop = Color(0xFF3399FF)
private val SkyMid = Color(0xFF1464F6)
private val SkyDeep = Color(0xFF0A47E8)

private val SmoothEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Clean, balanced splash modeled on the user's reference video around GLARRY's original folder mark:
 *  - Upper blue sky wash with white monoline folder drawing + crisp "GLARRY" wordmark.
 *  - Balanced lower fade with concise dark tagline, sleek elevated pill showing subtle progress,
 *    and quiet privacy/cloud footer line — feels complete without clutter.
 */
@Composable
fun GlarrySplashScreen(onFinished: () -> Unit) {
    val mode by ThemePreferences.mode.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val dark = when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT, ThemeMode.MARK_LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED, ThemeMode.MARK_DARK -> true
    }

    val baseSurface = when (mode) {
        ThemeMode.AMOLED -> Color(0xFF000000)
        ThemeMode.MARK_LIGHT -> Color(0xFFFAF4F2)
        ThemeMode.MARK_DARK -> Color(0xFF171312)
        else -> if (dark) Color(0xFF0E1014) else Color(0xFFFFFFFF)
    }
    val taglineColor = when (mode) {
        ThemeMode.MARK_LIGHT -> Color(0xFF2C2220)
        ThemeMode.MARK_DARK -> Color(0xFFF5ECE9)
        else -> if (dark) Color(0xFFF1F3F4) else Color(0xFF111827)
    }
    val footerColor = when (mode) {
        ThemeMode.MARK_LIGHT -> Color(0xFF6E5D58)
        ThemeMode.MARK_DARK -> Color(0xFFB8A6A0)
        else -> if (dark) Color(0xFF8A94A6) else Color(0xFF6B7280)
    }
    val pillBg = when (mode) {
        ThemeMode.MARK_LIGHT -> Color(0xFFF6DDD7)
        ThemeMode.MARK_DARK -> Color(0xFF241D1B)
        else -> if (dark) Color(0xFF1A1F28) else Color(0xFFFFFFFF)
    }
    val pillBorder = when (mode) {
        ThemeMode.MARK_LIGHT -> Color(0xFFDECAC3)
        ThemeMode.MARK_DARK -> Color(0xFF453834)
        else -> if (dark) Color(0xFF2A313E) else Color(0xFFE8ECF2)
    }
    val pillText = when (mode) {
        ThemeMode.MARK_LIGHT -> Color(0xFF2C2220)
        ThemeMode.MARK_DARK -> Color(0xFFF5ECE9)
        else -> if (dark) Color(0xFFE8EAED) else Color(0xFF111827)
    }

    val view = LocalView.current
    DisposableEffect(view, dark) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevLightStatus = controller?.isAppearanceLightStatusBars ?: !dark
        @Suppress("DEPRECATION")
        val prevStatusColor = window?.statusBarColor
        if (window != null && controller != null) {
            @Suppress("DEPRECATION")
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            controller.isAppearanceLightStatusBars = false
        }
        onDispose {
            if (window != null && controller != null) {
                @Suppress("DEPRECATION")
                if (prevStatusColor != null) window.statusBarColor = prevStatusColor
                controller.isAppearanceLightStatusBars = prevLightStatus
            }
        }
    }

    val scope = rememberCoroutineScope()
    val washProgress = remember { Animatable(0f) }
    val contourProgress = remember { Animatable(0f) }
    val logoAlpha = remember { Animatable(0f) }
    val bar1 = remember { Animatable(0f) }
    val bar2 = remember { Animatable(0f) }
    val bar3 = remember { Animatable(0f) }
    val wordAlpha = remember { Animatable(0f) }
    val wordShift = remember { Animatable(12f) }
    val lockupLift = remember { Animatable(0f) }
    val lowerAlpha = remember { Animatable(0f) }
    val lowerShift = remember { Animatable(18f) }
    val barProgress = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    val finishing = remember { booleanArrayOf(false) }

    suspend fun playExit() {
        if (finishing[0]) return
        finishing[0] = true
        exitAlpha.animateTo(0f, tween(300, easing = FastOutSlowInEasing))
        onFinished()
    }

    LaunchedEffect(Unit) {
        // 1. Soft blue gradient washes down from top
        launch { washProgress.animateTo(1f, tween(680, easing = SmoothEase)) }

        // 2. Original folder contour draws in crisp white monoline stroke
        launch {
            delay(280)
            launch { logoAlpha.animateTo(1f, tween(360, easing = FastOutSlowInEasing)) }
            contourProgress.animateTo(1f, tween(640, easing = SmoothEase))
        }

        // 3. Signature 3 horizontal lines sweep left-to-right
        launch { delay(560); bar1.animateTo(1f, tween(250, easing = SmoothEase)) }
        launch { delay(650); bar2.animateTo(1f, tween(280, easing = SmoothEase)) }
        launch { delay(750); bar3.animateTo(1f, tween(260, easing = SmoothEase)) }

        // 4. Clean wordmark fades right below the mark
        launch {
            delay(820)
            launch { wordAlpha.animateTo(1f, tween(380, easing = FastOutSlowInEasing)) }
            wordShift.animateTo(0f, tween(440, easing = SmoothEase))
        }

        // 5. Lockup glides up while tagline, elevated pill & quiet footer settle smoothly below
        launch {
            delay(1080)
            launch { lockupLift.animateTo(-72f, tween(580, easing = SmoothEase)) }
            launch {
                delay(120)
                launch { lowerAlpha.animateTo(1f, tween(440, easing = FastOutSlowInEasing)) }
                lowerShift.animateTo(0f, tween(520, easing = SmoothEase))
            }
        }

        // 6. Smooth slim progress glide inside the bottom pill
        launch {
            delay(1180)
            barProgress.animateTo(1f, tween(1350, easing = FastOutSlowInEasing))
        }

        delay(2650)
        playExit()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = exitAlpha.value }
            .background(baseSurface)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                scope.launch { playExit() }
            }
    ) {
        // Organic full-bleed blue sky wash fading cleanly into the base surface
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val p = washProgress.value
            if (p > 0f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to SkyTop.copy(alpha = p),
                        0.30f to SkyMid.copy(alpha = p),
                        0.48f to SkyDeep.copy(alpha = p * 0.96f),
                        0.68f to SkyMid.copy(alpha = p * 0.25f),
                        0.80f to Color.Transparent,
                        startY = -h * 0.12f * (1f - p),
                        endY = h * (0.42f + 0.42f * p)
                    )
                )

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            SkyDeep.copy(alpha = 0.56f * p),
                            SkyMid.copy(alpha = 0.20f * p),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.16f, h * 0.40f),
                        radius = w * 0.95f
                    ),
                    center = Offset(w * 0.16f, h * 0.40f),
                    radius = w * 0.95f
                )

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            SkyTop.copy(alpha = 0.42f * p),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.86f, h * 0.14f),
                        radius = w * 0.78f
                    ),
                    center = Offset(w * 0.86f, h * 0.14f),
                    radius = w * 0.78f
                )
            }
        }

        // Centered folder mark + wordmark lockup gliding smoothly upward into the upper blue zone
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    translationY = (-30.dp.toPx()) + (lockupLift.value * density)
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Canvas(
                modifier = Modifier
                    .size(width = 86.dp, height = 70.dp)
                    .graphicsLayer { alpha = 0.55f + 0.45f * logoAlpha.value }
            ) {
                drawMonolineFolder(
                    contour = contourProgress.value,
                    bar1 = bar1.value,
                    bar2 = bar2.value,
                    bar3 = bar3.value
                )
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = "CLOUD",
                color = Color.White,
                fontSize = 31.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.SansSerif,
                letterSpacing = (-0.3).sp,
                modifier = Modifier.graphicsLayer {
                    alpha = wordAlpha.value
                    translationY = wordShift.value * density
                }
            )
        }

        // Balanced lower composition: crisp headline + sleek white/dark elevated pill + quiet footer
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp)
                .padding(bottom = 36.dp)
                .graphicsLayer {
                    alpha = lowerAlpha.value
                    translationY = lowerShift.value * density
                },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "All your files & Drive,\nbeautifully organized",
                color = taglineColor,
                fontSize = 21.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.SansSerif,
                letterSpacing = (-0.35).sp,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(10.dp))

            Text(
                text = "Fast local browsing, gallery, audio player\nand multi-account Google Drive.",
                color = footerColor,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Normal,
                fontFamily = FontFamily.SansSerif,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(28.dp))

            // Clean elevated pill matching the reference video's lower anchor
            Surface(
                onClick = { scope.launch { playExit() } },
                shape = RoundedCornerShape(999.dp),
                color = pillBg,
                border = BorderStroke(1.dp, pillBorder),
                shadowElevation = if (dark) 0.dp else 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Open CLOUD",
                        color = pillText,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.SansSerif
                    )
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(3.5.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (dark) Color(0xFF2D3545) else Color(0xFFE5EAF2))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(barProgress.value)
                                .height(3.5.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(SkyMid)
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = "Private on-device  •  Secure Google sign-in",
                color = footerColor,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.SansSerif,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Draws the exact original GLARRY folder icon as a clean, crisp pure-white monoline mark.
 */
private fun DrawScope.drawMonolineFolder(
    contour: Float,
    bar1: Float,
    bar2: Float,
    bar3: Float
) {
    val minX = 28f
    val minY = 32f
    val spanX = 52f
    val spanY = 42f
    val strokePx = 4.8.dp.toPx()
    val pad = strokePx / 2f
    val scale = minOf((size.width - pad * 2f) / spanX, (size.height - pad * 2f) / spanY)
    val ox = (size.width - spanX * scale) / 2f
    val oy = (size.height - spanY * scale) / 2f

    fun px(x: Float) = ox + (x - minX) * scale
    fun py(y: Float) = oy + (y - minY) * scale

    val outline = Path().apply {
        moveTo(px(32f), py(32f))
        lineTo(px(50f), py(32f))
        lineTo(px(56f), py(38f))
        lineTo(px(76f), py(38f))
        cubicTo(px(78.2f), py(38f), px(80f), py(39.8f), px(80f), py(42f))
        lineTo(px(80f), py(70f))
        cubicTo(px(80f), py(72.2f), px(78.2f), py(74f), px(76f), py(74f))
        lineTo(px(32f), py(74f))
        cubicTo(px(29.8f), py(74f), px(28f), py(72.2f), px(28f), py(70f))
        lineTo(px(28f), py(36f))
        cubicTo(px(28f), py(33.8f), px(29.8f), py(32f), px(32f), py(32f))
        close()
    }

    if (contour > 0f) {
        val measure = PathMeasure().apply { setPath(outline, false) }
        val seg = Path()
        measure.getSegment(0f, measure.length * contour, seg, true)
        drawPath(
            path = seg,
            color = Color.White,
            style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    val barStroke = 4.0.dp.toPx()
    if (bar1 > 0f) {
        drawLine(
            color = Color.White,
            start = Offset(px(46f), py(48.5f)),
            end = Offset(px(46f + 13f * bar1), py(48.5f)),
            strokeWidth = barStroke,
            cap = StrokeCap.Round
        )
    }
    if (bar2 > 0f) {
        drawLine(
            color = Color.White,
            start = Offset(px(46f), py(56.5f)),
            end = Offset(px(46f + 22f * bar2), py(56.5f)),
            strokeWidth = barStroke,
            cap = StrokeCap.Round
        )
    }
    if (bar3 > 0f) {
        drawLine(
            color = Color.White,
            start = Offset(px(46f), py(64.5f)),
            end = Offset(px(46f + 17f * bar3), py(64.5f)),
            strokeWidth = barStroke,
            cap = StrokeCap.Round
        )
    }
}
