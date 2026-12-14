package app.webdrive.remote.ui

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import app.webdrive.remote.R
import app.webdrive.remote.net.VehicleAction

/**
 * Funcion asignada a un boton del esquema.
 *
 * @param levels cantidad de estados: 2 = interruptor (0/1), 4 = luces (0..3).
 * @param levelLabels texto bajo el icono segun el estado actual (si no hay, se usa [label]).
 * @param icon icono del boton; [levelIcons] lo reemplaza segun el estado (p. ej. las luces).
 */
data class SlotSpec(
    val label: String,
    val action: VehicleAction,
    val levels: Int = 2,
    val color: Color = Palette.green,
    val levelLabels: List<String>? = null,
    val blink: Boolean = false,
    @DrawableRes val icon: Int? = null,
    val levelIcons: List<Int>? = null
)

/**
 * Mapa de botones. La clave es el numero que lleva cada boton en esquema.png.
 * Para darle funcion a un boton libre (2, 3, 4, 8, 19, 23, 24, 25) basta con
 * agregar una entrada aqui y la accion correspondiente en el mod. Los iconos son
 * vectores propios en res/drawable (fuente: tools/icons.py).
 */
object Slots {
    val specs: Map<Int, SlotSpec> = mapOf(
        6 to SlotSpec(
            label = "LUCES", action = VehicleAction.LIGHTS, levels = 4, color = Palette.amber,
            levelLabels = listOf("OFF", "POS", "BAJA", "ALTA"),
            icon = R.drawable.ic_lights_off,
            levelIcons = listOf(
                R.drawable.ic_lights_off,
                R.drawable.ic_lights_position,
                R.drawable.ic_lights_low,
                R.drawable.ic_lights_high
            )
        ),
        7 to SlotSpec("BALIZA", VehicleAction.HAZARDS, color = Palette.red, blink = true, icon = R.drawable.ic_hazard),
        14 to SlotSpec("CINT.", VehicleAction.BELT, color = Palette.blue, icon = R.drawable.ic_belt),
        15 to SlotSpec("MOTOR", VehicleAction.ENGINE, levelLabels = listOf("OFF", "ON"), icon = R.drawable.ic_engine),
        16 to SlotSpec(
            label = "BLOQ.", action = VehicleAction.LOCK, color = Palette.amber,
            levelLabels = listOf("LIBRE", "BLOQ."),
            icon = R.drawable.ic_lock_open,
            levelIcons = listOf(R.drawable.ic_lock_open, R.drawable.ic_lock_closed)
        ),
        17 to SlotSpec("F.MANO", VehicleAction.HANDBRAKE, color = Palette.red, icon = R.drawable.ic_handbrake),
        18 to SlotSpec("LIMPIA", VehicleAction.WIPERS, color = Palette.blue, icon = R.drawable.ic_wipers),
        20 to SlotSpec("CRUC.", VehicleAction.CRUISE, color = Palette.blue, icon = R.drawable.ic_cruise),
        21 to SlotSpec("ALTA", VehicleAction.HIGH_BEAM, color = Palette.blue, icon = R.drawable.ic_lights_high),
        22 to SlotSpec("PUERTA", VehicleAction.DOOR, color = Palette.amber, icon = R.drawable.ic_door)
    )
}
