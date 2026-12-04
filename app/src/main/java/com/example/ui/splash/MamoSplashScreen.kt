package com.example.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.DisplayFontFamily
import com.example.ui.theme.ElectricBlueAccent
import com.example.ui.theme.ElectricBlueGlow
import com.example.ui.theme.SplashMidnight
import com.example.ui.theme.TitaniumHighlight
import com.example.ui.theme.TitaniumShadow
import com.example.ui.theme.TitaniumSilver
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class MetallicParticle(
    val startAngle: Float,
    val startRadiusFactor: Float,
    val targetNormX: Float,
    val targetNormY: Float,
    val radiusDp: Float,
    val isBlueAccent: Boolean
)

/**
 * Cinematic 60 FPS "Birth of MAMO" Splash Screen.
 * - Background: Deep midnight black (#080B12)
 * - Phase 1 (0.00 - 0.25): Metallic particles & precision geometric engineering guides emerge
 * - Phase 2 (0.25 - 0.62): Particles converge & geometric strokes assemble M A M O
 * - Phase 3 (0.62 - 0.78): Brushed titanium 3D metallic fill locks in with electric blue highlights
 * - Phase 4 (0.78 - 0.90): "FILES" fades in cleanly below with architectural letter spacing
 * - Phase 5 (0.90 - 1.00): Subtle specular light sweep travels across logo before smooth handoff
 */
