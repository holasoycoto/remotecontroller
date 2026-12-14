package app.webdrive.remote.net

import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

sealed interface ApiResult {
    /** Respuesta correcta del mod. [rttMs] es la latencia de ida y vuelta. */
    data class Ok(val state: VehicleState, val rttMs: Long) : ApiResult

    /** El mod respondio con un error HTTP (PIN incorrecto, accion rechazada...). */
    data class Rejected(val code: Int, val message: String) : ApiResult

    /** No hubo respuesta usable (red caida, tiempo agotado, mod desactualizado...). */
    data class Failure(val message: String) : ApiResult
}

/**
 * Cliente bloqueante del protocolo v2. Llamarlo siempre fuera del hilo principal.
 * El mod cierra la conexion tras cada respuesta, asi que cada llamada abre un socket.
 */
class WebDriveClient(
    private val host: String,
    private val port: Int,
    private val pin: String,
    private val connectTimeoutMs: Int = 500,
    private val readTimeoutMs: Int = 800
) {
    fun sendInput(input: ControlInput): ApiResult =
        post("/input", Protocol.encodeInput(pin, input))

    fun sendAction(action: VehicleAction, value: Int): ApiResult =
        post("/action", Protocol.encodeAction(pin, action, value))

    private fun post(path: String, body: String): ApiResult {
        val started = System.nanoTime()
        var connection: HttpURLConnection? = null
        try {
            connection = URL("http://$host:$port$path").openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.useCaches = false
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "text/plain")
            connection.setRequestProperty("Connection", "close")

            val bytes = body.toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val rttMs = (System.nanoTime() - started) / 1_000_000

            if (code !in 200..299) {
                return ApiResult.Rejected(code, describeHttp(code, text))
            }
            val state = Protocol.parseState(text)
                ?: return ApiResult.Failure(
                    "El mod no responde con el protocolo v2. Actualiza los archivos de moonloader/."
                )
            return ApiResult.Ok(state, rttMs)
        } catch (error: IOException) {
            return ApiResult.Failure(describeNetwork(error))
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        fun describeNetwork(error: IOException): String = when (error) {
            is SocketTimeoutException -> "El juego no respondió a tiempo."
            is ConnectException -> "No se pudo conectar. Revisa la IP, el puerto y que el celular esté en la misma red Wi-Fi."
            is UnknownHostException -> "Dirección inválida."
            else -> error.message?.takeIf { it.isNotBlank() } ?: "Error de red."
        }

        fun describeHttp(code: Int, body: String): String = when (code) {
            403 -> "PIN incorrecto (el PIN cambia cada vez que se carga el mod)."
            409 -> when {
                body.contains("Not in a vehicle") -> "No estás dentro de un vehículo."
                body.contains("busy") -> "El juego tiene el chat o un diálogo abierto."
                body.contains("gear D") -> "El crucero necesita la marcha D."
                body.contains("Speed too low") -> "Velocidad muy baja para activar el crucero."
                else -> "El juego rechazó la acción."
            }
            429 -> "Demasiados intentos con un PIN incorrecto. Espera unos segundos y vuelve a probar."
            501 -> "Esta función no está disponible en el servidor."
            400 -> "El servidor rechazó la solicitud."
            else -> "Error del servidor ($code)."
        }
    }
}
