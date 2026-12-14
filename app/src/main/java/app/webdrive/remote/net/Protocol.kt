package app.webdrive.remote.net

import java.net.URLEncoder

/** Cambio seleccionado. El orden de declaracion es el del selector (arriba a abajo). */
enum class Gear(val wire: String) {
    R("R"), N("N"), D("D");

    companion object {
        fun fromWire(value: String?): Gear? = values().firstOrNull { it.wire == value }
    }
}

/** Acciones discretas que entiende el mod (POST /action). */
enum class VehicleAction(val wire: String) {
    ENGINE("engine"),
    LOCK("lock"),
    LIGHTS("lights"),
    HIGH_BEAM("highbeam"),
    HAZARDS("hazards"),
    SIGNAL("signal"),
    BELT("belt"),
    HANDBRAKE("handbrake"),
    WIPERS("wipers"),
    CRUISE("cruise"),
    DOOR("door")
}

/** Mandos analogicos que se envian continuamente (POST /input). */
data class ControlInput(
    val enabled: Boolean = false,
    val gear: Gear = Gear.N,
    val steering: Int = 0,   // -100..100
    val throttle: Int = 0,   // 0..100
    val brake: Int = 0,      // 0..100
    val horn: Boolean = false
)

/** Estado del vehiculo tal como lo informa el mod en cada respuesta. */
data class VehicleState(
    val inCar: Boolean = false,
    val speedKmh: Float = 0f,
    val gear: Gear = Gear.N,
    val gearNumber: Int = 0,    // marcha real del auto (getCarCurrentGear), 0 si no se conoce
    val passengers: Int = 0,
    val passengerCapacity: Int = 0,
    val active: Boolean = false,
    val engine: Boolean = false,
    val locked: Boolean = false,
    val lights: Int = 0,        // 0 apagadas, 1 posicion, 2 baja, 3 alta
    val highBeam: Boolean = false,
    val hazards: Boolean = false,
    val signal: Int = 0,        // 0 nada, 1 izquierda, 2 derecha
    val belt: Boolean = false,
    val handbrake: Boolean = false,
    val wipers: Boolean = false,
    val cruise: Boolean = false,
    val cruiseSpeedKmh: Int = 0,
    val door: Boolean = false
) {
    /** Valor actual de una accion (0/1, o 0..3 en luces y 0..2 en giro). */
    fun value(action: VehicleAction): Int = when (action) {
        VehicleAction.ENGINE -> engine.toInt()
        VehicleAction.LOCK -> locked.toInt()
        VehicleAction.LIGHTS -> lights
        VehicleAction.HIGH_BEAM -> highBeam.toInt()
        VehicleAction.HAZARDS -> hazards.toInt()
        VehicleAction.SIGNAL -> signal
        VehicleAction.BELT -> belt.toInt()
        VehicleAction.HANDBRAKE -> handbrake.toInt()
        VehicleAction.WIPERS -> wipers.toInt()
        VehicleAction.CRUISE -> cruise.toInt()
        VehicleAction.DOOR -> door.toInt()
    }

    companion object {
        val EMPTY = VehicleState()
    }
}

private fun Boolean.toInt(): Int = if (this) 1 else 0

object Protocol {
    const val VERSION = "2"
    const val DEFAULT_PORT = 8765

    fun encodeInput(pin: String, input: ControlInput): String {
        // Igual que la pagina web: sin tocar nada se mandan ceros.
        val active = input.enabled
        return form(
            "pin" to pin,
            "enabled" to (if (active) "1" else "0"),
            "gear" to input.gear.wire,
            "steering" to (if (active) input.steering else 0).toString(),
            "throttle" to (if (active) input.throttle else 0).toString(),
            "brake" to (if (active) input.brake else 0).toString(),
            "horn" to (if (input.horn) "1" else "0")
        )
    }

    fun encodeAction(pin: String, action: VehicleAction, value: Int): String =
        form("pin" to pin, "name" to action.wire, "value" to value.toString())

    /** Devuelve null si el cuerpo no es una respuesta del protocolo v2. */
    fun parseState(body: String): VehicleState? {
        val fields = HashMap<String, String>()
        for (pair in body.trim().split('&')) {
            val separator = pair.indexOf('=')
            if (separator > 0) {
                fields[pair.substring(0, separator)] = pair.substring(separator + 1)
            }
        }
        if (fields["v"] != VERSION) return null

        fun int(key: String): Int = fields[key]?.toIntOrNull() ?: 0
        fun flag(key: String): Boolean = int(key) != 0

        return VehicleState(
            inCar = flag("inCar"),
            speedKmh = fields["speed"]?.toFloatOrNull() ?: 0f,
            gear = Gear.fromWire(fields["gear"]) ?: Gear.N,
            gearNumber = int("gearNum").coerceAtLeast(0),
            passengers = int("pax"),
            passengerCapacity = int("paxMax"),
            active = flag("active"),
            engine = flag("engine"),
            locked = flag("lock"),
            lights = int("lights").coerceIn(0, 3),
            highBeam = flag("highbeam"),
            hazards = flag("hazards"),
            signal = int("signal").coerceIn(0, 2),
            belt = flag("belt"),
            handbrake = flag("handbrake"),
            wipers = flag("wipers"),
            cruise = flag("cruise"),
            cruiseSpeedKmh = int("cruiseSpeed"),
            door = flag("door")
        )
    }

    private fun form(vararg pairs: Pair<String, String>): String =
        pairs.joinToString("&") { (key, value) -> key + "=" + URLEncoder.encode(value, "UTF-8") }
}
