package io.github.genetzhs.icingamonitor.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val EaseOutStrong = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

fun Modifier.tactileClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = tween(durationMillis = 150, easing = EaseOutStrong),
        label = "tactileScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
}

object CinematicColors {
    val Stage = Color(0xFF05060A)
    val Bg = Color(0xFF07080D)
    val GlassTop = Color(0x14FFFFFF)
    val GlassBottom = Color(0x07FFFFFF)
    val Edge = Color(0x1AFFFFFF)
    val EdgeHi = Color(0x38FFFFFF)

    val TextPrimary = Color(0xFFF4F2FA)
    val TextMuted = Color(0xFF9893AE)
    val TextFaint = Color(0xFF5E5A72)

    val Violet = Color(0xFF8B5CF6)
    val VioletHi = Color(0xFFB79CFF)
    val Magenta = Color(0xFFE85DCB)
    val Sky = Color(0xFF4FC3F7)
    val Mint = Color(0xFF45E3A5)

    val Down = Color(0xFFFF3B6B)
    val Crit = Color(0xFFF43F5E)
    val Warn = Color(0xFFFFB547)
    val Unkn = Color(0xFFA855F7)
}

private val DarkPalette = darkColorScheme(
    primary = CinematicColors.Violet,
    secondary = CinematicColors.Magenta,
    background = CinematicColors.Bg,
    surface = Color(0xFF11121B),
    onPrimary = Color.White,
    onBackground = CinematicColors.TextPrimary,
    onSurface = CinematicColors.TextPrimary
)

@Composable
fun NagstamonTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkPalette,
        content = content
    )
}

@Composable
fun AuroraBackground(modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "aurora")
    val drift by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(14000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "drift"
    )

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(CinematicColors.Bg)
    ) {
        val w = size.width
        val h = size.height

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x458B5CF6), Color.Transparent),
                center = Offset(w * (0.15f + 0.12f * drift), h * (0.10f + 0.05f * drift)),
                radius = w * 0.72f
            ),
            radius = w * 0.72f,
            center = Offset(w * (0.15f + 0.12f * drift), h * (0.10f + 0.05f * drift))
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x2EF43F5E), Color.Transparent),
                center = Offset(w * (0.88f - 0.10f * drift), h * (0.18f + 0.06f * drift)),
                radius = w * 0.65f
            ),
            radius = w * 0.65f,
            center = Offset(w * (0.88f - 0.10f * drift), h * (0.18f + 0.06f * drift))
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x204FC3F7), Color.Transparent),
                center = Offset(w * 0.48f, h * (0.34f - 0.04f * drift)),
                radius = w * 0.55f
            ),
            radius = w * 0.55f,
            center = Offset(w * 0.48f, h * (0.34f - 0.04f * drift))
        )
    }
}

@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    highlighted: Boolean = false,
    highlightBrush: Brush? = null,
    borderColor: Color = if (highlighted) Color(0x8CB79CFF) else CinematicColors.Edge,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val bgBrush = highlightBrush ?: Brush.verticalGradient(
        listOf(CinematicColors.GlassTop, CinematicColors.GlassBottom)
    )
    Box(
        modifier = modifier
            .clip(shape)
            .background(bgBrush, shape)
            .border(BorderStroke(1.dp, borderColor), shape),
        content = content
    )
}

@Composable
fun TelemetryRing(
    progress: Float,
    gradientColors: List<Color>,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 5.dp,
    centerContent: @Composable BoxScope.() -> Unit
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "ringProgress"
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)

            drawArc(
                color = Color(0x16FFFFFF),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            if (animatedProgress > 0.005f) {
                drawArc(
                    brush = Brush.sweepGradient(gradientColors + gradientColors.first()),
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }
        centerContent()
    }
}
