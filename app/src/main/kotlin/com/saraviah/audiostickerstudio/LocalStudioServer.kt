package com.saraviah.audiostickerstudio

import android.content.Context
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class LocalStudioServer(
    private val context: Context,
    private val mainActivityProvider: () -> MainActivity?,
    private val storage: StickerStorage,
    private val audioRecorder: NativeAudioRecorder,
    private val waBridge: EmbeddedWaBridge,
    private val port: Int = 8765,
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var pool: ExecutorService? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        pool = Executors.newCachedThreadPool()
        val ss = ServerSocket(port, 50, InetAddress.getByName("127.0.0.1"))
        serverSocket = ss
        Thread({
            while (running.get()) {
                try {
                    val client = ss.accept()
                    pool?.execute { handleClient(client) }
                } catch (_: Exception) {
                    if (!running.get()) break
                }
            }
        }, "LocalStudioServerAccept").start()
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        pool?.shutdownNow()
        serverSocket = null
        pool = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 120_000
            val input = BufferedInputStream(s.getInputStream(), 65536)
            val output = s.getOutputStream()

            val headerBytes = readHeaderBlock(input) ?: return
            val headerText = String(headerBytes, Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            if (lines.isEmpty()) return

            val reqParts = lines[0].split(" ")
            if (reqParts.size < 2) return
            val method = reqParts[0].uppercase(Locale.ROOT)
            val rawTarget = reqParts[1]

            val headers = mutableMapOf<String, String>()
            for (i in 1 until lines.size) {
                val idx = lines[i].indexOf(':')
                if (idx > 0) {
                    val k = lines[i].substring(0, idx).trim().lowercase(Locale.ROOT)
                    val v = lines[i].substring(idx + 1).trim()
                    headers[k] = v
                }
            }

            val qIdx = rawTarget.indexOf('?')
            val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
            val query = if (qIdx >= 0) parseQuery(rawTarget.substring(qIdx + 1)) else emptyMap()

            try {
                when (method) {
                    "GET", "HEAD" -> handleGetOrHead(path, query, headers, output, headOnly = (method == "HEAD"))
                    "POST" -> handlePost(path, query, headers, input, output)
                    else -> sendJson(output, 405, JSONObject().put("error", "Método no permitido"))
                }
            } catch (e: Exception) {
                try {
                    sendJson(output, 400, JSONObject().put("error", e.message ?: "Error interno"))
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun readHeaderBlock(input: BufferedInputStream): ByteArray? {
        val baos = ByteArrayOutputStream(1024)
        var state = 0
        while (baos.size() < 65536) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) return baos.toByteArray() else 0
                else -> 0
            }
        }
        return null
    }

    private fun parseQuery(qs: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (pair in qs.split("&")) {
            if (pair.isBlank()) continue
            val eq = pair.indexOf('=')
            val k = if (eq >= 0) URLDecoder.decode(pair.substring(0, eq), "UTF-8") else URLDecoder.decode(pair, "UTF-8")
            val v = if (eq >= 0) URLDecoder.decode(pair.substring(eq + 1), "UTF-8") else ""
            map[k] = v
        }
        return map
    }

    private fun handleGetOrHead(
        path: String,
        query: Map<String, String>,
        headers: Map<String, String>,
        output: OutputStream,
        headOnly: Boolean,
    ) {
        when {
            path == "/" || path == "/index.html" -> serveAsset(output, "web/index.html", "text/html; charset=utf-8", headOnly)
            path == "/styles.css" -> serveAsset(output, "web/styles.css", "text/css; charset=utf-8", headOnly)
            path == "/app.js" -> serveAsset(output, "web/app.js", "application/javascript; charset=utf-8", headOnly)
            path == "/mobile-bridge.js" -> serveAsset(output, "web/mobile-bridge.js", "application/javascript; charset=utf-8", headOnly)
            path.startsWith("/files/") -> {
                val parts = path.split("/", limit = 4)
                if (parts.size < 4) {
                    sendJson(output, 400, JSONObject().put("error", "Ruta inválida"))
                    return
                }
                val areaDir = when (parts[2]) {
                    "uploads" -> storage.uploadsDir
                    "salida" -> storage.salidaDir
                    "stickers_con_audio" -> storage.libraryDir
                    else -> null
                }
                if (areaDir == null) {
                    sendJson(output, 404, JSONObject().put("error", "Carpeta no válida"))
                    return
                }
                val fileName = File(URLDecoder.decode(parts[3], "UTF-8")).name
                val target = File(areaDir, fileName)
                val download = query["download"] == "1"
                serveFile(output, target, headers["range"], download, headOnly)
            }
            path == "/api/outputs" -> {
                val folder = query["folder"]?.takeIf { it.isNotBlank() }
                sendJson(
                    output,
                    200,
                    JSONObject().apply {
                        put("items", storage.listOutputs(folder))
                        put("folders", storage.listFolders())
                    },
                )
            }
            path == "/api/folders" -> sendJson(output, 200, JSONObject().put("folders", storage.listFolders()))
            path == "/api/audio-stickers" -> sendJson(output, 200, storage.listLibraryStickers())
            path == "/api/mobile/info" -> {
                val folders = storage.listFolders()
                val obj = JSONObject().apply {
                    put("mobile", true)
                    put("edition", "usuario")
                    put("enable_custom_audio", BuildConfig.ENABLE_CUSTOM_AUDIO)
                    put("require_feature_codes", BuildConfig.REQUIRE_ACCESS_CODE)
                    put("upload_audio_unlocked", AccessGateManager.isUploadAudioUnlocked(context))
                    put("voice_record_unlocked", AccessGateManager.isVoiceRecordUnlocked(context))
                    put("fixed_description", BuildConfig.FIXED_STICKER_DESCRIPTION)
                    put("max_duration_sec", BuildConfig.MAX_STICKER_DURATION_SEC)
                    put("storage_mode", "internal")
                    put("pack_count", storage.listPackStickers(30).size)
                    put("folder_count", folders.length())
                    put("pack_version", storage.getPackVersion())
                }
                sendJson(output, 200, obj)
            }
            path == "/api/audio/record/status" -> {
                if (!AccessGateManager.isVoiceRecordUnlocked(context)) {
                    sendJson(output, 403, JSONObject().put("error", "Función bloqueada. Ingresa el código para desbloquear «Grabar mi voz»."))
                    return
                }
                sendJson(output, 200, audioRecorder.status())
            }
            path == "/api/wa/status" -> {
                try {
                    if (waBridge.ensureRunning()) {
                        val res = proxyBridge("GET", "${waBridge.baseUrl}/status", null, 2500)
                        if (res.optBoolean("connected")) {
                            WaBridgeService.start(context, "Conexión con WhatsApp activa")
                        } else if (res.optBoolean("connecting")) {
                            WaBridgeService.start(context, "Vinculando WhatsApp... vuelve a la app al terminar")
                        }
                        sendJson(output, 200, res)
                        return
                    }
                } catch (_: Exception) {
                }
                sendJson(
                    output,
                    200,
                    JSONObject().apply {
                        put("running", false)
                        put("connected", false)
                        put("connecting", false)
                        put("has_saved_session", false)
                        put("qr_data_url", JSONObject.NULL)
                        put("pairing_code", JSONObject.NULL)
                        put("me_jid", JSONObject.NULL)
                        put("me_name", JSONObject.NULL)
                        put("calibrated", true)
                        put("schema", JSONObject.NULL)
                        put("last_error", JSONObject.NULL)
                    },
                )
            }
            else -> sendJson(output, 404, JSONObject().put("error", "Endpoint no encontrado"))
        }
    }

    private fun handlePost(
        path: String,
        query: Map<String, String>,
        headers: Map<String, String>,
        input: BufferedInputStream,
        output: OutputStream,
    ) {
        val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L

        if (path == "/api/upload") {
            if (query["kind"] == "audio" && !AccessGateManager.isUploadAudioUnlocked(context)) {
                drainFixed(input, contentLength)
                sendJson(output, 403, JSONObject().put("error", "Función bloqueada. Ingresa el código para desbloquear «Subir audio»."))
                return
            }
            if (contentLength <= 0 || contentLength > 250L * 1024L * 1024L) {
                drainFixed(input, contentLength)
                sendJson(output, 400, JSONObject().put("error", "Tamaño de archivo inválido (máx 250 MB)."))
                return
            }
            val origName = query["filename"] ?: "archivo.bin"
            val dotIdx = origName.lastIndexOf('.')
            val rawStem = if (dotIdx > 0) origName.substring(0, dotIdx) else origName
            val rawExt = if (dotIdx >= 0) origName.substring(dotIdx).lowercase(Locale.ROOT) else ".bin"
            val ext = rawExt.replace(Regex("[^a-zA-Z0-9.]"), "").ifEmpty { ".bin" }
            val safeBase = MediaEngine.sanitizeName(rawStem, "media")
            val savedName = "${UUID.randomUUID().toString().replace("-", "").take(8)}_${safeBase}$ext"
            val dest = File(storage.uploadsDir, savedName)

            copyFixed(input, dest, contentLength)

            val info = MediaEngine.probeMedia(dest)
            info.put("stored_name", savedName)
            info.put("url", "/files/uploads/$savedName")
            sendJson(output, 200, info)
            return
        }

        if (path == "/api/mobile/import-sticker") {
            if (contentLength <= 0 || contentLength > 10L * 1024L * 1024L) {
                drainFixed(input, contentLength)
                sendJson(output, 400, JSONObject().put("error", "Archivo inválido."))
                return
            }
            val origName = query["filename"] ?: "sticker.webp"
            val tmpFile = File.createTempFile("import_", ".webp", storage.libraryDir)
            try {
                copyFixed(input, tmpFile, contentLength)
                val dest = tmpFile.inputStream().use { storage.importStickerToLibrary(it, origName) }
                sendJson(output, 200, JSONObject().put("ok", true).put("filename", dest.name))
            } finally {
                tmpFile.delete()
            }
            return
        }

        val bodyText = readFixedString(input, contentLength)
        val body = if (bodyText.isNotBlank()) JSONObject(bodyText) else JSONObject()

        when (path) {
            "/api/generate/video" -> {
                val stored = File(body.optString("video_file", "")).name
                val vpath = File(storage.uploadsDir, stored)
                if (stored.isBlank() || !vpath.exists()) {
                    sendJson(output, 400, JSONObject().put("error", "Video no encontrado. Súbelo de nuevo."))
                    return
                }
                val rawName = if (body.isNull("name")) "sticker" else body.optString("name", "sticker").trim()
                val rawDesc = if (BuildConfig.FIXED_STICKER_DESCRIPTION.isNotEmpty()) {
                    BuildConfig.FIXED_STICKER_DESCRIPTION
                } else if (body.isNull("description")) {
                    ""
                } else {
                    body.optString("description", "").trim()
                }
                val rawFolder = when {
                    !body.isNull("folder") -> body.optString("folder", "").trim()
                    !body.isNull("pack_name") -> body.optString("pack_name", "").trim()
                    else -> StickerStorage.DEFAULT_FOLDER
                }
                val res = MediaEngine.generateFromVideo(
                    storage = storage,
                    videoPath = vpath,
                    start = body.optDouble("start", 0.0),
                    duration = body.optDouble("duration", 5.0),
                    fitMode = body.optString("fit_mode", "cover"),
                    normalizeAudio = body.optBoolean("normalize_audio", true),
                    volumeDb = body.optDouble("volume_db", 0.0),
                    name = rawName,
                    folderName = rawFolder,
                    description = rawDesc,
                )
                sendJson(output, 200, res)
            }
            "/api/unlock-feature" -> {
                val feature = body.optString("feature", "").trim()
                val code = body.optString("code", "")
                if (feature != AccessGateManager.FEATURE_UPLOAD_AUDIO &&
                    feature != AccessGateManager.FEATURE_VOICE_RECORD
                ) {
                    sendJson(output, 400, JSONObject().put("error", "Función no válida."))
                    return
                }
                val ok = AccessGateManager.verifyAndUnlockFeature(context, feature, code)
                if (!ok) {
                    sendJson(output, 400, JSONObject().put("error", "Código incorrecto. Verifica el código e inténtalo de nuevo."))
                    return
                }
                sendJson(
                    output,
                    200,
                    JSONObject().apply {
                        put("ok", true)
                        put("feature", feature)
                        put("upload_audio_unlocked", AccessGateManager.isUploadAudioUnlocked(context))
                        put("voice_record_unlocked", AccessGateManager.isVoiceRecordUnlocked(context))
                    },
                )
            }
            "/api/audio/record/start" -> {
                if (!AccessGateManager.isVoiceRecordUnlocked(context)) {
                    sendJson(output, 403, JSONObject().put("error", "Función bloqueada. Ingresa el código para desbloquear «Grabar mi voz»."))
                    return
                }
                val act = mainActivityProvider()
                if (act == null || !act.ensureRecordAudioPermission()) {
                    sendJson(output, 400, JSONObject().put("error", "Se requiere permiso de micrófono para grabar tu voz."))
                    return
                }
                sendJson(output, 200, audioRecorder.start(BuildConfig.MAX_STICKER_DURATION_SEC))
            }
            "/api/audio/record/stop" -> {
                if (!AccessGateManager.isVoiceRecordUnlocked(context)) {
                    sendJson(output, 403, JSONObject().put("error", "Función bloqueada. Ingresa el código para desbloquear «Grabar mi voz»."))
                    return
                }
                val file = audioRecorder.stop()
                val info = MediaEngine.probeMedia(file)
                info.put("stored_name", file.name)
                info.put("url", "/files/uploads/${file.name}")
                sendJson(output, 200, info)
            }
            "/api/audio/record/cancel" -> {
                if (!AccessGateManager.isVoiceRecordUnlocked(context)) {
                    sendJson(output, 403, JSONObject().put("error", "Función bloqueada. Ingresa el código para desbloquear «Grabar mi voz»."))
                    return
                }
                audioRecorder.cancel()
                sendJson(output, 200, JSONObject().put("ok", true))
            }
            "/api/generate/combo" -> {
                val vStored = File(body.optString("visual_file", "")).name
                val aStored = File(body.optString("audio_file", "")).name
                val isRecorded = audioRecorder.isRecordedVoiceFile(aStored)
                val audioSource = body.optString("audio_source", if (isRecorded) "record" else "upload")
                if (audioSource == "record" && isRecorded) {
                    if (!AccessGateManager.isVoiceRecordUnlocked(context)) {
                        sendJson(output, 403, JSONObject().put("error", "Función bloqueada. Ingresa el código para desbloquear «Grabar mi voz»."))
                        return
                    }
                } else {
                    if (!AccessGateManager.isUploadAudioUnlocked(context)) {
                        sendJson(output, 403, JSONObject().put("error", "Función bloqueada. Ingresa el código para desbloquear «Subir audio»."))
                        return
                    }
                }
                val vpath = File(storage.uploadsDir, vStored)
                val apath = File(storage.uploadsDir, aStored)
                if (vStored.isBlank() || !vpath.exists()) {
                    sendJson(output, 400, JSONObject().put("error", "Archivo visual no encontrado."))
                    return
                }
                if (aStored.isBlank() || !apath.exists()) {
                    sendJson(output, 400, JSONObject().put("error", "Archivo de audio no encontrado."))
                    return
                }
                val rawName = if (body.isNull("name")) "sticker_combo" else body.optString("name", "sticker_combo").trim()
                val rawDesc = if (BuildConfig.FIXED_STICKER_DESCRIPTION.isNotEmpty()) {
                    BuildConfig.FIXED_STICKER_DESCRIPTION
                } else if (body.isNull("description")) {
                    ""
                } else {
                    body.optString("description", "").trim()
                }
                val rawFolder = when {
                    !body.isNull("folder") -> body.optString("folder", "").trim()
                    !body.isNull("pack_name") -> body.optString("pack_name", "").trim()
                    else -> StickerStorage.DEFAULT_FOLDER
                }
                val visualEnd = if (!body.isNull("visual_end") && body.has("visual_end")) {
                    val ve = body.optDouble("visual_end", -1.0)
                    if (ve > 0.0) ve else null
                } else {
                    null
                }
                val res = MediaEngine.generateFromCombo(
                    storage = storage,
                    visualPath = vpath,
                    audioPath = apath,
                    audioStart = body.optDouble("audio_start", 0.0),
                    duration = body.optDouble("duration", 5.0),
                    visualStart = body.optDouble("visual_start", 0.0),
                    visualEnd = visualEnd,
                    loopVisual = body.optBoolean("loop_visual", true),
                    fitMode = body.optString("fit_mode", "cover"),
                    normalizeAudio = body.optBoolean("normalize_audio", true),
                    volumeDb = body.optDouble("volume_db", 0.0),
                    name = rawName,
                    packName = rawFolder,
                    publisher = rawDesc,
                    folderName = rawFolder,
                    description = rawDesc,
                )
                sendJson(output, 200, res)
            }
            "/api/mobile/delete-sticker" -> {
                val id = body.optString("id", "")
                val ok = storage.deleteOutput(id)
                if (ok) {
                    sendJson(output, 200, JSONObject().put("ok", true))
                } else {
                    sendJson(output, 404, JSONObject().put("error", "Sticker no encontrado."))
                }
            }
            "/api/folders/create" -> {
                val rawName = if (body.isNull("name")) "" else body.optString("name", "").trim()
                if (rawName.isBlank() || rawName.equals("null", ignoreCase = true)) {
                    sendJson(output, 400, JSONObject().put("error", "Escribe un nombre para la carpeta."))
                    return
                }
                val created = storage.createFolder(rawName)
                sendJson(
                    output,
                    200,
                    JSONObject().apply {
                        put("ok", true)
                        put("name", created)
                        put("folders", storage.listFolders())
                    },
                )
            }
            "/api/folders/rename" -> {
                val oldName = if (body.isNull("old_name")) "" else body.optString("old_name", "").trim()
                val newName = if (body.isNull("new_name")) "" else body.optString("new_name", "").trim()
                if (oldName.isBlank() || newName.isBlank()) {
                    sendJson(output, 400, JSONObject().put("error", "Nombre de carpeta inválido."))
                    return
                }
                if (!storage.renameFolder(oldName, newName)) {
                    sendJson(output, 400, JSONObject().put("error", "No se puede renombrar la carpeta principal."))
                    return
                }
                sendJson(
                    output,
                    200,
                    JSONObject().apply {
                        put("ok", true)
                        put("name", storage.normalizeFolderName(newName))
                        put("folders", storage.listFolders())
                    },
                )
            }
            "/api/folders/delete" -> {
                val name = if (body.isNull("name")) "" else body.optString("name", "").trim()
                if (name.isBlank()) {
                    sendJson(output, 400, JSONObject().put("error", "Carpeta inválida."))
                    return
                }
                if (!storage.deleteFolder(name)) {
                    sendJson(output, 400, JSONObject().put("error", "No se puede eliminar la carpeta principal."))
                    return
                }
                sendJson(
                    output,
                    200,
                    JSONObject().apply {
                        put("ok", true)
                        put("folders", storage.listFolders())
                    },
                )
            }
            "/api/outputs/move" -> {
                val id = if (body.isNull("id")) "" else body.optString("id", "").trim()
                val folder = if (body.isNull("folder")) "" else body.optString("folder", "").trim()
                if (id.isBlank() || folder.isBlank()) {
                    sendJson(output, 400, JSONObject().put("error", "Datos incompletos para mover sticker."))
                    return
                }
                if (!storage.moveOutputToFolder(id, folder)) {
                    sendJson(output, 404, JSONObject().put("error", "Sticker no encontrado."))
                    return
                }
                sendJson(
                    output,
                    200,
                    JSONObject().apply {
                        put("ok", true)
                        put("id", id)
                        put("folder", storage.normalizeFolderName(folder))
                        put("folders", storage.listFolders())
                    },
                )
            }
            "/api/wa/connect" -> {
                WaBridgeService.start(context, "Vinculando WhatsApp... vuelve a la app al terminar")
                if (!waBridge.ensureRunning()) {
                    WaBridgeService.stop(context)
                    sendJson(output, 400, JSONObject().put("error", "No se pudo iniciar el motor embebido de WhatsApp."))
                    return
                }
                val res = proxyBridge("POST", "${waBridge.baseUrl}/connect", body, 20_000)
                sendJson(output, 200, res)
            }
            "/api/wa/disconnect" -> {
                WaBridgeService.stop(context)
                try {
                    val res = proxyBridge("POST", "${waBridge.baseUrl}/disconnect", body, 10_000)
                    sendJson(output, 200, res)
                } catch (_: Exception) {
                    sendJson(output, 200, JSONObject().put("running", false).put("connected", false))
                }
            }
            "/api/wa/send" -> {
                val stem = File(body.optString("id", "")).name
                val metaFile = File(storage.salidaDir, "$stem.meta.json")
                if (stem.isBlank() || !metaFile.exists()) {
                    sendJson(output, 404, JSONObject().put("error", "Sticker no encontrado."))
                    return
                }
                if (!waBridge.ensureRunning()) {
                    sendJson(output, 400, JSONObject().put("error", "No se pudo iniciar el motor embebido de WhatsApp."))
                    return
                }
                val meta = JSONObject(metaFile.readText(Charsets.UTF_8))
                val webpFile = File(storage.salidaDir, meta.getString("webp_file"))
                val oggFile = File(storage.salidaDir, meta.getString("ogg_file"))
                val payload = JSONObject().apply {
                    put("webp_path", webpFile.absolutePath)
                    put("ogg_path", oggFile.absolutePath)
                    put("duration_seconds", meta.optDouble("duration", 3.0))
                    put("width", meta.optInt("webp_width", 512))
                    put("height", meta.optInt("webp_height", 512))
                    put("is_animated", meta.optBoolean("webp_animated", true))
                }
                val res = proxyBridge("POST", "${waBridge.baseUrl}/send-audio-sticker", payload, 45_000)
                WaBridgeService.start(context, "Conexión con WhatsApp activa")
                sendJson(output, 200, res)
            }
            else -> sendJson(output, 404, JSONObject().put("error", "Endpoint no encontrado"))
        }
    }

    private fun proxyBridge(method: String, targetUrl: String, payload: JSONObject?, timeoutMs: Int): JSONObject {
        val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            if (payload != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        if (payload != null) {
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val raw = stream.bufferedReader(Charsets.UTF_8).readText()
        if (code !in 200..299) {
            val err = try {
                JSONObject(raw).optString("error", raw)
            } catch (_: Exception) {
                raw
            }
            throw RuntimeException(err.ifBlank { "HTTP $code" })
        }
        return JSONObject(raw)
    }

    private fun copyFixed(input: InputStream, dest: File, totalBytes: Long) {
        val buf = ByteArray(65536)
        var remaining = totalBytes
        dest.outputStream().use { out ->
            while (remaining > 0) {
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val read = input.read(buf, 0, toRead)
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
        }
    }

    private fun drainFixed(input: InputStream, totalBytes: Long) {
        if (totalBytes <= 0) return
        val buf = ByteArray(8192)
        var remaining = totalBytes
        while (remaining > 0) {
            val read = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (read <= 0) break
            remaining -= read
        }
    }

    private fun readFixedString(input: InputStream, totalBytes: Long): String {
        if (totalBytes <= 0) return ""
        val baos = ByteArrayOutputStream(totalBytes.toInt().coerceAtMost(65536))
        val buf = ByteArray(8192)
        var remaining = totalBytes
        while (remaining > 0) {
            val read = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (read <= 0) break
            baos.write(buf, 0, read)
            remaining -= read
        }
        return String(baos.toByteArray(), Charsets.UTF_8)
    }

    private fun serveAsset(output: OutputStream, assetPath: String, mime: String, headOnly: Boolean) {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        val hdr = StringBuilder()
            .append("HTTP/1.1 200 OK\r\n")
            .append("Content-Type: $mime\r\n")
            .append("Content-Length: ${bytes.size}\r\n")
            .append("Cache-Control: no-store\r\n")
            .append("Connection: close\r\n\r\n")
        output.write(hdr.toString().toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) output.write(bytes)
        output.flush()
    }

    private fun serveFile(
        output: OutputStream,
        file: File,
        rangeHdr: String?,
        download: Boolean,
        headOnly: Boolean,
    ) {
        if (!file.exists() || !file.isFile) {
            sendJson(output, 404, JSONObject().put("error", "Archivo no encontrado"))
            return
        }
        val total = file.length()
        val mime = guessMime(file.name)
        var start = 0L
        var end = (total - 1).coerceAtLeast(0L)
        var status = 200

        if (!rangeHdr.isNullOrBlank() && total > 0) {
            val match = Regex("bytes=(\\d*)-(\\d*)").find(rangeHdr.trim())
            if (match != null) {
                val sStr = match.groupValues[1]
                val eStr = match.groupValues[2]
                if (sStr.isNotEmpty()) {
                    start = sStr.toLong()
                    end = if (eStr.isNotEmpty()) eStr.toLong() else total - 1
                } else if (eStr.isNotEmpty()) {
                    val suffix = eStr.toLong()
                    start = (total - suffix).coerceAtLeast(0L)
                    end = total - 1
                }
                if (start > end || start >= total) {
                    val h = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$total\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    output.write(h.toByteArray(Charsets.ISO_8859_1))
                    output.flush()
                    return
                }
                end = end.coerceAtMost(total - 1)
                status = 206
            }
        }

        val chunkLen = if (total > 0) (end - start + 1) else 0L
        val statusText = if (status == 206) "206 Partial Content" else "200 OK"
        val hdr = StringBuilder()
            .append("HTTP/1.1 $statusText\r\n")
            .append("Content-Type: $mime\r\n")
            .append("Accept-Ranges: bytes\r\n")
            .append("Content-Length: $chunkLen\r\n")
        if (status == 206) {
            hdr.append("Content-Range: bytes $start-$end/$total\r\n")
        }
        if (download) {
            hdr.append("Content-Disposition: attachment; filename=\"${file.name}\"\r\n")
        }
        hdr.append("Connection: close\r\n\r\n")
        output.write(hdr.toString().toByteArray(Charsets.ISO_8859_1))

        if (!headOnly && chunkLen > 0) {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val buf = ByteArray(65536)
                var remaining = chunkLen
                while (remaining > 0) {
                    val read = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    remaining -= read
                }
            }
        }
        output.flush()
    }

    private fun sendJson(output: OutputStream, status: Int, payload: JSONObject) {
        val bytes = payload.toString().toByteArray(Charsets.UTF_8)
        val statusMsg = when (status) {
            200 -> "200 OK"
            400 -> "400 Bad Request"
            403 -> "403 Forbidden"
            404 -> "404 Not Found"
            405 -> "405 Method Not Allowed"
            else -> "$status Error"
        }
        val hdr = "HTTP/1.1 $statusMsg\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        output.write(hdr.toByteArray(Charsets.ISO_8859_1))
        output.write(bytes)
        output.flush()
    }

    private fun guessMime(name: String): String {
        val ext = File(name).extension.lowercase(Locale.ROOT)
        return when (ext) {
            "webp" -> "image/webp"
            "ogg", "opus" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "gif" -> "image/gif"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "css" -> "text/css; charset=utf-8"
            "js" -> "application/javascript; charset=utf-8"
            "html" -> "text/html; charset=utf-8"
            "json" -> "application/json; charset=utf-8"
            else -> "application/octet-stream"
        }
    }
}
