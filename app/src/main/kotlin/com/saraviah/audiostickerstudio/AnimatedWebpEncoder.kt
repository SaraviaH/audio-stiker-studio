package com.saraviah.audiostickerstudio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Codifica stickers WebP animados de exactamente 512x512 px directamente desde
 * el archivo multimedia origen (video, GIF o imagen) usando FFmpeg para extraer
 * fotogramas y el codificador WebP nativo de Android (sin archivos MP4 intermediarios).
 */
object AnimatedWebpEncoder {

    private val maxDurationMs: Int
        get() = BuildConfig.MAX_STICKER_DURATION_SEC * 1000

    fun encodeDirect(
        ffmpegInputArgs: List<String>,
        vfBase: String,
        durationSec: Double,
        webpPath: File,
        fps: Int,
        quality: Int,
        isStaticImage: Boolean = false,
        canvasSize: Int = 512,
    ) {
        val tempDir = File(webpPath.parentFile, ".webp_frames_${UUID.randomUUID().toString().take(8)}")
        tempDir.mkdirs()

        try {
            val pattern = File(tempDir, "f_%04d.jpg").absolutePath
            val args = mutableListOf("-y")
            args.addAll(ffmpegInputArgs)

            if (isStaticImage) {
                args.addAll(
                    listOf(
                        "-an",
                        "-frames:v", "2",
                        "-vf", "$vfBase,fps=2,setpts=PTS-STARTPTS",
                        "-c:v", "mjpeg",
                        "-q:v", "3",
                        pattern,
                    )
                )
            } else {
                args.addAll(
                    listOf(
                        "-an",
                        "-t", String.format(java.util.Locale.US, "%.3f", durationSec),
                        "-vf", "$vfBase,fps=$fps,setpts=PTS-STARTPTS",
                        "-c:v", "mjpeg",
                        "-q:v", "3",
                        pattern,
                    )
                )
            }

            val session = FFmpegKit.executeWithArguments(args.toTypedArray())
            if (!ReturnCode.isSuccess(session.returnCode)) {
                val tail = (session.allLogsAsString ?: session.output ?: "").takeLast(500)
                throw RuntimeException("Error al extraer fotogramas: $tail")
            }

            val frameFiles = (tempDir.listFiles { f -> f.isFile && f.name.endsWith(".jpg") }
                ?: emptyArray())
                .sortedBy { it.name }

            if (frameFiles.isEmpty()) {
                throw RuntimeException("No se extrajeron fotogramas del archivo.")
            }

            val targetTotalMs = min(maxDurationMs, max(300, (durationSec * 1000.0).roundToInt()))
            val rawFrameMs = if (isStaticImage) {
                max(50, targetTotalMs / frameFiles.size)
            } else {
                max(8, (targetTotalMs.toDouble() / frameFiles.size).roundToInt())
            }
            val maxAllowedFrameMs = max(8, maxDurationMs / frameFiles.size)
            val frameDurationMs = min(rawFrameMs, maxAllowedFrameMs)

            val compressFmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }

            val body = ByteArrayOutputStream()
            body.write("WEBP".toByteArray(Charsets.ISO_8859_1))

            // VP8X: animated flag (0x02) + canvasSize x canvasSize
            val w1 = canvasSize - 1
            val h1 = canvasSize - 1
            val vp8x = byteArrayOf(
                0x02, 0x00, 0x00, 0x00,
                (w1 and 0xFF).toByte(), ((w1 ushr 8) and 0xFF).toByte(), ((w1 ushr 16) and 0xFF).toByte(),
                (h1 and 0xFF).toByte(), ((h1 ushr 8) and 0xFF).toByte(), ((h1 ushr 16) and 0xFF).toByte(),
            )
            writeChunk(body, "VP8X", vp8x)
            writeChunk(body, "ANIM", byteArrayOf(0, 0, 0, 0, 0, 0))

            for (frameFile in frameFiles) {
                val rawBmp = BitmapFactory.decodeFile(frameFile.absolutePath) ?: continue
                val bmp = if (rawBmp.width != canvasSize || rawBmp.height != canvasSize) {
                    val scaled = Bitmap.createScaledBitmap(rawBmp, canvasSize, canvasSize, true)
                    rawBmp.recycle()
                    scaled
                } else {
                    rawBmp
                }
                val singleWebpBytes = try {
                    ByteArrayOutputStream().use { out ->
                        bmp.compress(compressFmt, quality, out)
                        out.toByteArray()
                    }
                } finally {
                    bmp.recycle()
                }

                val bitstreamChunks = extractFrameChunks(singleWebpBytes)
                if (bitstreamChunks.isEmpty()) continue

                val anmfPayload = ByteArrayOutputStream()
                anmfPayload.write(byteArrayOf(0, 0, 0, 0, 0, 0))
                anmfPayload.write(
                    byteArrayOf(
                        (w1 and 0xFF).toByte(), ((w1 ushr 8) and 0xFF).toByte(), ((w1 ushr 16) and 0xFF).toByte(),
                        (h1 and 0xFF).toByte(), ((h1 ushr 8) and 0xFF).toByte(), ((h1 ushr 16) and 0xFF).toByte(),
                        (frameDurationMs and 0xFF).toByte(), ((frameDurationMs ushr 8) and 0xFF).toByte(), ((frameDurationMs ushr 16) and 0xFF).toByte(),
                        0x02,
                    )
                )
                for ((cc, payload) in bitstreamChunks) {
                    writeChunk(anmfPayload, cc, payload)
                }
                writeChunk(body, "ANMF", anmfPayload.toByteArray())
            }

            val bodyBytes = body.toByteArray()
            val riffOut = ByteArrayOutputStream(8 + bodyBytes.size)
            riffOut.write("RIFF".toByteArray(Charsets.ISO_8859_1))
            riffOut.write(leInt(bodyBytes.size))
            riffOut.write(bodyBytes)
            webpPath.writeBytes(riffOut.toByteArray())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun extractFrameChunks(webpBytes: ByteArray): List<Pair<String, ByteArray>> {
        if (webpBytes.size < 12 ||
            String(webpBytes, 0, 4, Charsets.ISO_8859_1) != "RIFF" ||
            String(webpBytes, 8, 4, Charsets.ISO_8859_1) != "WEBP"
        ) {
            return emptyList()
        }
        val chunks = mutableListOf<Pair<String, ByteArray>>()
        var pos = 12
        while (pos + 8 <= webpBytes.size) {
            val cc = String(webpBytes, pos, 4, Charsets.ISO_8859_1)
            val sz = ByteBuffer.wrap(webpBytes, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (sz < 0 || pos + 8 + sz > webpBytes.size) break
            if (cc == "VP8 " || cc == "VP8L" || cc == "ALPH") {
                chunks.add(cc to webpBytes.copyOfRange(pos + 8, pos + 8 + sz))
            }
            pos += 8 + sz + (sz % 2)
        }
        return chunks
    }

    private fun writeChunk(out: ByteArrayOutputStream, fourCc: String, payload: ByteArray) {
        out.write(fourCc.toByteArray(Charsets.ISO_8859_1))
        out.write(leInt(payload.size))
        out.write(payload)
        if (payload.size % 2 == 1) {
            out.write(0)
        }
    }

    private fun leInt(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
}
