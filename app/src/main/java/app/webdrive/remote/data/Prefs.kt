package app.webdrive.remote.data

import android.content.Context
import app.webdrive.remote.net.Protocol

/** Ultimos datos de conexion usados (IP, puerto y PIN). */
class Prefs(context: Context) {
    private val preferences = context.getSharedPreferences("remote_controller", Context.MODE_PRIVATE)

    val host: String get() = preferences.getString("host", "") ?: ""
    val port: String get() = preferences.getString("port", Protocol.DEFAULT_PORT.toString()) ?: Protocol.DEFAULT_PORT.toString()
    val pin: String get() = preferences.getString("pin", "") ?: ""

    fun save(host: String, port: String, pin: String) {
        preferences.edit()
            .putString("host", host)
            .putString("port", port)
            .putString("pin", pin)
            .apply()
    }
}
