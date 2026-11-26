package com.saraviah.audiostickerstudio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

class StickerStorage(private val context: Context) {

    companion object {
        const val DEFAULT_FOLDER = "Mis Stickers"
        private const val PREFS_FOLDERS_KEY = "sticker_folders_json"
    }

    // Almacenamiento interno privado de la app (sin archivos MP4 ni carpetas públicas intermediarias)
    val rootDir: File = File(context.filesDir, "AudioStickerStudio").apply { mkdirs() }

    val uploadsDir: File = File(rootDir, "uploads").apply { mkdirs() }
    val salidaDir: File = File(rootDir, "salida").apply { mkdirs() }
    val libraryDir: File = File(rootDir, "stickers_con_audio").apply { mkdirs() }
    val trayIconFile: File = File(rootDir, "tray_icon_v2.png")

    private val prefs = context.getSharedPreferences("audio_sticker_prefs", Context.MODE_PRIVATE)

    fun getPackVersion(): Long {
        val cur = prefs.getLong("wa_pack_version", 1L)
        return if (cur < 1L) 1L else cur
    }

    fun bumpPackVersion(): Long {
        val next = maxOf(getPackVersion() + 1L, System.currentTimeMillis() / 1000L)
        prefs.edit().putLong("wa_pack_version", next).apply()
        return next
    }

    fun normalizeFolderName(raw: String?): String {
        val cleaned = (raw ?: "")
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.take(32).ifEmpty { DEFAULT_FOLDER }
    }

    fun folderToPackId(folderName: String?): String {
        if (folderName.isNullOrBlank()) return StickerContentProvider.PACK_ID
        val norm = normalizeFolderName(folderName)
        val slug = norm.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(24)
            .ifEmpty { "pack" }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(norm.lowercase(Locale.ROOT).toByteArray(Charsets.UTF_8))
        val hex = digest.take(4).joinToString("") { "%02x".format(it) }
        return "pack_${slug}_$hex"
    }

