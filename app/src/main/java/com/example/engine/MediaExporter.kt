package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

object MediaExporter {

    private fun capturesDir(context: Context): File {
        return File(context.cacheDir, "captures").apply { mkdirs() }
    }

    fun createCaptureFile(context: Context, extension: String): File {
        return File(capturesDir(context), "LV_${System.currentTimeMillis()}.$extension")
    }

    /**
     * Encodes captured photos as high-quality JPEG (96%) so saving completes in ~50ms
     * like a real mobile camera instead of blocking on multi-second PNG compression.
     */
    fun saveBitmapToCache(
        context: Context,
        bitmap: Bitmap,
        modeLabel: String = "PHOTO",
        zoomLabel: String = "1x"
    ): CapturedMedia {
        val now = System.currentTimeMillis()
        val file = createCaptureFile(context, "jpg")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 96, out)
        }
        return CapturedMedia(
            file = file,
            type = MediaType.IMAGE,
            extension = "jpg",
            timestampMs = now,
            modeLabel = modeLabel,
            zoomLabel = zoomLabel
        )
    }

    fun loadSavedCaptures(context: Context): List<CapturedMedia> {
        val dir = capturesDir(context)
        val files = dir.listFiles() ?: return emptyList()
        return files
            .filter {
                it.isFile && it.length() > 0L &&
                    it.extension.lowercase() in setOf("jpg", "jpeg", "png", "mp4")
            }
            .sortedByDescending { it.lastModified() }
            .map { file ->
                val ext = file.extension.lowercase()
                val isImg = ext != "mp4"
                CapturedMedia(
                    file = file,
                    type = if (isImg) MediaType.IMAGE else MediaType.VIDEO,
                    extension = ext,
                    timestampMs = file.lastModified()
                )
            }
    }

    fun deleteCapture(media: CapturedMedia): Boolean {
        return runCatching { media.file.delete() }.getOrDefault(false)
    }

    fun saveToGallery(context: Context, media: CapturedMedia): Result<String> {
        return saveToGalleryWithUri(context, media).map { (filename, _) -> filename }
    }

    fun saveToGalleryWithUri(context: Context, media: CapturedMedia): Result<Pair<String, Uri?>> = runCatching {
        val filename = "LightVision_${media.timestampMs}.${media.extension}"
        val isImage = media.type == MediaType.IMAGE
        val mimeType = when (media.extension.lowercase()) {
            "mp4" -> "video/mp4"
            "png" -> "image/png"
            else -> "image/jpeg"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = if (isImage) {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val relativePath = if (isImage) {
                "${Environment.DIRECTORY_PICTURES}/LightVision"
            } else {
                "${Environment.DIRECTORY_MOVIES}/LightVision"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val uri = resolver.insert(collection, values)
                ?: error("Unable to create MediaStore entry")

            resolver.openOutputStream(uri)?.use { out ->
                media.file.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: error("Unable to write to MediaStore output stream")

            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            filename to uri
        } else {
            @Suppress("DEPRECATION")
            val baseDir = Environment.getExternalStoragePublicDirectory(
                if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_MOVIES
            )
            val appDir = File(baseDir, "LightVision").apply { mkdirs() }
            val dest = File(appDir, filename)
            media.file.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
            filename to uri
        }
    }

    fun openInSystemGallery(context: Context, media: CapturedMedia) {
        val uri = media.savedUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?: FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", media.file)
        val mimeType = when (media.extension.lowercase()) {
            "mp4" -> "video/mp4"
            "png" -> "image/png"
            else -> "image/jpeg"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun shareMedia(context: Context, media: CapturedMedia) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            media.file
        )
        val mimeType = when (media.extension.lowercase()) {
            "mp4" -> "video/mp4"
            "png" -> "image/png"
            else -> "image/jpeg"
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share LightVision Capture")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}
