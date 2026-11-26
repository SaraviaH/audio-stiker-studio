package com.saraviah.audiostickerstudio

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.result.ActivityResultLauncher

object WhatsAppExporter {

    private val WA_PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")

    private fun findInstalledWhatsApp(pm: PackageManager): String? {
        for (pkg in WA_PACKAGES) {
            try {
                pm.getPackageInfo(pkg, 0)
                return pkg
            } catch (_: Exception) {
            }
        }
        return null
    }

    fun addPackToWhatsApp(
        activity: Activity,
        launcher: ActivityResultLauncher<Intent>,
        storage: StickerStorage,
        folderName: String? = null,
    ): Pair<Boolean, String> {
        val cleanFolder = folderName?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            ?.let { storage.normalizeFolderName(it) }
        val stickers = storage.listPackStickers(30, cleanFolder)
        if (stickers.size < 3) {
            val missing = 3 - stickers.size
            val scope = if (cleanFolder != null) "la carpeta \"$cleanFolder\"" else "el paquete"
            return false to "WhatsApp exige mínimo 3 stickers (512×512, <= 500 KB) por paquete. En $scope tienes ${stickers.size}; falta${if (missing == 1) "" else "n"} $missing."
        }
        storage.ensureTrayIcon()

        val packId = storage.folderToPackId(cleanFolder)
        val packDisplayName = cleanFolder ?: StickerContentProvider.PACK_NAME
        val authority = "${activity.packageName}.stickercontentprovider"
        val intent = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").apply {
            putExtra("sticker_pack_id", packId)
            putExtra("sticker_pack_authority", authority)
            putExtra("sticker_pack_name", packDisplayName)
        }
        val waPkg = findInstalledWhatsApp(activity.packageManager)
        if (waPkg != null) {
            intent.setPackage(waPkg)
        }
        return try {
            launcher.launch(intent)
            true to "Abriendo WhatsApp para añadir \"$packDisplayName\" (${stickers.size} stickers)..."
        } catch (e: Exception) {
            false to "No se pudo abrir WhatsApp para importar el paquete: ${e.message}"
        }
    }
}
