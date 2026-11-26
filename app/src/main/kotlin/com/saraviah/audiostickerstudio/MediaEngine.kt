package com.saraviah.audiostickerstudio

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object MediaEngine {

    private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "bmp", "tiff", "tif")
    private val GIF_EXTS = setOf("gif")
    private val MAX_STICKER_DURATION: Double
        get() = BuildConfig.MAX_STICKER_DURATION_SEC.toDouble()

    fun sanitizeName(name: String?, defaultName: String = "sticker"): String {
        val cleaned = (name ?: "").trim()
            .replace(Regex("[^a-zA-Z0-9_\\-]+"), "_")
            .trim('_')
        return cleaned.take(48).ifEmpty { defaultName }
    }

    fun probeMedia(file: File): JSONObject {
        val session = FFprobeKit.executeWithArguments(
            arrayOf(
                "-v", "quiet",
                "-print_format", "json",
                "-show_format",
                "-show_streams",
                file.absolutePath,
            )
        )
        if (!ReturnCode.isSuccess(session.returnCode)) {
            throw RuntimeException("ffprobe falló para ${file.name}: ${session.failStackTrace ?: session.output ?: ""}")
        }

        val data = JSONObject(session.output ?: "{}")
        val streams = data.optJSONArray("streams") ?: JSONArray()
        val fmt = data.optJSONObject("format") ?: JSONObject()

        var vStream: JSONObject? = null
        var aStream: JSONObject? = null
        for (i in 0 until streams.length()) {
            val s = streams.optJSONObject(i) ?: continue
            val ctype = s.optString("codec_type", "")
            if (ctype == "video" && vStream == null) vStream = s
            if (ctype == "audio" && aStream == null) aStream = s
        }

        var duration = 0.0
        for (cand in listOf(
            fmt.optString("duration", ""),
            vStream?.optString("duration", "") ?: "",
            aStream?.optString("duration", "") ?: "",
        )) {
            val parsed = cand.toDoubleOrNull()
            if (parsed != null && parsed > duration) duration = parsed
        }

        val ext = file.extension.lowercase(Locale.ROOT)
        val isGif = ext in GIF_EXTS || (vStream?.optString("codec_name", "") == "gif")
        var isStaticImage = false
        if (ext in IMAGE_EXTS) {
            isStaticImage = true
        } else if (ext == "webp") {
            val wp = WebpExif.parseWebpInfo(file)
            isStaticImage = wp.optBoolean("valid_webp") && !wp.optBoolean("animated")
        } else if (vStream != null && !isGif && aStream == null) {
            val nbFrames = vStream.optString("nb_frames", "")
            val codecV = vStream.optString("codec_name", "").lowercase(Locale.ROOT)
            if (codecV in setOf("png", "mjpeg", "bmp", "tiff") || nbFrames == "1") {
                isStaticImage = true
            }
        }

        return JSONObject().apply {
            put("filename", file.name)
            put("size_bytes", file.length())
            put("duration", (duration * 1000.0).roundToInt() / 1000.0)
            put("width", vStream?.optInt("width", 0) ?: 0)
            put("height", vStream?.optInt("height", 0) ?: 0)
            put("has_video", vStream != null)
            put("has_audio", aStream != null)
            put("codec_video", vStream?.optString("codec_name") ?: JSONObject.NULL)
            put("codec_audio", aStream?.optString("codec_name") ?: JSONObject.NULL)
            put("is_gif", isGif)
            put("is_static_image", isStaticImage)
        }
    }

    private fun videoFilter(fitMode: String, size: Int = 512): String {
        return when (fitMode) {
            "contain_blur" ->
                "split[bg][fg];" +
                    "[bg]scale=$size:$size:force_original_aspect_ratio=increase,crop=$size:$size,boxblur=16:2[bgb];" +
                    "[fg]scale=$size:$size:force_original_aspect_ratio=decrease[fgs];" +
                    "[bgb][fgs]overlay=(W-w)/2:(H-h)/2,setsar=1"
            "contain_black" ->
                "scale=$size:$size:force_original_aspect_ratio=decrease," +
                    "pad=$size:$size:(ow-iw)/2:(oh-ih)/2:color=black,setsar=1"
            else ->
                "scale=$size:$size:force_original_aspect_ratio=increase,crop=$size:$size,setsar=1"
        }
    }

    private fun audioFilter(normalizeAudio: Boolean, volumeDb: Double): String? {
        val parts = mutableListOf<String>()
        if (normalizeAudio) parts.add("loudnorm=I=-14:TP=-1.5:LRA=11")
        if (abs(volumeDb) > 0.05) parts.add(String.format(Locale.US, "volume=%.1fdB", volumeDb))
        return if (parts.isEmpty()) null else parts.joinToString(",")
    }

    private fun uniqueStem(rawName: String): String {
        val base = sanitizeName(rawName, "sticker")
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val shortId = UUID.randomUUID().toString().replace("-", "").take(4)
        return "${base}_${stamp}_${shortId}"
    }

    private fun runFfmpeg(args: List<String>, label: String) {
        val session = FFmpegKit.executeWithArguments(args.toTypedArray())
        if (!ReturnCode.isSuccess(session.returnCode)) {
            val tail = (session.allLogsAsString ?: session.output ?: "").takeLast(600)
            throw RuntimeException("FFmpeg $label error: $tail")
        }
    }

    private fun encodeDirectWebpWithExif(
        ffmpegInputArgs: List<String>,
        fitMode: String,
        durationSec: Double,
        isStaticImage: Boolean,
        webpPath: File,
        oggPath: File,
        stickerName: String,
        description: String,
    ): JSONObject {
        val isExtended = !isStaticImage && durationSec > 10.05
        val maxBytes = if (isExtended) 920_000L else 480_000L
        var lastErr = ""
        var encodedOk = false

        // Para clips largos (> 10 s), intentar primero libwebp_anim si está disponible en ffmpeg-kit
        if (isExtended) {
            for ((fps, quality) in listOf(10 to 52, 8 to 38)) {
                try {
                    val vf = "${videoFilter(fitMode, 512)},fps=$fps,setpts=PTS-STARTPTS"
                    val args = mutableListOf("-y")
                    args.addAll(ffmpegInputArgs)
                    args.addAll(
                        listOf(
                            "-an",
                            "-t", String.format(Locale.US, "%.3f", durationSec),
                            "-vf", vf,
                            "-c:v", "libwebp_anim",
                            "-lossless", "0",
                            "-preset", "default",
                            "-loop", "0",
                            "-quality", quality.toString(),
                            "-compression_level", "6",
                            webpPath.absolutePath,
                        )
                    )
                    val session = FFmpegKit.executeWithArguments(args.toTypedArray())
                    if (ReturnCode.isSuccess(session.returnCode) &&
                        webpPath.exists() &&
                        webpPath.length() in 1L..maxBytes
                    ) {
                        encodedOk = true
                        break
                    }
                } catch (e: Exception) {
                    lastErr = e.message ?: "Error libwebp_anim"
                }
            }
        }

        if (!encodedOk) {
            val attempts = when {
                isStaticImage -> listOf(
                    Triple(512, 2, 75),
                    Triple(512, 2, 50),
                )
                isExtended -> listOf(
                    Triple(512, 8, 42),
                    Triple(512, 6, 28),
                    Triple(384, 8, 36),
                    Triple(341, 8, 32),
                    Triple(341, 6, 24),
                    Triple(256, 7, 28),
                    Triple(256, 5, 20),
                )
                else -> listOf(
                    Triple(512, 12, 60),
                    Triple(512, 10, 44),
                    Triple(512, 8, 32),
                    Triple(512, 7, 24),
                    Triple(512, 6, 18),
                    Triple(512, 5, 14),
                    Triple(512, 4, 10),
                )
            }

            for ((size, fps, quality) in attempts) {
                try {
                    AnimatedWebpEncoder.encodeDirect(
                        ffmpegInputArgs = ffmpegInputArgs,
                        vfBase = videoFilter(fitMode, size),
                        durationSec = durationSec,
                        webpPath = webpPath,
                        fps = fps,
                        quality = quality,
                        isStaticImage = isStaticImage,
                        canvasSize = size,
                    )
                    if (webpPath.exists() && webpPath.length() in 1L..maxBytes) {
                        break
                    }
                } catch (e: Exception) {
                    lastErr = e.message ?: "Error desconocido"
                }
            }
        }

        if (!webpPath.exists() || webpPath.length() == 0L) {
            throw RuntimeException("Error al generar WebP animado: $lastErr")
        }

        val soundHash = WebpExif.sha256Base64(oggPath)
        val exifBytes = WebpExif.buildWhatsappExif(
            stickerName = stickerName,
            description = description,
            soundSha256 = soundHash,
        )
        WebpExif.injectExifIntoWebp(webpPath, exifBytes)
        return WebpExif.parseWebpInfo(webpPath)
    }

    private fun buildResultMeta(
        stem: String,
        mode: String,
        duration: Double,
        fitMode: String,
        title: String,
        description: String,
        folderName: String,
        oggPath: File,
        webpPath: File,
        webpInfo: JSONObject,
    ): JSONObject {
        val created = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        return JSONObject().apply {
            put("id", stem)
            put("title", title)
            put("description", description)
            put("folder", folderName)
            put("mode", mode)
            put("created_at", created)
            put("duration", (duration * 100.0).roundToInt() / 100.0)
            put("fit_mode", fitMode)
            put("pack_name", folderName)
            put("publisher", description)
            put("ogg_file", oggPath.name)
            put("ogg_size", oggPath.length())
            put("webp_file", webpPath.name)
            put("webp_size", webpPath.length())
            put("webp_width", webpInfo.optInt("width", 512))
            put("webp_height", webpInfo.optInt("height", 512))
            put("webp_animated", webpInfo.optBoolean("animated", true))
            put("sound_sha256", webpInfo.opt("sound_sha256") ?: JSONObject.NULL)
            put("webp_frames", webpInfo.optInt("frames", 1))
            put("webp_duration_ms", webpInfo.optInt("duration_ms", 0))
        }
    }

    fun generateFromVideo(
        storage: StickerStorage,
        videoPath: File,
        start: Double = 0.0,
        duration: Double = 5.0,
        fitMode: String = "cover",
        normalizeAudio: Boolean = true,
        volumeDb: Double = 0.0,
        name: String = "sticker",
        folderName: String = StickerStorage.DEFAULT_FOLDER,
        description: String = "",
    ): JSONObject {
        val info = probeMedia(videoPath)
        if (!info.optBoolean("has_video")) {
            throw IllegalArgumentException("El archivo seleccionado no contiene pista de video.")
        }
        if (!info.optBoolean("has_audio")) {
            throw IllegalArgumentException("Este video no tiene pista de audio. Elige un video con sonido.")
        }

        val cleanTitle = name.trim().take(64).ifEmpty { videoPath.nameWithoutExtension }
        val cleanDesc = description.trim().take(64)
        val normalizedFolder = storage.createFolder(folderName)

        val srcDur = max(0.3, info.optDouble("duration", MAX_STICKER_DURATION))
        val startS = max(0.0, min(start, max(0.0, srcDur - 0.3)))
        var durS = max(0.3, min(MAX_STICKER_DURATION, duration))
        if (startS + durS > srcDur) {
            durS = max(0.3, srcDur - startS)
        }

        val stem = uniqueStem(cleanTitle)
        val oggPath = File(storage.salidaDir, "${stem}.ogg")
        val webpPath = File(storage.salidaDir, "${stem}.webp")
        val metaPath = File(storage.salidaDir, "${stem}.meta.json")

        val af = audioFilter(normalizeAudio, volumeDb)
        val startStr = String.format(Locale.US, "%.3f", startS)
        val durStr = String.format(Locale.US, "%.3f", durS)

        val cmdOgg = mutableListOf(
            "-y",
            "-ss", startStr,
            "-t", durStr,
            "-i", videoPath.absolutePath,
            "-vn",
        )
        if (af != null) {
            cmdOgg.add("-af")
            cmdOgg.add(af)
        }
        cmdOgg.addAll(listOf("-c:a", "libopus", "-b:a", "48k", "-ar", "48000", "-ac", "1", oggPath.absolutePath))
        runFfmpeg(cmdOgg, "OGG")

        val webpInfo = encodeDirectWebpWithExif(
            ffmpegInputArgs = listOf("-ss", startStr, "-i", videoPath.absolutePath),
            fitMode = fitMode,
            durationSec = durS,
            isStaticImage = false,
            webpPath = webpPath,
            oggPath = oggPath,
            stickerName = cleanTitle,
            description = cleanDesc,
        )

        val result = buildResultMeta(
            stem, "video", durS, fitMode, cleanTitle, cleanDesc, normalizedFolder,
            oggPath, webpPath, webpInfo,
        )
        metaPath.writeText(result.toString(2), Charsets.UTF_8)
        storage.bumpPackVersion()
        return result
    }

    fun generateFromCombo(
        storage: StickerStorage,
        visualPath: File,
        audioPath: File,
        audioStart: Double = 0.0,
        duration: Double = 5.0,
        visualStart: Double = 0.0,
        visualEnd: Double? = null,
        loopVisual: Boolean = true,
        fitMode: String = "cover",
        normalizeAudio: Boolean = true,
        volumeDb: Double = 0.0,
        name: String = "sticker_combo",
        packName: String = "Mis Stickers",
        publisher: String = "AudioStickerStudio",
        folderName: String? = null,
        description: String? = null,
    ): JSONObject {
        val vinfo = probeMedia(visualPath)
        val ainfo = probeMedia(audioPath)
        if (!vinfo.optBoolean("has_video")) {
            throw IllegalArgumentException("El archivo visual no es una imagen, GIF o video válido.")
        }
        if (!ainfo.optBoolean("has_audio")) {
            throw IllegalArgumentException("El archivo de audio seleccionado no contiene pista de sonido.")
        }

        val audDur = max(0.3, ainfo.optDouble("duration", MAX_STICKER_DURATION))
        val aStart = max(0.0, min(audioStart, max(0.0, audDur - 0.3)))
        var durS = max(0.3, min(MAX_STICKER_DURATION, duration))
        if (aStart + durS > audDur) {
            durS = max(0.3, audDur - aStart)
        }

        val isStatic = vinfo.optBoolean("is_static_image")
        val isGif = vinfo.optBoolean("is_gif")
        var visualDurationSec = durS

        var tempPng: File? = null
        var effectiveVisual = visualPath
        if (isStatic && visualPath.extension.lowercase(Locale.ROOT) == "webp") {
            tempPng = File(storage.salidaDir, ".tmp_${UUID.randomUUID().toString().take(8)}.png")
            val conv = FFmpegKit.executeWithArguments(
                arrayOf("-y", "-i", visualPath.absolutePath, "-frames:v", "1", tempPng.absolutePath)
            )
            if (ReturnCode.isSuccess(conv.returnCode) && tempPng.exists()) {
                effectiveVisual = tempPng
            }
        }

        try {
            val vInput = when {
                isStatic ->
                    listOf("-loop", "1", "-framerate", "2", "-t", "1.0", "-i", effectiveVisual.absolutePath)
                isGif ->
                    (if (loopVisual) listOf("-ignore_loop", "0") else emptyList()) +
                        listOf("-i", effectiveVisual.absolutePath)
                else -> {
                    val vSrcDur = max(0.3, vinfo.optDouble("duration", MAX_STICKER_DURATION))
                    val safeVStart = max(0.0, min(visualStart, max(0.0, vSrcDur - 0.3)))
                    if (visualEnd != null && visualEnd > safeVStart + 0.3) {
                        val segDur = min(visualEnd, vSrcDur) - safeVStart
                        if (!loopVisual) {
                            durS = max(0.3, min(durS, segDur))
                            visualDurationSec = durS
                        } else if (durS > segDur) {
                            visualDurationSec = segDur
                        }
                    } else if (!loopVisual) {
                        val remainingV = max(0.3, vSrcDur - safeVStart)
                        durS = max(0.3, min(durS, remainingV))
                        visualDurationSec = durS
                    }
                    val vStartStr = String.format(Locale.US, "%.3f", safeVStart)
                    if (loopVisual && (visualEnd == null || visualEnd <= safeVStart + 0.3)) {
                        listOf("-stream_loop", "-1", "-ss", vStartStr, "-i", effectiveVisual.absolutePath)
                    } else {
                        listOf("-ss", vStartStr, "-i", effectiveVisual.absolutePath)
                    }
                }
            }

            val aStartStr = String.format(Locale.US, "%.3f", aStart)
            val durStr = String.format(Locale.US, "%.3f", durS)
            val aInput = listOf("-ss", aStartStr, "-t", durStr, "-i", audioPath.absolutePath)

            val cleanTitle = name.trim().take(64).ifEmpty { visualPath.nameWithoutExtension }
            val cleanDesc = (description ?: publisher).trim().take(64)
            val rawFolder = folderName?.takeIf { it.isNotBlank() } ?: packName
            val normalizedFolder = storage.createFolder(rawFolder)

            val stem = uniqueStem(cleanTitle)
            val oggPath = File(storage.salidaDir, "${stem}.ogg")
            val webpPath = File(storage.salidaDir, "${stem}.webp")
            val metaPath = File(storage.salidaDir, "${stem}.meta.json")

            val af = audioFilter(normalizeAudio, volumeDb)

            val cmdOgg = mutableListOf("-y")
            cmdOgg.addAll(aInput)
            cmdOgg.add("-vn")
            if (af != null) {
                cmdOgg.add("-af")
                cmdOgg.add(af)
            }
            cmdOgg.addAll(listOf("-c:a", "libopus", "-b:a", "48k", "-ar", "48000", "-ac", "1", oggPath.absolutePath))
            runFfmpeg(cmdOgg, "OGG combo")

            val webpInfo = encodeDirectWebpWithExif(
                ffmpegInputArgs = vInput,
                fitMode = fitMode,
                durationSec = visualDurationSec,
                isStaticImage = isStatic,
                webpPath = webpPath,
                oggPath = oggPath,
                stickerName = cleanTitle,
                description = cleanDesc,
            )

            val result = buildResultMeta(
                stem, "combo", durS, fitMode, cleanTitle, cleanDesc, normalizedFolder,
                oggPath, webpPath, webpInfo,
            )
            metaPath.writeText(result.toString(2), Charsets.UTF_8)
            storage.bumpPackVersion()
            return result
        } finally {
            tempPng?.delete()
        }
    }
}
