package app.webdrive.remote.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.webdrive.remote.R
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Giro del volante, en grados, que equivale a +-100 % de direccion: vuelta y media hacia
 * cada lado (540 grados), como en un simulador. Bajalo para un volante mas "rapido".
 */
private const val MAX_WHEEL_DEGREES = 540f

/**
 * Curva de respuesta del volante. Con 1 es lineal; con 2 la direccion es el doble de sensible
 * cerca del centro (para empezar a doblar no hace falta girar mucho) y se va "aplanando" hacia el
 * tope, asi que el giro completo se alcanza sin esfuerzo. Mas alto = mas sensible al centro.
 *
 * Con 2 y 540 grados: 27 grados = 10 %, 54 = 19 %, 135 = 44 %, 270 = 75 %, 405 = 94 %, 540 = 100 %.
 */
private const val STEERING_CURVE = 2f

private fun steeringPercent(rotation: Float): Int {
    val x = (abs(rotation) / MAX_WHEEL_DEGREES).coerceIn(0f, 1f)
    val shaped = 1f - (1f - x).pow(STEERING_CURVE)
    return (sign(rotation) * shaped * 100f).roundToInt().coerceIn(-100, 100)
}

/**
 * Volante (11) con bocina (12) en el centro.
 *
 * Se gira arrastrando el dedo alrededor del centro (se puede dar mas de una vuelta). Al soltar,
 * vuelve solo a cero de forma suave y la direccion que se manda al juego baja junto con el.
 * [onSteer] recibe el porcentaje y si el volante esta "activo": tocado o volviendo al centro.
 */
@Composable
fun SteeringWheel(
    diameter: Dp,
    modifier: Modifier = Modifier,
    onSteer: (percent: Int, active: Boolean) -> Unit,
    onHorn: (pressed: Boolean) -> Unit
) {
    var rotation by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var hornDown by remember { mutableStateOf(false) }
    val currentOnSteer by rememberUpdatedState(onSteer)
    val currentOnHorn by rememberUpdatedState(onHorn)
    val percent by remember { derivedStateOf { steeringPercent(rotation) } }

    // Retorno al centro: resorte sin rebote y blando, para que sea gradual.
    LaunchedEffect(dragging) {
        if (dragging) return@LaunchedEffect
        if (rotation == 0f) {
            currentOnSteer(0, false)
            return@LaunchedEffect
        }
        animate(
            initialValue = rotation,
            targetValue = 0f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 70f)
        ) { value, _ ->
            rotation = value
            currentOnSteer(steeringPercent(value), true)
        }
        rotation = 0f
        currentOnSteer(0, false)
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
                        // sigue "activo" mientras vuelve al centro (lo cierra el LaunchedEffect)
                        currentOnSteer(steeringPercent(rotation), rotation != 0f)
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
            val ring = s * 0.105f
            val rMid = s / 2f - ring / 2f
            val arcTopLeft = Offset(c.x - rMid, c.y - rMid)
            val arcSize = Size(rMid * 2f, rMid * 2f)

            // sombra exterior
            drawCircle(Color(0xFF05080B), radius = s / 2f, center = c)

            // aro de cuero
            drawCircle(
                brush = Brush.sweepGradient(
                    listOf(
                        Color(0xFF2E3640), Color(0xFF1A2026), Color(0xFF2E3640),
                        Color(0xFF1A2026), Color(0xFF2E3640)
                    ),
                    center = c
                ),
                radius = rMid,
                center = c,
                style = Stroke(width = ring)
            )

            // agarres a las 3 y a las 9
            val grip = Color(0xFF3B4650)
            drawArc(
                color = grip, startAngle = -24f, sweepAngle = 48f, useCenter = false,
                topLeft = arcTopLeft, size = arcSize, style = Stroke(width = ring * 0.9f)
            )
            drawArc(
                color = grip, startAngle = 156f, sweepAngle = 48f, useCenter = false,
                topLeft = arcTopLeft, size = arcSize, style = Stroke(width = ring * 0.9f)
            )

            // costura
            drawCircle(
                color = Color(0x88E6EDF3),
                radius = rMid,
                center = c,
                style = Stroke(
                    width = s * 0.009f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(s * 0.022f, s * 0.018f))
                )
            )

            // marca de las 12 para ver cuanto se giro
            drawArc(
                color = Palette.amber, startAngle = -96f, sweepAngle = 12f, useCenter = false,
                topLeft = arcTopLeft, size = arcSize, style = Stroke(width = ring)
            )

            // radios metalicos (izquierda, derecha y abajo)
            val spoke = s * 0.085f
            val reach = rMid - ring / 2f
            val ends = listOf(
                Offset(c.x - reach, c.y),
                Offset(c.x + reach, c.y),
                Offset(c.x, c.y + reach)
            )
            for (end in ends) {
                drawLine(Color(0xFF5E6975), c, end, strokeWidth = spoke, cap = StrokeCap.Butt)
                drawLine(Color(0xFF8D99A6), c, end, strokeWidth = spoke * 0.28f, cap = StrokeCap.Butt)
            }

            // centro
            val hub = s * 0.19f
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color(0xFF58636F), Color(0xFF1F262D)),
                    center = c,
                    radius = hub
                ),
                radius = hub,
                center = c
            )
            drawCircle(Palette.stroke, radius = hub, center = c, style = Stroke(width = s * 0.01f))
        }

        // porcentaje de giro (no rota con el volante)
        if (percent != 0) {
            Text(
                text = "$percent%",
                color = if (abs(percent) >= 100) Palette.amber else Palette.dim,
                fontSize = (diameter.value * 0.07f).sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = diameter * 0.22f)
            )
        }

        // bocina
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
            Icon(
                painter = painterResource(id = R.drawable.ic_horn),
                contentDescription = "Bocina",
                tint = if (hornDown) Palette.red else Palette.dim,
                modifier = Modifier.size(diameter * 0.14f)
            )
        }
    }
}
