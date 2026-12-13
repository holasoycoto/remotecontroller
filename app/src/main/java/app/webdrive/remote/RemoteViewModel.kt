package app.webdrive.remote

import android.app.Application
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.webdrive.remote.data.Prefs
import app.webdrive.remote.net.ApiResult
import app.webdrive.remote.net.ControlInput
import app.webdrive.remote.net.Gear
import app.webdrive.remote.net.VehicleAction
import app.webdrive.remote.net.VehicleState
import app.webdrive.remote.net.WebDriveClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

enum class LinkStatus { DISCONNECTED, CONNECTING, CONNECTED, RECONNECTING }

data class ConnectionUi(
    val status: LinkStatus = LinkStatus.DISCONNECTED,
    val host: String = "",
    val port: String = "",
    val pin: String = "",
    val error: String? = null
)

data class LinkStats(
    val pingMs: Int = 0,
    val avgMs: Int = 0,
    val jitterMs: Int = 0,
    val rateHz: Int = 0,
    val failed: Long = 0
)

private data class Controls(
    val steering: Int = 0,
    val throttle: Int = 0,
    val brake: Int = 0,
    val wheelDown: Boolean = false,
    val throttleDown: Boolean = false,
    val brakeDown: Boolean = false,
    val horn: Boolean = false
)

class RemoteViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = Prefs(application)

    private val _connection = MutableStateFlow(
        ConnectionUi(host = prefs.host, port = prefs.port, pin = prefs.pin)
    )
    val connection: StateFlow<ConnectionUi> = _connection.asStateFlow()

    private val _vehicle = MutableStateFlow(VehicleState.EMPTY)
    val vehicle: StateFlow<VehicleState> = _vehicle.asStateFlow()

    private val _stats = MutableStateFlow(LinkStats())
    val stats: StateFlow<LinkStats> = _stats.asStateFlow()

    private val _gear = MutableStateFlow(Gear.N)
    val gear: StateFlow<Gear> = _gear.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    private val controls = MutableStateFlow(Controls())

    /** Una sola peticion a la vez: asi las respuestas llegan en el orden en que el mod las proceso. */
    private val requestLock = Mutex()
    private var client: WebDriveClient? = null
    private var loopJob: Job? = null
    private var wifiLock: WifiManager.WifiLock? = null

    // --- Mandos que llegan de la interfaz -----------------------------------

    /** [active] es true mientras el dedo esta en el volante y mientras este vuelve al centro. */
    fun wheel(percent: Int, active: Boolean) =
        controls.update { it.copy(steering = percent.coerceIn(-100, 100), wheelDown = active) }

    fun throttle(percent: Int, down: Boolean) =
        controls.update { it.copy(throttle = percent.coerceIn(0, 100), throttleDown = down) }

    fun brake(percent: Int, down: Boolean) =
        controls.update { it.copy(brake = percent.coerceIn(0, 100), brakeDown = down) }

    fun horn(pressed: Boolean) = controls.update { it.copy(horn = pressed) }

    /**
     * Pide un cambio de marcha. Entrar en reversa con el vehiculo en movimiento se
     * rechaza: es justo el toque accidental que convierte un frenazo en marcha atras.
     */
    fun requestGear(gear: Gear) {
        if (gear == _gear.value) return
        val vehicle = _vehicle.value
        if (gear == Gear.R && vehicle.inCar && vehicle.speedKmh > REVERSE_LOCK_KMH) {
            _notices.tryEmit("Detén el vehículo para pasar a reversa.")
            return
        }
        _gear.value = gear
    }

    fun notify(message: String) {
        _notices.tryEmit(message)
    }

    // --- Acciones discretas ---------------------------------------------------

    fun perform(action: VehicleAction, value: Int) {
        val activeClient = client ?: return
        viewModelScope.launch(Dispatchers.IO) {
            when (val result = requestLock.withLock { activeClient.sendAction(action, value) }) {
                is ApiResult.Ok -> _vehicle.value = result.state
                is ApiResult.Rejected -> _notices.tryEmit(result.message)
                is ApiResult.Failure -> _notices.tryEmit(result.message)
            }
        }
    }

    /** Pasa al siguiente nivel (0/1 en interruptores, 0..3 en luces). */
    fun cycle(action: VehicleAction, levels: Int) {
        perform(action, (_vehicle.value.value(action) + 1) % levels)
    }

    /** Luz de giro: 1 izquierda, 2 derecha. Tocar la que esta activa la apaga. */
    fun toggleSignal(direction: Int) {
        perform(VehicleAction.SIGNAL, if (_vehicle.value.signal == direction) 0 else direction)
    }

    // --- Conexion -------------------------------------------------------------

    fun connect(hostText: String, portText: String, pinText: String) {
        val host = hostText.trim()
        val pin = pinText.trim()
        val port = portText.trim().toIntOrNull()
        if (host.isEmpty() || pin.isEmpty() || port == null || port !in 1..65535) {
            _connection.update { it.copy(error = "Completa la IP, un puerto válido y el PIN.") }
            return
        }

        prefs.save(host, port.toString(), pin)
        stopLoop()
        resetInputs()
        _vehicle.value = VehicleState.EMPTY
        _stats.value = LinkStats()
        client = WebDriveClient(host, port, pin)
        _connection.value = ConnectionUi(LinkStatus.CONNECTING, host, port.toString(), pin, null)
        startLoop()
    }

    fun disconnect() {
        stopLoop()
        client = null
        resetInputs()
        _vehicle.value = VehicleState.EMPTY
        _connection.update { it.copy(status = LinkStatus.DISCONNECTED, error = null) }
    }

    /** La app paso a segundo plano: se deja de enviar (el mod suelta los mandos solo). */
    fun onBackground() {
        stopLoop()
        resetInputs()
    }

    fun onForeground() {
        if (client != null && loopJob?.isActive != true) {
            startLoop()
        }
    }

    private fun resetInputs() {
        controls.value = Controls()
        _gear.value = Gear.N
    }

    private fun stopLoop() {
        loopJob?.cancel()
        loopJob = null
        releaseWifiLock()
    }

    private fun startLoop() {
        val activeClient = client ?: return
        loopJob?.cancel()
        acquireWifiLock()
        loopJob = viewModelScope.launch(Dispatchers.IO) { runLoop(activeClient) }
    }

    /**
     * Pide al Wi-Fi que no entre en ahorro de energia mientras se maneja: el ahorro es una
     * causa tipica de picos de latencia de cientos de ms (y de "microcortes") en el celular.
     */
    private fun acquireWifiLock() {
        if (wifiLock?.isHeld == true) return
        try {
            val manager = getApplication<Application>().applicationContext
                .getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            val lock = manager.createWifiLock(mode, "RemoteController")
            lock.setReferenceCounted(false)
            lock.acquire()
            wifiLock = lock
        } catch (_: RuntimeException) {
            // sin permiso o sin Wi-Fi: la app sigue funcionando igual
        }
    }

    private fun releaseWifiLock() {
        try {
            wifiLock?.takeIf { it.isHeld }?.release()
        } catch (_: RuntimeException) {
        }
        wifiLock = null
    }

    override fun onCleared() {
        releaseWifiLock()
        super.onCleared()
    }

    private fun fail(message: String) {
        client = null
        resetInputs()
        _vehicle.value = VehicleState.EMPTY
        _connection.update { it.copy(status = LinkStatus.DISCONNECTED, error = message) }
    }

    private suspend fun runLoop(activeClient: WebDriveClient) {
        val rtts = ArrayDeque<Long>()
        val okTimes = ArrayDeque<Long>()
        var totalFailed = 0L
        var lastStatsAt = 0L
        var lastOkAt = System.nanoTime() / 1_000_000

        while (currentCoroutineContext().isActive) {
            val loopStart = System.nanoTime()
            // Siempre se manda el estado ACTUAL de los mandos: apenas vuelve la conexion, el
            // vehiculo retoma lo que el usuario esta tocando en ese momento.
            val input = controls.value.toInput(_gear.value)
            val result = requestLock.withLock { activeClient.sendInput(input) }
            val connecting = _connection.value.status == LinkStatus.CONNECTING
            var failed = false

            when (result) {
                is ApiResult.Ok -> {
                    lastOkAt = System.nanoTime() / 1_000_000
                    _vehicle.value = result.state
                    if (_connection.value.status != LinkStatus.CONNECTED) {
                        _connection.update { it.copy(status = LinkStatus.CONNECTED, error = null) }
                    }

                    rtts.addLast(result.rttMs)
                    if (rtts.size > RTT_WINDOW) rtts.removeFirst()
                    okTimes.addLast(lastOkAt)
                    while (okTimes.isNotEmpty() && lastOkAt - okTimes.first() > 1000) okTimes.removeFirst()

                    if (lastOkAt - lastStatsAt >= STATS_INTERVAL_MS) {
                        lastStatsAt = lastOkAt
                        _stats.value = LinkStats(
                            pingMs = result.rttMs.toInt(),
                            avgMs = rtts.average().toInt(),
                            jitterMs = jitter(rtts),
                            rateHz = okTimes.size,
                            failed = totalFailed
                        )
                    }
                }

                is ApiResult.Rejected -> {
                    totalFailed++
                    failed = true
                    if (connecting || result.code == 403) {
                        fail(result.message)
                        return
                    }
                }

                is ApiResult.Failure -> {
                    totalFailed++
                    failed = true
                    if (connecting) {
                        fail(result.message)
                        return
                    }
                }
            }

            // "Sin senal" se decide por tiempo sin respuestas, no por cantidad de fallos.
            val silentMs = System.nanoTime() / 1_000_000 - lastOkAt
            if (silentMs > SIGNAL_LOST_AFTER_MS && _connection.value.status == LinkStatus.CONNECTED) {
                _connection.update { it.copy(status = LinkStatus.RECONNECTING) }
            }

            // Tras un fallo se reintenta enseguida (sin esperas largas): cada decima de segundo
            // perdida es tiempo en el que el mod esta sin datos.
            val elapsedMs = (System.nanoTime() - loopStart) / 1_000_000
            val pace = if (failed) RETRY_PACE_MS else SEND_INTERVAL_MS
            delay((pace - elapsedMs).coerceAtLeast(1))
        }
    }

    private fun Controls.toInput(gear: Gear): ControlInput {
        val enabled = wheelDown || throttleDown || brakeDown
        return if (enabled) {
            ControlInput(true, gear, steering, throttle, brake, horn)
        } else {
            ControlInput(false, gear, 0, 0, 0, horn)
        }
    }

    /** Variacion media entre muestras consecutivas de latencia. */
    private fun jitter(samples: ArrayDeque<Long>): Int {
        if (samples.size < 2) return 0
        var total = 0L
        for (i in 1 until samples.size) {
            total += abs(samples[i] - samples[i - 1])
        }
        return (total / (samples.size - 1)).toInt()
    }

    companion object {
        /** Intervalo entre latidos. El mod mantiene la ultima entrada ante cortes breves (ver config.lua). */
        const val SEND_INTERVAL_MS = 50L
        private const val RETRY_PACE_MS = 100L
        private const val SIGNAL_LOST_AFTER_MS = 1500L
        private const val RTT_WINDOW = 20
        private const val STATS_INTERVAL_MS = 300L

        /** Por encima de esta velocidad no se puede entrar en reversa. */
        const val REVERSE_LOCK_KMH = 5f
    }
}
