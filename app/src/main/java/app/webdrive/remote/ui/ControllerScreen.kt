package app.webdrive.remote.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.webdrive.remote.LinkStatus
import app.webdrive.remote.R
import app.webdrive.remote.RemoteViewModel
import app.webdrive.remote.net.VehicleState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Un boton del esquema: con funcion asignada en [Slots] o un lugar reservado. */
@Composable
private fun Slot(number: Int, vehicle: VehicleState, diameter: Dp, vm: RemoteViewModel) {
    val spec = Slots.specs[number]
    if (spec == null) {
        ReservedButton(diameter)
        return
    }
    val value = vehicle.value(spec.action)
    GameButton(
        label = spec.label,
        diameter = diameter,
        active = value != 0,
        activeColor = spec.color,
        subLabel = spec.levelLabels?.getOrNull(value),
        blink = spec.blink,
        icon = spec.levelIcons?.getOrNull(value) ?: spec.icon,
        onClick = { vm.cycle(spec.action, spec.levels) }
    )
}

/** Fila de botones con su boton (5) para colapsarla hacia el borde de la pantalla. */
@Composable
private fun CollapsibleRow(
    collapsed: Boolean,
    onToggle: () -> Unit,
    handleDiameter: Dp,
    gap: Dp,
    handleAtStart: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val edge = if (handleAtStart) Alignment.Start else Alignment.End
    Row(
        modifier = modifier,
        horizontalArrangement = if (handleAtStart) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (handleAtStart) {
            CollapseHandle(collapsed, handleAtStart = true, diameter = handleDiameter, onClick = onToggle)
        }
        AnimatedVisibility(
            visible = !collapsed,
            enter = expandHorizontally(expandFrom = edge) + fadeIn(),
            exit = shrinkHorizontally(shrinkTowards = edge) + fadeOut()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (handleAtStart) Spacer(Modifier.width(gap))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalAlignment = Alignment.CenterVertically,
                    content = content
                )
                if (!handleAtStart) Spacer(Modifier.width(gap))
            }
        }
        if (!handleAtStart) {
            CollapseHandle(collapsed, handleAtStart = false, diameter = handleDiameter, onClick = onToggle)
        }
    }
}