@Composable
fun MamoSplashScreen(onFinished: () -> Unit) {
    val masterProgress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        masterProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 3400, easing = LinearEasing)
        )
        delay(120)
        onFinished()
    }

    val particles = remember {
        val anchorPoints = listOf(
            0.08f to 0.72f, 0.08f to 0.28f, 0.16f to 0.54f, 0.24f to 0.28f, 0.24f to 0.72f, // M
            0.31f to 0.72f, 0.39f to 0.28f, 0.47f to 0.72f, 0.39f to 0.56f,                 // A
            0.54f to 0.72f, 0.54f to 0.28f, 0.62f to 0.54f, 0.70f to 0.28f, 0.70f to 0.72f, // M
            0.78f to 0.50f, 0.85f to 0.28f, 0.92f to 0.50f, 0.85f to 0.72f                  // O
        )
        List(48) { idx ->
            val target = anchorPoints[idx % anchorPoints.size]
            val jitterX = ((idx * 17) % 9 - 4) * 0.005f
            val jitterY = ((idx * 31) % 9 - 4) * 0.006f
            MetallicParticle(
                startAngle = (idx * 137.5f) * (PI.toFloat() / 180f),
                startRadiusFactor = 0.25f + ((idx % 7) * 0.09f),
                targetNormX = target.first + jitterX,
                targetNormY = target.second + jitterY,
                radiusDp = 1.2f + (idx % 3) * 0.65f,
                isBlueAccent = idx % 6 == 0
            )
        }
    }

    // Force LTR inside Splash so M-A-M-O brand mark is never mirrored in RTL locales
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SplashMidnight),
            contentAlignment = Alignment.Center
        ) {
            val p = masterProgress.value

            val gridAlpha = (p / 0.22f).coerceIn(0f, 1f) * (1f - ((p - 0.68f) / 0.16f).coerceIn(0f, 1f) * 0.7f)
            val strokeProgress = FastOutSlowInEasing.transform(((p - 0.16f) / 0.44f).coerceIn(0f, 1f))
            val solidMetalAlpha = FastOutSlowInEasing.transform(((p - 0.55f) / 0.18f).coerceIn(0f, 1f))
            val filesAlpha = FastOutSlowInEasing.transform(((p - 0.72f) / 0.14f).coerceIn(0f, 1f))
            val sweepProgress = ((p - 0.84f) / 0.14f).coerceIn(0f, 1f)
            val particleGather = FastOutSlowInEasing.transform(((p - 0.06f) / 0.48f).coerceIn(0f, 1f))
            val particleFadeOut = 1f - FastOutSlowInEasing.transform(((p - 0.56f) / 0.14f).coerceIn(0f, 1f))

            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val logoWidth = minOf(maxWidth * 0.78f, 360.dp)
                val logoHeight = logoWidth * 0.34f

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Canvas(
                        modifier = Modifier.size(width = logoWidth, height = logoHeight)
                    ) {
                        val w = size.width
                        val h = size.height

                        // Soft studio radial lighting behind emblem
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    ElectricBlueAccent.copy(alpha = 0.12f * (0.4f + solidMetalAlpha * 0.6f)),
                                    TitaniumSilver.copy(alpha = 0.05f),
                                    Color.Transparent
                                ),
                                center = Offset(w * 0.5f, h * 0.45f),
                                radius = w * 0.65f
                            ),
                            radius = w * 0.65f,
                            center = Offset(w * 0.5f, h * 0.45f)
                        )

                        // Engineering construction guides
                        if (gridAlpha > 0.01f) {
                            drawEngineeringGuides(w, h, gridAlpha)
                        }

                        // Converging metallic micro-particles
                        if (particleFadeOut > 0.01f) {
                            val center = Offset(w * 0.5f, h * 0.5f)
                            particles.forEach { pt ->
                                val dist = (1f - particleGather) * (w * pt.startRadiusFactor)
                                val sx = center.x + cos(pt.startAngle) * dist
                                val sy = center.y + sin(pt.startAngle) * dist
                                val tx = pt.targetNormX * w
                                val ty = pt.targetNormY * h
                                val cx = sx + (tx - sx) * particleGather
                                val cy = sy + (ty - sy) * particleGather
                                val color = if (pt.isBlueAccent) ElectricBlueGlow else TitaniumSilver
                                drawCircle(
                                    color = color.copy(alpha = (0.35f + 0.55f * particleGather) * particleFadeOut),
                                    radius = pt.radiusDp.dp.toPx(),
                                    center = Offset(cx, cy)
                                )
                            }
                        }

                        // Build the 4 engineering letter paths for M A M O
                        val letterPaths = buildMamoPaths(w, h)

                        // Precision stroke construction phase
                        if (strokeProgress > 0f) {
                            val measure = PathMeasure()
                            val segment = Path()
                            val strokeBrush = Brush.linearGradient(
                                colors = listOf(TitaniumHighlight, ElectricBlueGlow, TitaniumSilver),
                                start = Offset(0f, 0f),
                                end = Offset(w, h)
                            )
                            letterPaths.forEachIndexed { index, path ->
                                val localDelay = index * 0.08f
                                val localProg = ((strokeProgress - localDelay) / (1f - 0.24f)).coerceIn(0f, 1f)
                                if (localProg > 0f) {
                                    measure.setPath(path, false)
                                    segment.reset()
                                    measure.getSegment(0f, measure.length * localProg, segment, true)
                                    drawPath(
                                        path = segment,
                                        brush = strokeBrush,
                                        style = Stroke(
                                            width = 2.6.dp.toPx(),
                                            cap = StrokeCap.Round,
                                            join = StrokeJoin.Round
                                        ),
                                        alpha = 0.95f - solidMetalAlpha * 0.35f
                                    )
                                }
                            }
                        }

                        // Solid 3D brushed titanium metallic assembly phase
                        if (solidMetalAlpha > 0.01f) {
                            val depthOffset = 2.2.dp.toPx()
                            val shadowBrush = Brush.verticalGradient(
                                colors = listOf(Color(0xFF283142), Color(0xFF141923))
                            )
                            val titaniumBrush = Brush.linearGradient(
                                colors = listOf(
                                    TitaniumHighlight,
                                    TitaniumSilver,
                                    TitaniumShadow,
                                    TitaniumHighlight,
                                    TitaniumSilver
                                ),
                                start = Offset(0f, 0f),
                                end = Offset(w, h)
                            )
                            val bevelStroke = Stroke(
                                width = 1.1.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )

                            letterPaths.forEach { path ->
                                // Subtle 3D extrusion shadow
                                drawContext.canvas.save()
                                drawContext.canvas.translate(depthOffset, depthOffset)
                                drawPath(
                                    path = path,
                                    brush = shadowBrush,
                                    style = Stroke(width = 6.5.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter),
                                    alpha = solidMetalAlpha * 0.9f
                                )
                                drawContext.canvas.restore()

                                // Primary brushed titanium body
                                drawPath(
                                    path = path,
                                    brush = titaniumBrush,
                                    style = Stroke(width = 6.2.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter),
                                    alpha = solidMetalAlpha
                                )

                                // Electric blue studio rim highlight
                                drawPath(
                                    path = path,
                                    color = ElectricBlueGlow.copy(alpha = 0.45f * solidMetalAlpha),
                                    style = bevelStroke
                                )
                            }
                        }

                        // Subtle specular light sweep across the completed logo
                        if (sweepProgress in 0.01f..0.99f) {
                            val sweepX = -w * 0.25f + (w * 1.5f) * sweepProgress
                            drawRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        TitaniumHighlight.copy(alpha = 0.32f),
                                        ElectricBlueGlow.copy(alpha = 0.22f),
                                        Color.Transparent
                                    ),
                                    start = Offset(sweepX - w * 0.16f, 0f),
                                    end = Offset(sweepX + w * 0.16f, h)
                                ),
                                blendMode = BlendMode.SrcAtop
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "FILES",
                        fontFamily = DisplayFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        letterSpacing = 12.sp,
                        color = TitaniumSilver.copy(alpha = filesAlpha * 0.92f),
                        modifier = Modifier.graphicsLayer {
                            translationY = (1f - filesAlpha) * 14f
                            alpha = filesAlpha
                        }
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawEngineeringGuides(w: Float, h: Float, alpha: Float) {
    val guideColor = TitaniumSilver.copy(alpha = 0.14f * alpha)
    val blueGuide = ElectricBlueAccent.copy(alpha = 0.22f * alpha)
    val stroke = 0.75.dp.toPx()

    // Horizontal top & baseline guides
    drawLine(guideColor, Offset(w * 0.03f, h * 0.24f), Offset(w * 0.97f, h * 0.24f), stroke)
    drawLine(guideColor, Offset(w * 0.03f, h * 0.76f), Offset(w * 0.97f, h * 0.76f), stroke)

    // Vertical letter-cell dividers
    listOf(0.06f, 0.28f, 0.50f, 0.74f, 0.94f).forEach { x ->
        drawLine(blueGuide, Offset(w * x, h * 0.14f), Offset(w * x, h * 0.86f), stroke)
    }
}

