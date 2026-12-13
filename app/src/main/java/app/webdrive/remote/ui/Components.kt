package app.webdrive.remote.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.webdrive.remote.LinkStats
import app.webdrive.remote.LinkStatus
import app.webdrive.remote.net.VehicleState
import kotlin.math.min

/** Parpadeo suave para balizas y luces de giro activas. */
@Composable
private fun rememberBlink(): Float {
    val transition = rememberInfiniteTransition(label = "blink")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(450), RepeatMode.Reverse),
        label = "blinkAlpha"
    )
    return alpha
}

/**
 * Boton redondo. Con [icon] muestra el icono y debajo un texto corto ([subLabel] o, si no hay,
 * [label]); sin icono, la etiqueta en 1 o 2 lineas con la subetiqueta debajo.
 */
@Composable
fun GameButton(
    label: String,
    diameter: Dp,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    activeColor: Color = Palette.green,
    subLabel: String? = null,
    blink: Boolean = false,
    @DrawableRes icon: Int? = null,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val blinkAlpha = if (active && blink) rememberBlink() else 1f
    val ringColor = if (active) activeColor.copy(alpha = blinkAlpha) else Palette.stroke
    val fill = if (active) activeColor.copy(alpha = 0.20f * blinkAlpha) else Palette.panel
    val contentColor = if (active) activeColor else Palette.dim

    Box(
        modifier = modifier
            .size(diameter)
            .clip(CircleShape)
            .background(fill)
            .border(2.dp, ringColor, CircleShape)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (icon != null) {
                val caption = subLabel ?: label
                Icon(
                    painter = painterResource(id = icon),
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(diameter * 0.46f)
                )
                val captionSize = min(diameter.value * 0.17f, diameter.value * 0.78f / (caption.length.coerceAtLeast(1) * 0.62f))
                Text(
                    text = caption,
                    color = if (active) Palette.text else Palette.dim,
                    fontSize = captionSize.sp,
                    lineHeight = (captionSize * 1.1f).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            } else {
                // Ajusta la letra para que la linea mas larga entre en el circulo.
                val longest = label.lines().maxOf { it.length }.coerceAtLeast(1)
                val labelSize = min(diameter.value * 0.24f, diameter.value * 0.80f / (longest * 0.62f))
                Text(
                    text = label,
                    color = if (active) Palette.text else Palette.dim,
                    fontSize = labelSize.sp,
                    lineHeight = (labelSize * 1.1f).sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    softWrap = false
                )
                if (subLabel != null) {
                    Text(
                        text = subLabel,
                        color = contentColor,
                        fontSize = (labelSize * 0.85f).sp,
                        lineHeight = (labelSize * 0.95f).sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/** Lugar de un boton que todavia no tiene funcion. */
@Composable
fun ReservedButton(diameter: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(diameter)
            .clip(CircleShape)
            .border(1.5.dp, Palette.stroke.copy(alpha = 0.45f), CircleShape)
    )
}

/**
 * Boton (5) que colapsa o expande una fila de botones.
 * La flecha apunta hacia donde se van los botones al tocarlo (el borde de la pantalla)
 * o, si la fila esta colapsada, hacia donde van a aparecer.
 */
@Composable
fun CollapseHandle(collapsed: Boolean, handleAtStart: Boolean, diameter: Dp, onClick: () -> Unit) {
    val towardsEdge = if (handleAtStart) "›" else "‹"
    val towardsCenter = if (handleAtStart) "‹" else "›"
    Box(
        modifier = Modifier
            .size(diameter)
            .clip(CircleShape)
            .background(Palette.panel)
            .border(1.5.dp, Palette.stroke, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (collapsed) towardsCenter else towardsEdge,
            color = Palette.dim,
            fontSize = (diameter.value * 0.7f).sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/** Luces de giro (9 y 10). */
@Composable
fun TurnSignalButton(left: Boolean, active: Boolean, extent: Dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val alpha = if (active) rememberBlink() else 1f
    val color = if (active) Palette.green.copy(alpha = alpha) else Palette.dim
    val shape = RoundedCornerShape(12.dp)

    Box(
        modifier = modifier
            .size(extent)
            .clip(shape)
            .background(Palette.panel)
            .border(2.dp, if (active) color else Palette.stroke, shape)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(extent * 0.58f)) {
            val w = this.size.width
            val h = this.size.height
            val path = Path().apply {
                if (left) {
                    moveTo(0f, h / 2f)
                    lineTo(w * 0.55f, 0f)
                    lineTo(w * 0.55f, h * 0.3f)
                    lineTo(w, h * 0.3f)
                    lineTo(w, h * 0.7f)
                    lineTo(w * 0.55f, h * 0.7f)
                    lineTo(w * 0.55f, h)
                } else {
                    moveTo(w, h / 2f)
                    lineTo(w * 0.45f, 0f)
                    lineTo(w * 0.45f, h * 0.3f)
                    lineTo(0f, h * 0.3f)
                    lineTo(0f, h * 0.7f)
                    lineTo(w * 0.45f, h * 0.7f)
                    lineTo(w * 0.45f, h)
                }
                close()
            }
            drawPath(path, color)
        }
    }
}

/** Panel (1): estado de la conexion. Mantener presionado para desconectar. */
@Composable
fun AppInfoPanel(
    status: LinkStatus,
    address: String,
    stats: LinkStats,
    modifier: Modifier = Modifier,
    onLongPress: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    val (dot, statusText) = when (status) {
        LinkStatus.CONNECTED -> Palette.green to "Conectado"
        LinkStatus.CONNECTING -> Palette.amber to "Conectando"
        LinkStatus.RECONNECTING -> Palette.red to "Sin señal"
        LinkStatus.DISCONNECTED -> Palette.dim to "Desconectado"
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(Palette.panel)
            .border(1.5.dp, Palette.stroke, shape)
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = { onLongPress() })
            }
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(5.dp))
            Text(statusText, color = Palette.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Text(address, color = Palette.dim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            text = "Ping ${stats.pingMs} ms · Prom ${stats.avgMs} · Jit ${stats.jitterMs} · ${stats.rateHz} Hz · Err ${stats.failed}",
            color = Palette.dim,
            fontSize = 9.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Panel (13): velocidad, cambio y pasajeros. */
@Composable
fun VehicleInfoPanel(vehicle: VehicleState, modifier: Modifier = Modifier, textScale: Dp) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(Palette.panel)
            .border(1.5.dp, Palette.stroke, shape)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (!vehicle.inCar) {
            Text("Sin vehículo", color = Palette.dim, fontSize = (textScale.value * 0.4f).sp, maxLines = 1)
            return@Row
        }

        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = vehicle.speedKmh.toInt().toString(),
                color = Palette.text,
                fontSize = (textScale.value * 0.62f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = "km/h",
                color = Palette.dim,
                fontSize = (textScale.value * 0.26f).sp,
                modifier = Modifier.padding(bottom = 3.dp),
                maxLines = 1
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = vehicle.gear.wire,
                color = Palette.green,
                fontSize = (textScale.value * 0.6f).sp,
                fontWeight = FontWeight.Bold
            )
            if (vehicle.gearNumber > 0) {
                Text(
                    text = vehicle.gearNumber.toString(),
                    color = Palette.dim,
                    fontSize = (textScale.value * 0.34f).sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 3.dp, top = 4.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "Pas. ${vehicle.passengers}/${vehicle.passengerCapacity}",
                    color = Palette.text,
                    fontSize = (textScale.value * 0.28f).sp,
                    maxLines = 1
                )
                if (vehicle.cruise) {
                    Text(
                        text = "Crucero ${vehicle.cruiseSpeedKmh}",
                        color = Palette.blue,
                        fontSize = (textScale.value * 0.24f).sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun NoticePill(message: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xE6222B36))
            .border(1.dp, Palette.stroke, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(message, color = Palette.text, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

@Composable
fun ReconnectingOverlay(onDisconnect: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC000000))
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Conexión perdida", color = Palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Reintentando... el vehículo queda sin mandos hasta recuperar la señal.", color = Palette.dim, fontSize = 13.sp)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Palette.panel)
                    .border(1.5.dp, Palette.red, RoundedCornerShape(10.dp))
                    .clickable(onClick = onDisconnect)
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text("Desconectar", color = Palette.red, fontWeight = FontWeight.Bold)
            }
        }
    }
}
