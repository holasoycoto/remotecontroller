package app.webdrive.remote.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.webdrive.remote.net.Gear
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pedal (27 freno, 28 acelerador). La intensidad depende de la altura del dedo
 * dentro del pedal: arriba es 100 %. Al soltar vuelve a 0.
 */
@Composable
fun Pedal(
    label: String,
    color: Color,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    onChange: (percent: Int, down: Boolean) -> Unit
) {
    var level by remember { mutableFloatStateOf(0f) }
    var down by remember { mutableStateOf(false) }
    val currentOnChange by rememberUpdatedState(onChange)
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF2B333C), Color(0xFF161C22))))
            .border(2.dp, if (down) color else Palette.stroke, shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false)
                    val height = size.height.toFloat()

                    fun levelAt(y: Float): Float = (1f - y / height).coerceIn(0f, 1f)

                    first.consume()
                    down = true
                    level = levelAt(first.position.y)
                    currentOnChange((level * 100f).roundToInt(), true)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == first.id } ?: break
                            if (!change.pressed) break
                            level = levelAt(change.position.y)
                            currentOnChange((level * 100f).roundToInt(), true)
                            change.consume()
                        }
                    } finally {
                        down = false
                        level = 0f
                        currentOnChange(0, false)
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height

            // goma antideslizante: surcos con luz y sombra
            val step = h / 11f
            var y = step * 2.1f
            while (y < h - step * 0.9f) {
                drawLine(
                    color = Color(0xFF0C1015),
                    start = Offset(w * 0.12f, y),
                    end = Offset(w * 0.88f, y),
                    strokeWidth = h * 0.016f
                )
                drawLine(
                    color = Color(0xFF3A4551),
                    start = Offset(w * 0.12f, y + h * 0.014f),
                    end = Offset(w * 0.88f, y + h * 0.014f),
                    strokeWidth = h * 0.006f
                )
                y += step
            }

            // nivel de presion, desde abajo
            val filled = h * level
            if (filled > 1f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(color.copy(alpha = 0.10f), color.copy(alpha = 0.60f)),
                        startY = h - filled,
                        endY = h
                    ),
                    topLeft = Offset(0f, h - filled),
                    size = Size(w, filled)
                )
            }
        }
        Icon(
            painter = painterResource(id = icon),
            contentDescription = label,
            tint = if (down) color else Palette.dim,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 6.dp)
                .size(20.dp)
        )
        Text(
            text = "${(level * 100f).roundToInt()}%",
            color = Palette.text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 6.dp)
        )
    }
}

private fun gearColor(gear: Gear): Color = when (gear) {
    Gear.R -> Palette.red
    Gear.N -> Palette.amber
    Gear.D -> Palette.green
}

/**
 * Caja de cambios (26): R arriba, N en el medio, D abajo.
 *
 * Es una palanca: hay que **agarrar la perilla y deslizarla**. Tocar la caja en cualquier otro
 * lado, o tocar la perilla sin moverla, no cambia nada, y hay que arrastrar mas de la mitad
 * de una posicion para que el cambio valga. Asi un toque accidental mientras se maneja no
 * mete reversa. La perilla siempre vuelve a la marcha que realmente esta puesta, por ejemplo
 * si [onSelect] no acepta el cambio.
 */
@Composable
fun GearShifter(
    selected: Gear,
    modifier: Modifier = Modifier,
    onSelect: (Gear) -> Unit
) {
    val order = listOf(Gear.R, Gear.N, Gear.D)
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    var dragging by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val shape = RoundedCornerShape(16.dp)
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF141A20), Color(0xFF1E2630))))
            .border(2.dp, Palette.stroke, shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false)
                    val slot = size.height / order.size.toFloat()
                    val startIndex = order.indexOf(currentSelected)
                    val handleTop = startIndex * slot

                    // Solo se agarra la perilla; el resto de la caja no responde.
                    if (first.position.y < handleTop || first.position.y > handleTop + slot) {
                        return@awaitEachGesture
                    }

                    first.consume()
                    dragging = true
                    var travelled = 0f
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == first.id } ?: break
                            if (!change.pressed) break
                            travelled = change.position.y - first.position.y
                            dragOffset = travelled.coerceIn(
                                -startIndex * slot,
                                (order.size - 1 - startIndex) * slot
                            )
                            change.consume()
                        }
                    } finally {
                        val steps = if (abs(travelled) < slot * 0.6f) 0 else (travelled / slot).roundToInt()
                        val target = (startIndex + steps).coerceIn(0, order.size - 1)
                        dragging = false
                        dragOffset = 0f
                        if (target != startIndex) currentOnSelect(order[target])
                    }
                }
            }
    ) {
        val slotDp = maxHeight / order.size
        val slotPx = with(density) { slotDp.toPx() }
        val index = order.indexOf(selected)
        val animated by animateFloatAsState(
            targetValue = index * slotPx + dragOffset,
            animationSpec = if (dragging) snap<Float>() else spring<Float>(stiffness = Spring.StiffnessMediumLow),
            label = "gearHandle"
        )
        val visualIndex = ((animated + slotPx / 2f) / slotPx).toInt().coerceIn(0, order.size - 1)
        val handleGear = order[visualIndex]

        // posiciones
        Column(Modifier.fillMaxSize()) {
            order.forEach { gear ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = gear.wire,
                        color = Palette.dim,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // perilla
        Box(
            modifier = Modifier
                .offset { IntOffset(0, animated.roundToInt()) }
                .fillMaxWidth()
                .height(slotDp)
                .padding(4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(gearColor(handleGear), gearColor(handleGear).copy(alpha = 0.7f))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = this.size.width
                val h = this.size.height
                val t = w * 0.13f
                val mark = Color(0x99000000)
                if (visualIndex > 0) {
                    val up = Path().apply {
                        moveTo(w / 2f, h * 0.10f)
                        lineTo(w / 2f - t, h * 0.10f + t)
                        lineTo(w / 2f + t, h * 0.10f + t)
                        close()
                    }
                    drawPath(up, mark)
                }
                if (visualIndex < order.size - 1) {
                    val dn = Path().apply {
                        moveTo(w / 2f, h * 0.90f)
                        lineTo(w / 2f - t, h * 0.90f - t)
                        lineTo(w / 2f + t, h * 0.90f - t)
                        close()
                    }
                    drawPath(dn, mark)
                }
            }
            Text(
                text = handleGear.wire,
                color = Color.Black,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