private fun buildMamoPaths(w: Float, h: Float): List<Path> {
    val top = h * 0.24f
    val bot = h * 0.76f
    val midY = h * 0.54f

    // Letter M (1)
    val m1 = Path().apply {
        moveTo(w * 0.08f, bot)
        lineTo(w * 0.08f, top)
        lineTo(w * 0.165f, midY)
        lineTo(w * 0.25f, top)
        lineTo(w * 0.25f, bot)
    }

    // Letter A (2)
    val a = Path().apply {
        moveTo(w * 0.305f, bot)
        lineTo(w * 0.39f, top)
        lineTo(w * 0.475f, bot)
        moveTo(w * 0.335f, h * 0.60f)
        lineTo(w * 0.445f, h * 0.60f)
    }

    // Letter M (3)
    val m2 = Path().apply {
        moveTo(w * 0.53f, bot)
        lineTo(w * 0.53f, top)
        lineTo(w * 0.615f, midY)
        lineTo(w * 0.70f, top)
        lineTo(w * 0.70f, bot)
    }

    // Letter O (4) - precision geometric chamfered octagon/oval
    val o = Path().apply {
        val left = w * 0.76f
        val right = w * 0.92f
        val rx = (right - left) * 0.24f
        val ry = (bot - top) * 0.24f
        moveTo(left + rx, top)
        lineTo(right - rx, top)
        lineTo(right, top + ry)
        lineTo(right, bot - ry)
        lineTo(right - rx, bot)
        lineTo(left + rx, bot)
        lineTo(left, bot - ry)
        lineTo(left, top + ry)
        close()
    }

    return listOf(m1, a, m2, o)
}
