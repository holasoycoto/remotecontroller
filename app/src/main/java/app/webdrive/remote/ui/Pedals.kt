package app.webdrive.remote.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.webdrive.remote.net.Gear
import kotlin.math.roundToInt

/**
 * Pedal (27 freno, 28 acelerador). La intensidad depende de la altura del dedo
 * dentro del pedal: arriba es 100 %. Al soltar vuelve a 0.
 */
@Composable
fun Pedal(
    label: String,
    color: Color,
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
            .background(Palette.panel)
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
            val filled = h * level
            drawRect(
                color = color.copy(alpha = 0.55f),
                topLeft = Offset(0f, h - filled),
                size = Size(w, filled)
            )
            // surcos del pedal
            val step = h / 9f
            var y = step * 0.8f
            while (y < h) {
                drawLine(
                    color = Palette.stroke,
                    start = Offset(w * 0.14f, y),
                    end = Offset(w * 0.86f, y),
                    strokeWidth = 3f
                )
                y += step
            }
        }
        Text(
            text = label,
            color = Palette.dim,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
        )
        Text(
            text = "${(level * 100f).roundToInt()}%",
            color = Palette.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.Center)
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
 * Se toca o se arrastra el dedo sobre la posicion deseada.
 */
@Composable
fun GearShifter(
    selected: Gear,
    modifier: Modifier = Modifier,
    onSelect: (Gear) -> Unit
) {
    val order = listOf(Gear.R, Gear.N, Gear.D)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val shape = RoundedCornerShape(14.dp)

    BoxWithConstraints(
        modifier = modifier
            .clip(shape)
            .background(Palette.panel)
            .border(2.dp, Palette.stroke, shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false)
                    val height = size.height.toFloat()

                    fun pick(y: Float) {
                        val index = ((y / height) * order.size).toInt().coerceIn(0, order.size - 1)
                        currentOnSelect(order[index])
                    }

                    first.consume()
                    pick(first.position.y)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == first.id } ?: break
                        if (!change.pressed) break
                        pick(change.position.y)
                        change.consume()
                    }
                }
            }
    ) {
        val slot = maxHeight / order.size
        val index = order.indexOf(selected)
        val handleOffset by animateDpAsState(targetValue = slot * index, label = "gearHandle")

        Box(
            Modifier
                .offset(y = handleOffset)
                .fillMaxWidth()
                .height(slot)
                .padding(4.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(gearColor(selected))
        )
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
                        color = if (gear == selected) Color.Black else Palette.dim,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
