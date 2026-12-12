package app.webdrive.remote.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.atan2
import kotlin.math.roundToInt

/** Giro del volante (en grados) que equivale a +-100 % de direccion. */
private const val MAX_WHEEL_DEGREES = 135f

private fun steeringPercent(rotation: Float): Int =
    (rotation / MAX_WHEEL_DEGREES * 100f).roundToInt().coerceIn(-100, 100)

/**
 * Volante (11) con bocina (12) en el centro.
 * Se gira arrastrando el dedo alrededor del centro; al soltar vuelve solo a cero.
 */
@Composable
fun SteeringWheel(
    diameter: Dp,
    modifier: Modifier = Modifier,
    onSteer: (percent: Int, down: Boolean) -> Unit,
    onHorn: (pressed: Boolean) -> Unit
) {
    var rotation by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var hornDown by remember { mutableStateOf(false) }
    val currentOnSteer by rememberUpdatedState(onSteer)
    val currentOnHorn by rememberUpdatedState(onHorn)

    // Al soltar, el volante vuelve al centro y la direccion baja con el.
    LaunchedEffect(dragging) {
        if (!dragging && rotation != 0f) {
            animate(
                initialValue = rotation,
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.75f, stiffness = 300f)
            ) { value, _ ->
                rotation = value
                currentOnSteer(steeringPercent(value), false)
            }
            rotation = 0f
            currentOnSteer(0, false)
        }
    }

    Box(
        modifier = modifier
            .size(diameter)
            .pointerInput(Unit) {
                awaitEachGesture {
                    // El toque sobre la bocina ya viene consumido y no llega hasta aqui.
                    val first = awaitFirstDown()
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val deadZone = size.width * 0.06f

                    fun angleOf(point: Offset): Float = Math.toDegrees(
                        atan2((point.x - center.x).toDouble(), (center.y - point.y).toDouble())
                    ).toFloat()

                    var previous = angleOf(first.position)
                    first.consume()
                    dragging = true
                    currentOnSteer(steeringPercent(rotation), true)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == first.id } ?: break
                            if (!change.pressed) break

                            if ((change.position - center).getDistance() > deadZone) {
                                val current = angleOf(change.position)
                                var delta = current - previous
                                if (delta > 180f) delta -= 360f
                                if (delta < -180f) delta += 360f
                                previous = current
                                rotation = (rotation + delta).coerceIn(-MAX_WHEEL_DEGREES, MAX_WHEEL_DEGREES)
                                currentOnSteer(steeringPercent(rotation), true)
                            }
                            change.consume()
                        }
                    } finally {
                        dragging = false
                        currentOnSteer(steeringPercent(rotation), false)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = rotation }
        ) {
            val s = this.size.minDimension
            val c = Offset(s / 2f, s / 2f)
            val ring = s * 0.085f
            val radius = s / 2f - ring / 2f
            val metal = Palette.dim
            val spoke = s * 0.07f

            drawCircle(Palette.panel, radius = s / 2f, center = c)
            drawCircle(metal, radius = radius, center = c, style = Stroke(width = ring))
            drawLine(metal, c, Offset(c.x - radius, c.y), strokeWidth = spoke, cap = StrokeCap.Round)
            drawLine(metal, c, Offset(c.x + radius, c.y), strokeWidth = spoke, cap = StrokeCap.Round)
            drawLine(metal, c, Offset(c.x, c.y + radius), strokeWidth = spoke, cap = StrokeCap.Round)
            // marca en la parte superior para ver cuanto se giro
            drawLine(
                Palette.red,
                Offset(c.x, ring * 0.1f),
                Offset(c.x, ring * 1.0f),
                strokeWidth = s * 0.035f
            )
        }

        Box(
            modifier = Modifier
                .size(diameter * 0.27f)
                .clip(CircleShape)
                .background(if (hornDown) Palette.red.copy(alpha = 0.35f) else Palette.panel)
                .border(2.dp, if (hornDown) Palette.red else Palette.stroke, CircleShape)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val first = awaitFirstDown(requireUnconsumed = false)
                        first.consume()
                        hornDown = true
                        currentOnHorn(true)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == first.id } ?: break
                                change.consume()
                                if (!change.pressed) break
                            }
                        } finally {
                            hornDown = false
                            currentOnHorn(false)
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "BOCINA",
                color = if (hornDown) Palette.red else Palette.dim,
                fontSize = (diameter.value * 0.045f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
