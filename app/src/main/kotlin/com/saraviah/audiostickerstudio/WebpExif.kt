package com.saraviah.audiostickerstudio

import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID

object WebpExif {

    fun sha256Base64(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(65536)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return Base64.encodeToString(digest.digest(), Base64.NO_WRAP)
    }

    private fun parseVp8Dimensions(payload: ByteArray): Pair<Int, Int> {
        if (payload.size >= 10 &&
            (payload[3].toInt() and 0xFF) == 0x9D &&
            (payload[4].toInt() and 0xFF) == 0x01 &&
            (payload[5].toInt() and 0xFF) == 0x2A
        ) {
            val w = ((payload[6].toInt() and 0xFF) or ((payload[7].toInt() and 0xFF) shl 8)) and 0x3FFF
            val h = ((payload[8].toInt() and 0xFF) or ((payload[9].toInt() and 0xFF) shl 8)) and 0x3FFF
            return w to h
        }
        return 512 to 512
    }

    private fun parseVp8lDimensions(payload: ByteArray): Triple<Int, Int, Boolean> {
        if (payload.size >= 5 && (payload[0].toInt() and 0xFF) == 0x2F) {
            val b1 = payload[1].toInt() and 0xFF
            val b2 = payload[2].toInt() and 0xFF
            val b3 = payload[3].toInt() and 0xFF
            val b4 = payload[4].toInt() and 0xFF
            val bits = b1 or (b2 shl 8) or (b3 shl 16) or (b4 shl 24)
            val w = (bits and 0x3FFF) + 1
            val h = ((bits ushr 14) and 0x3FFF) + 1
            val hasAlpha = ((bits ushr 28) and 1) != 0
            return Triple(w, h, hasAlpha)
        }
        return Triple(512, 512, true)
    }

