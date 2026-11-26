package com.saraviah.audiostickerstudio

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * ContentProvider oficial de paquetes dinámicos de stickers para WhatsApp.
 * Lee directamente los stickers .webp (512x512, <= 500 KB) desde el almacenamiento
 * interno privado de la app, organizando cada carpeta como un pack independiente.
 */
class StickerContentProvider : ContentProvider() {

    companion object {
        const val PACK_ID = "audio_sticker_studio_pack_1"
        const val PACK_NAME = "Audio Sticker Studio"
        const val PACK_PUBLISHER = "SaraviaH"
        const val TRAY_ICON_NAME = "tray_icon_v2.png"

        private const val CODE_METADATA = 1
        private const val CODE_METADATA_ITEM = 2
        private const val CODE_STICKERS = 3
        private const val CODE_STICKER_ASSET = 4

        private val PACK_COLUMNS = arrayOf(
            "sticker_pack_identifier",
            "sticker_pack_name",
            "sticker_pack_publisher",
            "sticker_pack_icon",
            "android_play_store_link",
            "ios_app_download_link",
            "sticker_pack_publisher_email",
            "sticker_pack_publisher_website",
            "sticker_pack_privacy_policy_website",
            "sticker_pack_license_agreement_website",
            "image_data_version",
            "avoid_cache",
            "animated_sticker_pack",
        )

        private val STICKER_COLUMNS = arrayOf(
            "sticker_file_name",
            "sticker_emoji",
        )
    }

    private lateinit var storage: StickerStorage
    private lateinit var matcher: UriMatcher

    override fun onCreate(): Boolean {
        val ctx = context ?: return false
        storage = StickerStorage(ctx)
        val authority = "${ctx.packageName}.stickercontentprovider"
        matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(authority, "metadata", CODE_METADATA)
            addURI(authority, "metadata/*", CODE_METADATA_ITEM)
            addURI(authority, "stickers/*", CODE_STICKERS)
            addURI(authority, "stickers_asset/*/*", CODE_STICKER_ASSET)
        }
        return true
    }

    private fun MatrixCursor.addPackRow(packId: String, packName: String, version: String) {
        addRow(
            arrayOf<Any?>(
                packId,
                packName,
                PACK_PUBLISHER,
                TRAY_ICON_NAME,
                "",
                "",
                "",
                "",
                "",
                "",
                version,
                1,
                1,
            )
        )
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        return when (matcher.match(uri)) {
            CODE_METADATA -> {
                storage.ensureTrayIcon()
                val version = storage.getPackVersion().toString()
                val cursor = MatrixCursor(PACK_COLUMNS)
                cursor.addPackRow(PACK_ID, PACK_NAME, version)
                val folders = storage.listFolders()
                for (i in 0 until folders.length()) {
                    val f = folders.optJSONObject(i) ?: continue
                    if (f.optInt("valid_pack_count", 0) > 0) {
                        val id = f.optString("pack_id", "")
                        val name = f.optString("name", "")
                        if (id.isNotBlank() && name.isNotBlank()) {
                            cursor.addPackRow(id, name, version)
                        }
                    }
                }
                cursor
            }
            CODE_METADATA_ITEM -> {
                storage.ensureTrayIcon()
                val version = storage.getPackVersion().toString()
                val packId = uri.lastPathSegment
                val (found, folderName) = storage.resolveFolderByPackId(packId)
                val cursor = MatrixCursor(PACK_COLUMNS)
                if (found) {
                    val resolvedId = if (folderName == null) PACK_ID else storage.folderToPackId(folderName)
                    val resolvedName = folderName ?: PACK_NAME
                    cursor.addPackRow(resolvedId, resolvedName, version)
                }
                cursor
            }
            CODE_STICKERS -> {
                val packId = uri.lastPathSegment
                val (found, folderName) = storage.resolveFolderByPackId(packId)
                val cursor = MatrixCursor(STICKER_COLUMNS)
                if (found) {
                    for ((webpFile, _) in storage.listPackStickers(30, folderName)) {
                        cursor.addRow(arrayOf<Any?>(webpFile.name, "🎵,✨"))
                    }
                }
                cursor
            }
            else -> throw IllegalArgumentException("URI desconocida: $uri")
        }
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        if (matcher.match(uri) != CODE_STICKER_ASSET) {
            throw FileNotFoundException("Asset no soportado: $uri")
        }
        val segments = uri.pathSegments
        if (segments.size < 3) {
            throw FileNotFoundException("Ruta inválida: $uri")
        }
        val fileName = File(segments.last()).name
        val target = if (fileName == TRAY_ICON_NAME || fileName == "tray_icon.png") {
            storage.ensureTrayIcon()
        } else {
            File(storage.salidaDir, fileName)
        }
        if (!target.exists()) {
            throw FileNotFoundException("No existe: ${target.name}")
        }
        val pfd = ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun getType(uri: Uri): String {
        val ctx = context ?: return "application/octet-stream"
        val auth = "${ctx.packageName}.stickercontentprovider"
        return when (matcher.match(uri)) {
            CODE_METADATA -> "vnd.android.cursor.dir/vnd.$auth.metadata"
            CODE_METADATA_ITEM -> "vnd.android.cursor.item/vnd.$auth.metadata"
            CODE_STICKERS -> "vnd.android.cursor.dir/vnd.$auth.stickers"
            CODE_STICKER_ASSET -> if (uri.lastPathSegment == TRAY_ICON_NAME || uri.lastPathSegment == "tray_icon.png") "image/png" else "image/webp"
            else -> throw IllegalArgumentException("URI desconocida: $uri")
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