@Composable
fun ControllerScreen(vm: RemoteViewModel) {
    val vehicle by vm.vehicle.collectAsState()
    val stats by vm.stats.collectAsState()
    val connection by vm.connection.collectAsState()
    val gear by vm.gear.collectAsState()

    var notice by remember { mutableStateOf<String?>(null) }
    var leftRow1Collapsed by rememberSaveable { mutableStateOf(false) }
    var leftRow2Collapsed by rememberSaveable { mutableStateOf(false) }
    var rightRow2Collapsed by rememberSaveable { mutableStateOf(false) }
    var rightRow3Collapsed by rememberSaveable { mutableStateOf(false) }
    var rightRow4Collapsed by rememberSaveable { mutableStateOf(false) }

    // Un gesto de "atras" accidental no debe sacarte de la conexion mientras manejas.
    BackHandler { vm.notify("Mantén presionado el panel de conexión para desconectar.") }

    LaunchedEffect(vm) {
        vm.notices.collectLatest { message ->
            notice = message
            delay(2500)
            notice = null
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.background)
            .safeDrawingPadding()
            .padding(8.dp)
    ) {
        val h = maxHeight
        val button = h * 0.115f
        val gap = h * 0.02f
        val handle = h * 0.07f
        val panelHeight = h * 0.11f
        val wheelSize = h * 0.54f
        val columnWidth = wheelSize * 1.15f
        val address = "${connection.host}:${connection.port}"

        // La caja de cambios va en el centro de abajo, lejos de los pedales, para no tocarla
        // por accidente. Si la pantalla es muy angosta, vuelve junto a los pedales.
        val shifterWidth = h * 0.11f
        val shifterHeight = h * 0.32f
        val shifterInCenter = maxWidth - columnWidth * 2f >= shifterWidth + gap * 4f

        // ----- Izquierda: info de la app (1), botones (2-4, 6-8), volante (11), bocina (12), giros (9, 10)
        Box(
            Modifier
                .align(Alignment.TopStart)
                .width(columnWidth)
                .fillMaxHeight()
        ) {
            Column(
                modifier = Modifier.align(Alignment.TopStart),
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                AppInfoPanel(
                    status = connection.status,
                    address = address,
                    stats = stats,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(panelHeight),
                    onLongPress = vm::disconnect
                )
                CollapsibleRow(
                    collapsed = leftRow1Collapsed,
                    onToggle = { leftRow1Collapsed = !leftRow1Collapsed },
                    handleDiameter = handle,
                    gap = gap,
                    handleAtStart = false
                ) {
                    Slot(2, vehicle, button, vm)
                    Slot(3, vehicle, button, vm)
                    Slot(4, vehicle, button, vm)
                }
                CollapsibleRow(
                    collapsed = leftRow2Collapsed,
                    onToggle = { leftRow2Collapsed = !leftRow2Collapsed },
                    handleDiameter = handle,
                    gap = gap,
                    handleAtStart = false
                ) {
                    Slot(6, vehicle, button, vm)
                    Slot(7, vehicle, button, vm)
                    Slot(8, vehicle, button, vm)
                }
            }

            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .size(wheelSize)
            ) {
                SteeringWheel(
                    diameter = wheelSize,
                    onSteer = { percent, active -> vm.wheel(percent, active) },
                    onHorn = { pressed -> vm.horn(pressed) }
                )
                TurnSignalButton(
                    left = true,
                    active = vehicle.signal == 1,
                    extent = button * 0.95f,
                    modifier = Modifier.align(Alignment.TopStart),
                    onClick = { vm.toggleSignal(1) }
                )
                TurnSignalButton(
                    left = false,
                    active = vehicle.signal == 2,
                    extent = button * 0.95f,
                    modifier = Modifier.align(Alignment.TopEnd),
                    onClick = { vm.toggleSignal(2) }
                )
            }
        }

        // ----- Derecha: info del vehiculo (13), botones (14-25), caja (26), pedales (27, 28)
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .width(columnWidth)
                .fillMaxHeight()
        ) {
            Column(
                modifier = Modifier.align(Alignment.TopEnd),
                verticalArrangement = Arrangement.spacedBy(gap),
                horizontalAlignment = Alignment.End
            ) {
                VehicleInfoPanel(
                    vehicle = vehicle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(panelHeight),
                    textScale = panelHeight
                )
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Slot(14, vehicle, button, vm)
                    Slot(15, vehicle, button, vm)
                    Slot(16, vehicle, button, vm)
                }
                CollapsibleRow(
                    collapsed = rightRow2Collapsed,
                    onToggle = { rightRow2Collapsed = !rightRow2Collapsed },
                    handleDiameter = handle,
                    gap = gap,
                    handleAtStart = true,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Slot(17, vehicle, button, vm)
                    Slot(18, vehicle, button, vm)
                    Slot(19, vehicle, button, vm)
                }
                CollapsibleRow(
                    collapsed = rightRow3Collapsed,
                    onToggle = { rightRow3Collapsed = !rightRow3Collapsed },
                    handleDiameter = handle,
                    gap = gap,
                    handleAtStart = true,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Slot(20, vehicle, button, vm)
                    Slot(21, vehicle, button, vm)
                    Slot(22, vehicle, button, vm)
                }
                CollapsibleRow(
                    collapsed = rightRow4Collapsed,
                    onToggle = { rightRow4Collapsed = !rightRow4Collapsed },
                    handleDiameter = handle,
                    gap = gap,
                    handleAtStart = true,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Slot(23, vehicle, button, vm)
                    Slot(24, vehicle, button, vm)
                    Slot(25, vehicle, button, vm)
                }
            }

            Row(
                modifier = Modifier.align(Alignment.BottomEnd),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.Bottom
            ) {
                if (!shifterInCenter) {
                    GearShifter(
                        selected = gear,
                        modifier = Modifier
                            .width(shifterWidth)
                            .height(shifterHeight),
                        onSelect = { vm.requestGear(it) }
                    )
                }
                Pedal(
                    label = "FRENO",
                    color = Palette.red,
                    icon = R.drawable.ic_brake,
                    modifier = Modifier
                        .width(h * 0.20f)
                        .height(h * 0.29f),
                    onChange = { percent, down -> vm.brake(percent, down) }
                )
                Pedal(
                    label = "ACEL.",
                    color = Palette.green,
                    icon = R.drawable.ic_throttle,
                    modifier = Modifier
                        .width(h * 0.15f)
                        .height(h * 0.33f),
                    onChange = { percent, down -> vm.throttle(percent, down) }
                )
            }
        }

        if (shifterInCenter) {
            GearShifter(
                selected = gear,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .width(shifterWidth)
                    .height(shifterHeight),
                onSelect = { vm.requestGear(it) }
            )
        }

        notice?.let { message ->
            NoticePill(
                message = message,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
            )
        }

        if (connection.status == LinkStatus.RECONNECTING) {
            ReconnectingOverlay(onDisconnect = vm::disconnect)
        }
    }
}