    fun parseWebpInfo(file: File): JSONObject {
        val data = file.readBytes()
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        val info = JSONObject().apply {
            put("filename", file.name)
            put("size_bytes", data.size)
            put("sha256", Base64.encodeToString(digest, Base64.NO_WRAP))
            put("valid_webp", false)
            put("width", 0)
            put("height", 0)
            put("animated", false)
            put("frames", 0)
            put("duration_ms", 0)
            put("exif", JSONObject.NULL)
            put("has_sound", false)
            put("sound_sha256", JSONObject.NULL)
        }
        if (data.size < 12 ||
            String(data, 0, 4, Charsets.ISO_8859_1) != "RIFF" ||
            String(data, 8, 4, Charsets.ISO_8859_1) != "WEBP"
        ) {
            return info
        }

        info.put("valid_webp", true)
        var pos = 12
        var frames = 0
        var durationMs = 0

        while (pos + 8 <= data.size) {
            val cc = String(data, pos, 4, Charsets.ISO_8859_1)
            val sz = ByteBuffer.wrap(data, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (sz < 0 || pos + 8 + sz > data.size) break
            val payload = data.copyOfRange(pos + 8, pos + 8 + sz)

            when {
                cc == "VP8X" && payload.size >= 10 -> {
                    val flags = payload[0].toInt() and 0xFF
                    info.put("animated", (flags and 0x02) != 0)
                    val w = 1 + ((payload[4].toInt() and 0xFF) or
                        ((payload[5].toInt() and 0xFF) shl 8) or
                        ((payload[6].toInt() and 0xFF) shl 16))
                    val h = 1 + ((payload[7].toInt() and 0xFF) or
                        ((payload[8].toInt() and 0xFF) shl 8) or
                        ((payload[9].toInt() and 0xFF) shl 16))
                    info.put("width", w)
                    info.put("height", h)
                }
                cc == "VP8 " && info.getInt("width") == 0 -> {
                    val (w, h) = parseVp8Dimensions(payload)
                    info.put("width", w)
                    info.put("height", h)
                }
                cc == "VP8L" && info.getInt("width") == 0 -> {
                    val (w, h, _) = parseVp8lDimensions(payload)
                    info.put("width", w)
                    info.put("height", h)
                }
                cc == "ANIM" -> info.put("animated", true)
                cc == "ANMF" && payload.size >= 16 -> {
                    frames += 1
                    val fDur = (payload[12].toInt() and 0xFF) or
                        ((payload[13].toInt() and 0xFF) shl 8) or
                        ((payload[14].toInt() and 0xFF) shl 16)
                    durationMs += fDur
                }
                cc == "EXIF" -> {
                    val idx = payload.indexOf('{'.code.toByte())
                    if (idx != -1) {
                        var end = payload.size
                        while (end > idx && payload[end - 1].toInt() == 0) end -= 1
                        val rawJson = String(payload, idx, end - idx, Charsets.UTF_8)
                        try {
                            val parsed = JSONObject(rawJson)
                            info.put("exif", parsed)
                            val soundHash = parsed.optString("sound-sha256", "").trim()
                            if (soundHash.isNotEmpty()) {
                                info.put("has_sound", true)
                                info.put("sound_sha256", soundHash)
                            }
                        } catch (_: Exception) {
                            info.put("exif", JSONObject().put("_raw", rawJson))
                        }
                    }
                }
            }
            pos += 8 + sz + (sz % 2)
        }

        if (frames == 0) frames = 1
        info.put("frames", frames)
        info.put("duration_ms", durationMs)
        return info
    }

    fun buildWhatsappExif(
        stickerName: String = "Sticker",
        description: String = "",
        soundSha256: String? = null,
        packId: String? = null,
    ): ByteArray {
        val cleanName = stickerName.trim().take(64).ifEmpty { "Sticker" }
        val cleanDesc = description.trim().take(64)
        val payload = JSONObject().apply {
            put("sticker-pack-id", packId ?: UUID.randomUUID().toString())
            put("sticker-pack-name", cleanName)
            put("sticker-pack-publisher", cleanDesc)
            if (!soundSha256.isNullOrBlank()) {
                put("sound-sha256", soundSha256)
            }
        }
        val jsonBytes = payload.toString().toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream(26 + jsonBytes.size)
        // Big-endian TIFF header matching WhatsApp native EXIF structure
        out.write(byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08))
        out.write(byteArrayOf(0x00, 0x01))
        out.write(byteArrayOf('W'.code.toByte(), 'A'.code.toByte(), 0x00, 0x07))
        out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(jsonBytes.size).array())
        out.write(byteArrayOf(0x00, 0x00, 0x00, 0x1A))
        out.write(byteArrayOf(0x00, 0x00, 0x00, 0x00))
        out.write(jsonBytes)
        return out.toByteArray()
    }

    fun injectExifIntoWebp(webpFile: File, exifBytes: ByteArray) {
        val data = webpFile.readBytes()
        if (data.size < 12 ||
            String(data, 0, 4, Charsets.ISO_8859_1) != "RIFF" ||
            String(data, 8, 4, Charsets.ISO_8859_1) != "WEBP"
        ) {
            throw IllegalArgumentException("Archivo WebP inválido: ${webpFile.name}")
        }

        val chunks = mutableListOf<Pair<String, ByteArray>>()
        var pos = 12
        while (pos + 8 <= data.size) {
            val cc = String(data, pos, 4, Charsets.ISO_8859_1)
            val sz = ByteBuffer.wrap(data, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (sz < 0 || pos + 8 + sz > data.size) break
            val payload = data.copyOfRange(pos + 8, pos + 8 + sz)
            if (cc != "EXIF") {
                chunks.add(cc to payload)
            }
            pos += 8 + sz + (sz % 2)
        }

        val hasVp8x = chunks.any { it.first == "VP8X" }
        if (hasVp8x) {
            for (i in chunks.indices) {
                val (cc, payload) = chunks[i]
                if (cc == "VP8X" && payload.size >= 10) {
                    val copy = payload.copyOf()
                    copy[0] = (copy[0].toInt() or 0x08).toByte()
                    chunks[i] = cc to copy
                }
            }
        } else {
            var w = 512
            var h = 512
            var hasAlpha = false
            for ((cc, payload) in chunks) {
                when (cc) {
                    "VP8 " -> {
                        val dims = parseVp8Dimensions(payload)
                        w = dims.first
                        h = dims.second
                        break
                    }
                    "VP8L" -> {
                        val dims = parseVp8lDimensions(payload)
                        w = dims.first
                        h = dims.second
                        hasAlpha = dims.third
                        break
                    }
                    "ALPH" -> hasAlpha = true
                }
            }
            val flags = (0x08 or (if (hasAlpha) 0x10 else 0x00)).toByte()
            val w1 = w - 1
            val h1 = h - 1
            val vp8xPayload = byteArrayOf(
                flags, 0, 0, 0,
                (w1 and 0xFF).toByte(), ((w1 ushr 8) and 0xFF).toByte(), ((w1 ushr 16) and 0xFF).toByte(),
                (h1 and 0xFF).toByte(), ((h1 ushr 8) and 0xFF).toByte(), ((h1 ushr 16) and 0xFF).toByte(),
            )
            chunks.add(0, "VP8X" to vp8xPayload)
        }

        chunks.add("EXIF" to exifBytes)

        val body = ByteArrayOutputStream()
        body.write("WEBP".toByteArray(Charsets.ISO_8859_1))
        for ((cc, payload) in chunks) {
            body.write(cc.toByteArray(Charsets.ISO_8859_1))
            body.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(payload.size).array())
            body.write(payload)
            if (payload.size % 2 == 1) {
                body.write(0)
            }
        }
        val bodyBytes = body.toByteArray()
        val finalOut = ByteArrayOutputStream(8 + bodyBytes.size)
        finalOut.write("RIFF".toByteArray(Charsets.ISO_8859_1))
        finalOut.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(bodyBytes.size).array())
        finalOut.write(bodyBytes)
        webpFile.writeBytes(finalOut.toByteArray())
    }
}