    private fun readSavedFolders(): MutableList<String> {
        val raw = prefs.getString(PREFS_FOLDERS_KEY, null)
        val list = mutableListOf<String>()
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val name = normalizeFolderName(arr.optString(i, ""))
                    if (list.none { it.equals(name, ignoreCase = true) }) {
                        list.add(name)
                    }
                }
            } catch (_: Exception) {
            }
        }
        if (list.none { it.equals(DEFAULT_FOLDER, ignoreCase = true) }) {
            list.add(0, DEFAULT_FOLDER)
        }
        return list
    }

    private fun saveFolders(folders: List<String>) {
        val arr = JSONArray()
        val seen = mutableSetOf<String>()
        arr.put(DEFAULT_FOLDER)
        seen.add(DEFAULT_FOLDER.lowercase(Locale.ROOT))
        for (f in folders) {
            val norm = normalizeFolderName(f)
            if (seen.add(norm.lowercase(Locale.ROOT))) {
                arr.put(norm)
            }
        }
        prefs.edit().putString(PREFS_FOLDERS_KEY, arr.toString()).apply()
    }

    fun createFolder(rawName: String): String {
        val norm = normalizeFolderName(rawName)
        val saved = readSavedFolders()
        val existing = saved.firstOrNull { it.equals(norm, ignoreCase = true) }
        if (existing != null) return existing
        saved.add(norm)
        saveFolders(saved)
        return norm
    }

    private fun readFolderName(obj: JSONObject): String {
        val rawFolder = obj.optString("folder", "").trim()
        if (rawFolder.isNotEmpty()) return normalizeFolderName(rawFolder)
        return normalizeFolderName(obj.optString("pack_name", ""))
    }

    fun renameFolder(oldRaw: String, newRaw: String): Boolean {
        val oldName = normalizeFolderName(oldRaw)
        val newName = normalizeFolderName(newRaw)
        if (oldName.equals(DEFAULT_FOLDER, ignoreCase = true)) return false

        val metas = salidaDir.listFiles { f -> f.isFile && f.name.endsWith(".meta.json") } ?: emptyArray()
        for (mf in metas) {
            try {
                val obj = JSONObject(mf.readText(Charsets.UTF_8))
                val cur = readFolderName(obj)
                if (cur.equals(oldName, ignoreCase = true)) {
                    obj.put("folder", newName)
                    obj.put("pack_name", newName)
                    mf.writeText(obj.toString(2), Charsets.UTF_8)
                }
            } catch (_: Exception) {
            }
        }

        val saved = readSavedFolders()
        val updated = mutableListOf<String>()
        var insertedNew = false
        for (entry in saved) {
            if (entry.equals(oldName, ignoreCase = true)) {
                if (!insertedNew) {
                    updated.add(newName)
                    insertedNew = true
                }
            } else if (!entry.equals(newName, ignoreCase = true)) {
                updated.add(entry)
            } else {
                updated.add(entry)
                insertedNew = true
            }
        }
        if (!insertedNew) updated.add(newName)
        saveFolders(updated)
        bumpPackVersion()
        return true
    }

    fun deleteFolder(rawName: String): Boolean {
        val name = normalizeFolderName(rawName)
        if (name.equals(DEFAULT_FOLDER, ignoreCase = true)) return false

        val metas = salidaDir.listFiles { f -> f.isFile && f.name.endsWith(".meta.json") } ?: emptyArray()
        for (mf in metas) {
            try {
                val obj = JSONObject(mf.readText(Charsets.UTF_8))
                val cur = readFolderName(obj)
                if (cur.equals(name, ignoreCase = true)) {
                    obj.put("folder", DEFAULT_FOLDER)
                    obj.put("pack_name", DEFAULT_FOLDER)
                    mf.writeText(obj.toString(2), Charsets.UTF_8)
                }
            } catch (_: Exception) {
            }
        }

        val remaining = readSavedFolders().filterNot { it.equals(name, ignoreCase = true) }
        saveFolders(remaining)
        bumpPackVersion()
        return true
    }

    fun moveOutputToFolder(stem: String, targetFolderRaw: String): Boolean {
        val safeStem = File(stem).name
        if (safeStem.isBlank()) return false
        val metaFile = File(salidaDir, "$safeStem.meta.json")
        if (!metaFile.exists()) return false

        val folder = createFolder(targetFolderRaw)
        val obj = JSONObject(metaFile.readText(Charsets.UTF_8))
        obj.put("folder", folder)
        obj.put("pack_name", folder)
        metaFile.writeText(obj.toString(2), Charsets.UTF_8)
        bumpPackVersion()
        return true
    }

    private data class FolderStat(
        val name: String,
        var count: Int = 0,
        var validPackCount: Int = 0,
        var previewWebp: String = "",
    )

    fun listFolders(): JSONArray {
        val map = linkedMapOf<String, FolderStat>()
        for (saved in readSavedFolders()) {
            val key = saved.lowercase(Locale.ROOT)
            if (!map.containsKey(key)) {
                map[key] = FolderStat(saved)
            }
        }

        val metas = (salidaDir.listFiles { f -> f.isFile && f.name.endsWith(".meta.json") }
            ?: emptyArray())
            .sortedByDescending { it.lastModified() }

        for (mf in metas) {
            try {
                val obj = JSONObject(mf.readText(Charsets.UTF_8))
                val webpName = obj.optString("webp_file", "")
                val webpFile = if (webpName.isNotEmpty()) File(salidaDir, webpName) else null
                if (webpFile == null || !webpFile.exists()) continue

                val folderName = readFolderName(obj)
                val key = folderName.lowercase(Locale.ROOT)
                val stat = map.getOrPut(key) { FolderStat(folderName) }
                stat.count += 1
                if (stat.previewWebp.isEmpty()) stat.previewWebp = webpName

                val w = obj.optInt("webp_width", 0)
                val h = obj.optInt("webp_height", 0)
                val anim = obj.optBoolean("webp_animated", false)
                val durMs = obj.optInt("webp_duration_ms", 0)
                if (webpFile.length() in 1..(500L * 1024L) &&
                    w == 512 && h == 512 && anim && durMs <= 10_000
                ) {
                    stat.validPackCount += 1
                }
            } catch (_: Exception) {
            }
        }

        val ordered = map.values.sortedWith(
            compareBy<FolderStat> { !it.name.equals(DEFAULT_FOLDER, ignoreCase = true) }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        )

        val arr = JSONArray()
        for (st in ordered) {
            arr.put(JSONObject().apply {
                put("name", st.name)
                put("pack_id", folderToPackId(st.name))
                put("count", st.count)
                put("valid_pack_count", st.validPackCount)
                put("preview_webp", if (st.previewWebp.isEmpty()) JSONObject.NULL else st.previewWebp)
                put("is_default", st.name.equals(DEFAULT_FOLDER, ignoreCase = true))
            })
        }
        return arr
    }

    fun resolveFolderByPackId(packId: String?): Pair<Boolean, String?> {
        if (packId.isNullOrBlank() || packId == StickerContentProvider.PACK_ID) {
            return true to null
        }
        val folders = listFolders()
        for (i in 0 until folders.length()) {
            val f = folders.optJSONObject(i) ?: continue
            if (f.optString("pack_id", "") == packId) {
                return true to f.optString("name", DEFAULT_FOLDER)
            }
        }
        return false to null
    }

    fun ensureTrayIcon(): File {
        if (trayIconFile.exists() && trayIconFile.length() in 101..50_000) {
            return trayIconFile
        }
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111113")
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(4f, 4f, 92f, 92f), 22f, 22f, bgPaint)

        // Sticker blanco con esquina doblada
        val stickerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val stickerPath = Path().apply {
            moveTo(28f, 20f)
            lineTo(62f, 20f)
            quadTo(76f, 20f, 76f, 34f)
            lineTo(76f, 62f)
            lineTo(62f, 76f)
            lineTo(28f, 76f)
            quadTo(20f, 76f, 20f, 68f)
            lineTo(20f, 28f)
            quadTo(20f, 20f, 28f, 20f)
            close()
        }
        canvas.drawPath(stickerPath, stickerPaint)

        val foldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D4D4D8")
            style = Paint.Style.FILL
        }
        val foldPath = Path().apply {
            moveTo(62f, 65f)
            quadTo(62f, 62f, 65f, 62f)
            lineTo(76f, 62f)
            lineTo(62f, 76f)
            close()
        }
        canvas.drawPath(foldPath, foldPaint)

        // 5 barras de onda de audio
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111113")
            style = Paint.Style.STROKE
            strokeWidth = 4.2f
            strokeCap = Paint.Cap.ROUND
        }
        val bars = listOf(
            floatArrayOf(33f, 43f, 52f),
            floatArrayOf(40.5f, 37f, 58f),
            floatArrayOf(48f, 32f, 63f),
            floatArrayOf(55.5f, 39f, 56f),
            floatArrayOf(63f, 43f, 52f),
        )
        for (b in bars) {
            canvas.drawLine(b[0], b[1], b[0], b[2], barPaint)
        }

        trayIconFile.outputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
        return trayIconFile
    }

    fun listOutputs(folderFilter: String? = null): JSONArray {
        val metaFiles = (salidaDir.listFiles { f -> f.isFile && f.name.endsWith(".meta.json") }
            ?: emptyArray())
            .sortedByDescending { it.lastModified() }

        val targetFolder = folderFilter?.takeIf { it.isNotBlank() }?.let { normalizeFolderName(it) }
        val arr = JSONArray()
        for (mf in metaFiles) {
            try {
                val obj = JSONObject(mf.readText(Charsets.UTF_8))
                val webpName = obj.optString("webp_file", "")
                if (webpName.isNotEmpty() && File(salidaDir, webpName).exists()) {
                    val normFolder = readFolderName(obj)
                    val title = obj.optString("title", "").trim().ifEmpty { obj.optString("id", "") }
                    val desc = obj.optString("description", "").trim()
                    obj.put("folder", normFolder)
                    obj.put("pack_name", normFolder)
                    obj.put("title", title)
                    obj.put("description", desc)
                    if (targetFolder == null || normFolder.equals(targetFolder, ignoreCase = true)) {
                        arr.put(obj)
                    }
                }
            } catch (_: Exception) {
                // ignore malformed metadata
            }
        }
        return arr
    }

    fun listPackStickers(maxCount: Int = 30, folderName: String? = null): List<Pair<File, JSONObject>> {
        val result = mutableListOf<Pair<File, JSONObject>>()
        val targetFolder = folderName?.takeIf { it.isNotBlank() }?.let { normalizeFolderName(it) }
        val metas = (salidaDir.listFiles { f -> f.isFile && f.name.endsWith(".meta.json") }
            ?: emptyArray())
            .sortedByDescending { it.lastModified() }

        for (mf in metas) {
            if (result.size >= maxCount) break
            try {
                val obj = JSONObject(mf.readText(Charsets.UTF_8))
                val folder = readFolderName(obj)
                if (targetFolder != null && !folder.equals(targetFolder, ignoreCase = true)) {
                    continue
                }
                val webpFile = File(salidaDir, obj.optString("webp_file", ""))
                val w = obj.optInt("webp_width", 0)
                val h = obj.optInt("webp_height", 0)
                val anim = obj.optBoolean("webp_animated", false)
                val durMs = obj.optInt("webp_duration_ms", 0)
                if (webpFile.exists() &&
                    webpFile.length() in 1..(500L * 1024L) &&
                    w == 512 && h == 512 && anim && durMs <= 10_000
                ) {
                    result.add(webpFile to obj)
                }
            } catch (_: Exception) {
            }
        }
        return result
    }

    fun deleteOutput(stem: String): Boolean {
        val safeStem = File(stem).name
        if (safeStem.isBlank()) return false
        val metaFile = File(salidaDir, "$safeStem.meta.json")
        var deleted = false
        if (metaFile.exists()) {
            try {
                val obj = JSONObject(metaFile.readText(Charsets.UTF_8))
                val webp = obj.optString("webp_file", "")
                val ogg = obj.optString("ogg_file", "")
                if (webp.isNotEmpty()) File(salidaDir, File(webp).name).delete()
                if (ogg.isNotEmpty()) File(salidaDir, File(ogg).name).delete()
            } catch (_: Exception) {
            }
            deleted = metaFile.delete() || deleted
        }
        File(salidaDir, "$safeStem.webp").let { if (it.exists()) deleted = it.delete() || deleted }
        File(salidaDir, "$safeStem.ogg").let { if (it.exists()) deleted = it.delete() || deleted }
        if (deleted) bumpPackVersion()
        return deleted
    }

    fun listLibraryStickers(): JSONObject {
        val items = JSONArray()
        val files = (libraryDir.listFiles { f -> f.isFile && f.name.lowercase().endsWith(".webp") }
            ?: emptyArray())
            .sortedByDescending { it.lastModified() }

        for (wf in files) {
            try {
                val info = WebpExif.parseWebpInfo(wf)
                val exif = info.optJSONObject("exif")
                items.put(JSONObject().apply {
                    put("filename", wf.name)
                    put("size_bytes", info.optInt("size_bytes", wf.length().toInt()))
                    put("width", info.optInt("width", 512))
                    put("height", info.optInt("height", 512))
                    put("animated", info.optBoolean("animated", true))
                    put("frames", info.optInt("frames", 1))
                    put("duration_ms", info.optInt("duration_ms", 0))
                    put("sound_sha256", info.opt("sound_sha256") ?: JSONObject.NULL)
                    put("pack_name", exif?.optString("sticker-pack-name", "") ?: "")
                    put("pack_publisher", exif?.optString("sticker-pack-publisher", "") ?: "")
                })
            } catch (_: Exception) {
            }
        }
        return JSONObject().apply {
            put("scanned_at", JSONObject.NULL)
            put("total_scanned", items.length())
            put("total_saved", items.length())
            put("items", items)
        }
    }

    fun importStickerToLibrary(input: InputStream, rawName: String): File {
        val safeBase = MediaEngine.sanitizeName(File(rawName).nameWithoutExtension, "sticker")
        var dest = File(libraryDir, "$safeBase.webp")
        if (dest.exists()) {
            dest = File(libraryDir, "${safeBase}_${System.currentTimeMillis() % 10000}.webp")
        }
        dest.outputStream().use { out -> input.copyTo(out) }
        return dest
    }

    fun saveToDownloads(source: File, mimeType: String): String {
        if (!source.exists()) return ""
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val relPath = "${Environment.DIRECTORY_DOWNLOADS}/AudioStickerStudio"
                val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, source.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(collection, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        source.inputStream().use { input -> input.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "$relPath/${source.name}"
                } else {
                    ""
                }
            } else {
                val baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val targetDir = File(baseDir, "AudioStickerStudio").apply { mkdirs() }
                val dest = File(targetDir, source.name)
                source.copyTo(dest, overwrite = true)
                dest.absolutePath
            }
        } catch (_: Exception) {
            ""
        }
    }
}
