package com.saraviah.audiostickerstudio

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class EmbeddedWaBridge(
    private val context: Context,
    private val storage: StickerStorage,
    private val port: Int = 8766,
) {
    companion object {
        private const val TAG = "EmbeddedWaBridge"
    }

    private val lock = Any()
    private var process: Process? = null

    val baseUrl: String = "http://127.0.0.1:$port"

    private fun getActiveDnsServers(): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork
            val lp = if (network != null) cm.getLinkProperties(network) else null
            val ips = lp?.dnsServers?.mapNotNull { it.hostAddress }?.filter { it.isNotBlank() } ?: emptyList()
            if (ips.isNotEmpty()) ips.joinToString(",") else "1.1.1.1,8.8.8.8"
        } catch (_: Exception) {
            "1.1.1.1,8.8.8.8"
        }
    }

    private fun isListening(): Boolean {
        return try {
            val conn = (URL("$baseUrl/status").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 700
                readTimeout = 700
            }
            val ok = conn.responseCode == 200
            conn.disconnect()
            ok
        } catch (_: Exception) {
            false
        }
    }

    fun ensureRunning(): Boolean {
        if (isListening()) return true

        synchronized(lock) {
            if (isListening()) return true

            val bin = File(context.applicationInfo.nativeLibraryDir, "libwabridge.so")
            if (!bin.exists()) {
                Log.e(TAG, "No se encontró el binario nativo en ${bin.absolutePath}")
                return false
            }

            val existing = process
            if (existing == null || !existing.isAlive) {
                val dataDir = File(storage.rootDir, "wa_session").apply { mkdirs() }
                val pb = ProcessBuilder(bin.absolutePath)
                pb.directory(dataDir)
                pb.redirectErrorStream(true)
                val env = pb.environment()
                env["WA_DATA_DIR"] = dataDir.absolutePath
                env["WA_PORT"] = port.toString()
                env["ANDROID_DNS"] = getActiveDnsServers()

                val proc = pb.start()
                process = proc

                Thread({
                    try {
                        proc.inputStream.bufferedReader().forEachLine { line ->
                            Log.i(TAG, line)
                        }
                    } catch (_: Exception) {
                    }
                }, "WaBridgeLogReader").start()
            }
        }

        val deadline = System.currentTimeMillis() + 6_000L
        while (System.currentTimeMillis() < deadline) {
            if (isListening()) return true
            try {
                Thread.sleep(200)
            } catch (_: InterruptedException) {
                break
            }
        }
        return false
    }

    fun stop() {
        synchronized(lock) {
            try {
                process?.destroy()
            } catch (_: Exception) {
            }
            process = null
        }
    }
}
