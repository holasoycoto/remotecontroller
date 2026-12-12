package app.webdrive.remote.ui

import androidx.compose.ui.graphics.Color
import app.webdrive.remote.net.VehicleAction

/**
 * Funcion asignada a un boton del esquema.
 *
 * @param levels cantidad de estados: 2 = interruptor (0/1), 4 = luces (0..3).
 * @param levelLabels texto bajo la etiqueta segun el estado actual.
 */
data class SlotSpec(
    val label: String,
    val action: VehicleAction,
    val levels: Int = 2,
    val color: Color = Palette.green,
    val levelLabels: List<String>? = null,
    val blink: Boolean = false
)

/**
 * Mapa de botones. La clave es el numero que lleva cada boton en esquema.png.
 * Para darle funcion a un boton libre (2, 3, 4, 8, 16, 19, 23, 24, 25) basta con
 * agregar una entrada aqui y la accion correspondiente en el mod.
 */
object Slots {
    val specs: Map<Int, SlotSpec> = mapOf(
        6 to SlotSpec("LUCES", VehicleAction.LIGHTS, levels = 4, color = Palette.amber,
            levelLabels = listOf("OFF", "POS", "BAJA", "ALTA")),
        7 to SlotSpec("BALIZA", VehicleAction.HAZARDS, color = Palette.red, blink = true),
        14 to SlotSpec("CINT.", VehicleAction.BELT, color = Palette.blue),
        15 to SlotSpec("MOTOR", VehicleAction.ENGINE, levelLabels = listOf("OFF", "ON")),
        17 to SlotSpec("F.MANO", VehicleAction.HANDBRAKE, color = Palette.red),
        18 to SlotSpec("LIMPIA", VehicleAction.WIPERS, color = Palette.blue),
        20 to SlotSpec("CRUC.", VehicleAction.CRUISE, color = Palette.blue),
        21 to SlotSpec("LUZ\nALTA", VehicleAction.HIGH_BEAM, color = Palette.blue),
        22 to SlotSpec("PUERTA", VehicleAction.DOOR, color = Palette.amber)
    )
}
